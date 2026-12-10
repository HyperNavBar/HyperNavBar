package cn.ianzb.hypernavbar.hook.gesture

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewParent
import cn.ianzb.hypernavbar.hook.base.BaseHook
import cn.ianzb.hypernavbar.hook.prefs.GesturePillSlider
import cn.ianzb.hypernavbar.hook.prefs.HookKeys
import cn.ianzb.hypernavbar.hook.prefs.HookPrefs
import cn.ianzb.hypernavbar.hook.rule.HookVersionGate
import cn.ianzb.hypernavbar.hook.xposed.HookHelper
import cn.ianzb.hypernavbar.hook.xposed.Reflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * 小白条（手势提示线）显示控制，仅安装在 SystemUI 进程（参考 HyperModifier 的实现思路）。
 *
 * - 绘制拦截：挂 `NavigationHandle#onDraw`，按应用级策略用 `saveLayerAlpha` 控制透明度，
 *   并支持滑动跟随时整体平移画布；不修改 View alpha、触摸与 insets 逻辑；
 * - 前台识别：挂 `MiuiTopActivityObserver#updateTopActivity`，并结合 `ActivityManagerWrapper`
 *   快照兜底；
 * - 宿主保活：官方「隐藏手势提示线」开启时不创建提示线，按需在
 *   `NavigationBarControllerImpl#createNavigationBar` 期间临时放行、并在规则启用时重建宿主；
 * - 触摸 / 滑动：优先观察小米 Shell 现有的 MultiTaskSwitch 输入流，旧版继续使用导航栏与
 *   InputMonitorCompat。仅观察，不消费或修改输入事件。
 */
class GestureHandleHook : BaseHook() {

    override val tag = "GestureHandle"

    override val key: String get() = HookKeys.GESTURE_HANDLE

    /**
     * 仅 HyperOS 4.x 安装。
     *
     * 3.3 上的提示线由系统/桌面各自实现（桌面粉丝自己的 `gesture_line`），模块侧的抑制手段
     * 无法覆盖，因此该功能只在 4.0 提供；3.3 上按「主动跳过」处理（不安装、不报错）。
     */
    override val versionGate: HookVersionGate = HookVersionGate.of { it.isOs4 }

    // ---------------- 运行时状态 ----------------

    private var loader: ClassLoader? = null
    private var main: Handler? = null
    private var runtimeContext: Context? = null
    private var receiverInstalled = false

    private var inputMonitor: Any? = null
    private var inputReceiver: Any? = null
    private var inputMonitorInstalled = false
    private val touchSource = GestureTouchSource()

    @Volatile
    private var observeMiuiInput = false

    private val handles: MutableMap<View, HandleVisual?> =
        Collections.synchronizedMap(WeakHashMap<View, HandleVisual?>())
    private val pillCache: MutableMap<View, CachedPill?> =
        Collections.synchronizedMap(WeakHashMap<View, CachedPill?>())

    private val motion = GestureHandleMotion()
    private val viewport = GestureHandleViewport()
    private val trace = GestureHandleTrace()
    private val pillEffects = GesturePillEffects()
    private val upperWindow = GestureHandleUpperWindow(trace)
    private val policy = GestureHandlePolicy()
    private var getPillRectMethod: Method? = null
    private var refreshPillGeometryMethod: Method? = null
    private var pillPaintField: Field? = null
    private var pillRadiusField: Field? = null

    private var controller = WeakReference<Any>(null)
    private var stockHidden = false
    private var rulesPresent = false

    private var activeTouchHandle: View? = null
    private var touchStartY = 0f
    private var activeSwipeRevealed = false
    private var foregroundObserved = false

    private var cachedRulesRaw: String? = null
    private var cachedRules: Map<String, String> = emptyMap()
    private var lastConfig: Config? = null
    @Volatile
    private var configDirty = true
    private var prefsListenerInstalled = false

    private val touchLock = Any()
    private var pendingMove: PendingTouch? = null
    private var moveWakeScheduled = false
    private var moveFrameScheduled = false
    private val moveWakeRunnable = Runnable { scheduleMoveFrame() }
    private val moveFrameCallback = Choreographer.FrameCallback {
        val sample = synchronized(touchLock) {
            moveFrameScheduled = false
            pendingMove.also { pendingMove = null }
        }
        sample?.let { observeTouch(it.frame, it.action, it.rawX, it.rawY) }
        synchronized(touchLock) {
            if (pendingMove != null && !moveWakeScheduled) {
                moveWakeScheduled = true
                main?.post(moveWakeRunnable)
            }
        }
    }

    private val hideRunnable = Runnable { invalidateHandles() }
    private val detachedGestureTimeout = Runnable { finishActiveGesture(SystemClock.uptimeMillis()) }

    // ---------------- 安装 ----------------

    override fun init() {
        loader = target.classLoader
        installDrawHooks()
        installForegroundHook()
        installTouchObserver()
        installMiuiTouchObserver()
        installHostHooks()
        HookHelper.log("$tag: installed @ ${target.packageName}")
    }

    private fun installDrawHooks() {
        val handleClass = Reflect.findClassIfExists(HANDLE, loader)
        val drawMethod = handleClass?.let { findDrawMethod(it) }
        if (drawMethod == null) {
            HookHelper.log("$tag: NavigationHandle.onDraw not found")
            return
        }
        getPillRectMethod = runCatching { handleClass.getMethod("getPillRect") }.getOrNull()
        refreshPillGeometryMethod = Reflect.findMethodIfExists(handleClass, "computePillGeometry", Boolean::class.javaPrimitiveType!!)
        pillPaintField = runCatching { handleClass.getDeclaredField("mPaint").apply { isAccessible = true } }.getOrNull()
        pillRadiusField = runCatching {
            handleClass.getDeclaredField("mLastPillRadius").apply { isAccessible = true }
        }.getOrNull()
        HookHelper.intercept(drawMethod) { chain -> draw(chain) }
        handleClass?.let { clazz ->
            Reflect.findMethodIfExists(clazz, "onAttachedToWindow")?.let { method ->
                HookHelper.hookAfter(method) { param ->
                    val view = param.thisObject as? View ?: return@hookAfter
                    if (enabled()) trackHandle(view)
                }
            }
            Reflect.findMethodIfExists(clazz, "onDetachedFromWindow")?.let { method ->
                HookHelper.hookAfter(method) { param ->
                    val view = param.thisObject as? View ?: return@hookAfter
                    handles.remove(view)
                    pillCache.remove(view)
                    pillEffects.clear(view)
                    upperWindow.close(view)
                    if (activeTouchHandle === view) {
                        main?.removeCallbacks(detachedGestureTimeout)
                        main?.postDelayed(detachedGestureTimeout, 750L)
                    }
                }
            }
        }
        // 横屏快捷切换使用独立的提示线 View
        Reflect.findClassIfExists(QUICKSWITCH_HANDLE, loader)?.let { rotated ->
            findDrawMethod(rotated)?.let { method ->
                HookHelper.intercept(method) { chain -> draw(chain) }
            }
        }
    }

    private fun installForegroundHook() {
        val observer = Reflect.findClassIfExists(TOP_OBSERVER, loader)
        if (observer == null) {
            HookHelper.log("$tag: MiuiTopActivityObserver not found")
            return
        }
        var hooked = 0
        for (method in observer.declaredMethods) {
            if (method.name != "updateTopActivity") continue
            val parameters = method.parameterTypes
            val taskArg = parameters.lastIndex
            if (taskArg < 0 || parameters[taskArg] != ActivityManager.RunningTaskInfo::class.java) continue
            method.isAccessible = true
            HookHelper.intercept(method) { chain ->
                val result = chain.proceed()
                val info = chain.args.getOrNull(taskArg) as? ActivityManager.RunningTaskInfo
                dispatch { foreground(info) }
                result
            }
            hooked++
        }
        if (hooked == 0) HookHelper.log("$tag: updateTopActivity(RunningTaskInfo) not found")
    }

    private fun installTouchObserver() {
        val frame = Reflect.findClassIfExists(NAV_BAR_FRAME, loader) ?: return
        val method = Reflect.findMethodIfExists(frame, "dispatchTouchEvent", MotionEvent::class.java) ?: return
        HookHelper.intercept(method) { chain ->
            runCatching {
                observeLegacyTouch(chain.thisObject as? View, chain.args.getOrNull(0) as? MotionEvent)
            }
            chain.proceed()
        }
    }

    private fun installMiuiTouchObserver() {
        runCatching {
            val receiver = Reflect.findClassIfExists(MIUI_INPUT_RECEIVER, loader) ?: return
            // 先确认可跟踪销毁，避免新路径失效时无法重新启用旧输入流。
            val dispose = receiver.getDeclaredMethod("dispose").apply { isAccessible = true }
            val onInput = receiver.getDeclaredMethod("onInputEvent", InputEvent::class.java)
                .apply { isAccessible = true }
            HookHelper.hookAfter(dispose) { param ->
                val owner = param.thisObject ?: return@hookAfter
                dispatch {
                    if (touchSource.clearMiui(owner)) {
                        finishActiveGesture(SystemClock.uptimeMillis())
                        if (receiverInstalled) installInputMonitor()
                    }
                }
            }
            HookHelper.intercept(onInput) { chain ->
                runCatching {
                    val owner = chain.thisObject ?: return@runCatching
                    val event = chain.args.getOrNull(0) as? MotionEvent ?: return@runCatching
                    if (!observeMiuiInput || !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) return@runCatching
                    // Shell 可能在另一个 Looper；不能把将被系统回收的 MotionEvent 传过去。
                    val action = event.actionMasked
                    val rawX = event.rawX
                    val rawY = event.rawY
                    observeMiuiTouch(owner, action, rawX, rawY)
                }
                chain.proceed()
            }
        }.onFailure { HookHelper.log("$tag: MIUI input observer unavailable", it) }
    }

    private fun installHostHooks() {
        val controllerClass = Reflect.findClassIfExists(CONTROLLER, loader) ?: return
        for (method in controllerClass.declaredMethods) {
            when (method.name) {
                "createNavigationBar" -> {
                    method.isAccessible = true
                    HookHelper.intercept(method) { chain -> onCreatingNavigationBar(chain) }
                }

                "removeNavigationBar" -> {
                    method.isAccessible = true
                    HookHelper.intercept(method) { chain -> onRemovingNavigationBar(chain) }
                }
            }
        }
    }

    private fun findDrawMethod(clazz: Class<*>): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val declared = runCatching { current.getDeclaredMethod("onDraw", Canvas::class.java) }.getOrNull()
            if (declared != null) {
                declared.isAccessible = true
                return declared
            }
            current = current.superclass
        }
        return null
    }

    // ---------------- 绘制拦截 ----------------

    private fun draw(chain: XposedInterface.Chain): Any? {
        val view = chain.thisObject as? View ?: return chain.proceed()
        if (!enabled() || view.display?.displayId != 0) {
            pillEffects.clear(view)
            upperWindow.close(view)
            return chain.proceed()
        }
        return try {
            trackHandle(view)
            val now = SystemClock.uptimeMillis()
            val config = lastConfig ?: applyConfig(now)
            val systemHidden = rulesPresent && stockHidden
            val applies = appliesTo(view)
            val hidden = if (applies) policy.hidden(now, systemHidden) else systemHidden
            val visual = synchronized(handles) {
                val existing = handles[view]
                if (existing != null) existing else HandleVisual(hidden).also { handles[view] = it }
            }
            val fade = visual.fade.alpha(hidden, now, config.motion && policy.swipeRevealActive(now))
            val alpha = fade * config.pillOpacity
            val effects = config.pillEffects.takeIf { it.active && view.javaClass.name == HANDLE }
            val motionFrame = if (config.motion && applies) motion.frame(now) else null
            if (visual.fade.running(now) || motionFrame?.running == true) {
                view.postInvalidateOnAnimation()
            }
            if (activeTouchHandle == null && motionFrame?.running != true) upperWindow.finishAfterAnimation(view)
            if (fade <= 0f || alpha <= 0f && effects == null) {
                pillEffects.clear(view)
                upperWindow.clear(view)
                return null
            }
            val canvas = chain.args.getOrNull(0) as? Canvas ?: return chain.proceed()
            val stockPill = if ((config.pillGeometryChanged || effects != null) && view.javaClass.name == HANDLE) {
                measuredPill(view, refresh = true)
            } else null
            val appearance = if (stockPill != null && config.pillGeometryChanged) {
                styledPillRect(view, stockPill, config)?.let { PillTransform(stockPill, it) }
            } else null
            val visualPill = appearance?.bounds ?: stockPill
            var dx = 0f
            var dy = 0f
            if (motionFrame != null && (motionFrame.x != 0f || motionFrame.y != 0f)) {
                // 最近任务切换期间父容器可能移动或收窄，松手后也按当前边界裁定偏移。
                val geometry = motionGeometry(view, config, canvas, visualPill)
                if (geometry != null) {
                    dx = geometry.local.clampX(motionFrame.x)
                    val upperY = geometry.extended.clampY(motionFrame.y)
                    trace.sample("draw") {
                        "motionY=${motionFrame.y} upperY=$upperY localUp=${geometry.local.up}" +
                            " extendedUp=${geometry.extended.up} pill=${geometry.pill} alpha=$alpha"
                    }
                    if (upperY < -geometry.local.up &&
                        drawInUpperWindow(view, geometry.pill, dx, upperY, alpha, appearance, fade, effects)
                    ) {
                        pillEffects.clear(view)
                        return null
                    }
                    dy = geometry.local.clampY(motionFrame.y)
                }
            }
            upperWindow.clear(view)
            val stockRadius = stockPill?.height()?.div(2f) ?: 0f
            val radiusX = stockRadius * (appearance?.scaleX ?: 1f)
            val radiusY = stockRadius * (appearance?.scaleY ?: 1f)
            if (effects != null && visualPill != null) {
                pillEffects.draw(view, canvas, visualPill, dx, dy, minOf(radiusX, radiusY), fade, effects.blurDp)
            } else {
                pillEffects.clear(view)
            }
            val result = if (alpha <= 0f) null else {
                val save = if (alpha >= 1f) {
                    canvas.save()
                } else {
                    canvas.saveLayerAlpha(
                        0f, 0f, view.width.toFloat(), view.height.toFloat(), (alpha * 255f).roundToInt(),
                    )
                }
                try {
                    if (dx != 0f || dy != 0f) canvas.translate(dx, dy)
                    appearance?.applyTo(canvas)
                    chain.proceed()
                } finally {
                    canvas.restoreToCount(save)
                }
            }
            if (effects != null && visualPill != null) {
                pillEffects.drawStroke(view, canvas, visualPill, dx, dy, radiusX, radiusY, fade, effects)
            }
            result
        } catch (t: Throwable) {
            pillEffects.clear(view)
            upperWindow.clear(view)
            HookHelper.log("$tag: draw hook failed", t)
            chain.proceed()
        }
    }

    // ---------------- 前台 / 配置 ----------------

    private fun foreground(info: ActivityManager.RunningTaskInfo?) {
        foregroundObserved = true
        val top = info?.topActivity
        val now = SystemClock.uptimeMillis()
        policy.foreground(top?.packageName, top?.flattenToString(), info?.taskId ?: -1, now)
        applyConfig(now)
        scheduleHide()
        invalidateHandles()
    }

    /** 读取配置并同步到策略；返回当前快照。 */
    private fun applyConfig(now: Long): Config {
        lastConfig?.let { if (!configDirty) return it }
        val config = readConfig()
        configDirty = false
        if (config != lastConfig) {
            lastConfig = config
            observeMiuiInput = config.enabled && (config.motion || config.touchReveal)
            policy.configure(
                config.rules,
                config.follow,
                config.globalMode,
                config.autoHideOnActivity,
                now,
            )
            motion.configure(
                holdMs = config.motionHoldMs.toLong(),
                followFactor = config.motionScaleX / 100f,
                verticalFollowFactor = config.motionScaleY / 100f,
                returnScale = config.motionReturn / 100f,
            )
            rulesPresent = config.hasPolicy
            if (!config.touchReveal) policy.clearTouchReveal()
            if (!config.motion) {
                policy.clearSwipeReveal()
                motion.reset()
                upperWindow.close()
            }
            if (config.hasPolicy && !receiverInstalled) {
                controller.get()?.let { owner ->
                    (Reflect.getObjectField(owner, "mContext") as? Context)?.let { initialize(it) }
                }
            }
            if (!config.enabled) {
                stopInputMonitor()
            } else if (receiverInstalled) {
                installInputMonitor()
            }
            ensureHostAlive()
            scheduleHide()
            invalidateHandles()
        }
        return config
    }

    private fun readConfig(): Config {
        val enabled = enabled()
        val motionEnabled = HookPrefs.getBoolean(HookKeys.GESTURE_MOTION, true)
        val touchReveal = HookPrefs.getBoolean(HookKeys.GESTURE_TOUCH_REVEAL, true)
        val globalMode = HookPrefs.getString(HookKeys.GESTURE_GLOBAL_MODE, GestureVisibility.ALWAYS_SHOW)
            ?: GestureVisibility.ALWAYS_SHOW
        val follow = HookPrefs.getString(HookKeys.GESTURE_FOLLOW_RULES, GestureVisibility.FOLLOW_RULES)
            ?: GestureVisibility.FOLLOW_RULES
        val autoHideOnActivity = HookPrefs.getBoolean(HookKeys.GESTURE_AUTO_HIDE_ON_ACTIVITY, true)
        val raw = HookPrefs.getString(HookKeys.GESTURE_VISIBILITY_RULES, "")
        if (raw != cachedRulesRaw) {
            cachedRulesRaw = raw
            cachedRules = GestureVisibility.parseRules(raw)
        }
        return Config(
            pillHeightScale = GesturePillSlider.HEIGHT.read() / 100f,
            pillWidthScale = GesturePillSlider.WIDTH.read() / 100f,
            pillEffects = GesturePillEffects.Style(
                blurDp = if (HookPrefs.getBoolean(HookKeys.GESTURE_PILL_BLUR, false)) {
                    GesturePillSlider.BLUR_RADIUS.read()
                } else 0f,
                strokeDp = if (HookPrefs.getBoolean(HookKeys.GESTURE_PILL_STROKE, false)) {
                    GesturePillSlider.STROKE_WIDTH.read()
                } else 0f,
                strokeColor = HookPrefs.getString(HookKeys.GESTURE_PILL_STROKE_COLOR, null)
                    ?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toUIntOrNull(16)
                    ?.toInt()?.let { it or 0xff000000.toInt() } ?: -1,
                strokeOpacity = GesturePillSlider.STROKE_OPACITY.read() / 100f,
            ),
            pillOpacity = GesturePillSlider.OPACITY.read() / 100f,
            pillBottomDp = GesturePillSlider.BOTTOM.read(),
            enabled = enabled,
            motion = enabled && motionEnabled,
            touchReveal = enabled && touchReveal,
            globalMode = globalMode,
            follow = follow,
            autoHideOnActivity = autoHideOnActivity,
            rules = cachedRules,
            motionHoldMs = GesturePillSlider.RETURN_HOLD.read(),
            motionScaleX = GesturePillSlider.FOLLOW_SCALE_X.read(),
            motionScaleY = GesturePillSlider.FOLLOW_SCALE_Y.read(),
            motionRangeX = GesturePillSlider.FOLLOW_RANGE_X.read(),
            motionRangeY = GesturePillSlider.FOLLOW_RANGE_Y.read(),
            motionReturn = GesturePillSlider.RETURN_SPEED.read(),
            hasPolicy = enabled &&
                (follow != GestureVisibility.FOLLOW_RULES || cachedRules.isNotEmpty() || motionEnabled || touchReveal),
        )
    }

    private fun enabled(): Boolean =
        lastConfig?.enabled ?: HookPrefs.getBoolean(HookKeys.GESTURE_HANDLE, false)

    // ---------------- 宿主保活 ----------------

    private fun onCreatingNavigationBar(chain: XposedInterface.Chain): Any? {
        val owner = chain.thisObject ?: return chain.proceed()
        controller = WeakReference(owner)
        val context = Reflect.getObjectField(owner, "mContext") as? Context
        if (context != null && enabled()) initialize(context)
        val injector = injectorOf(owner)
        stockHidden = booleanField(injector, "mHideGestureLine") ?: false
        val override = rulesPresent && booleanField(injector, "mIsFsgMode") == true && stockHidden
        if (override) setDisableGestureLineFlag(injector, false)
        return try {
            chain.proceed()
        } finally {
            if (override) {
                setDisableGestureLineFlag(injector, true)
                stockHidden = true
                invalidateHandles()
            }
        }
    }

    private fun onRemovingNavigationBar(chain: XposedInterface.Chain): Any? {
        val owner = chain.thisObject
        val injector = owner?.let { injectorOf(it) }
        stockHidden = booleanField(injector, "mHideGestureLine") ?: false
        val result = chain.proceed()
        // 允许官方正常销毁（主题 / 折叠切换），随后按需经官方创建路径重建宿主
        val displayId = (chain.args.getOrNull(0) as? Number)?.toInt() ?: -1
        if (displayId == 0 && rulesPresent && booleanField(injector, "mIsFsgMode") == true && stockHidden) {
            Handler(Looper.getMainLooper()).post { ensureHostAlive() }
        }
        return result
    }

    /** 官方「隐藏手势提示线」且规则需要宿主时，保证默认导航栏（提示线宿主）存在。 */
    private fun ensureHostAlive() {
        val owner = controller.get() ?: return
        val injector = injectorOf(owner)
        stockHidden = booleanField(injector, "mHideGestureLine") ?: false
        if (!stockHidden || booleanField(injector, "mIsFsgMode") != true) return
        runCatching {
            val view = defaultNavigationBar(owner)
            if (rulesPresent) {
                if (view == null) Reflect.callMethod(owner, "addDefaultNavigationBar")
            } else if (view != null) {
                Reflect.callMethod(owner, "removeNavigationBar", 0)
            }
        }.onFailure { HookHelper.log("$tag: host refresh failed", it) }
    }

    private fun defaultNavigationBar(owner: Any): Any? = runCatching {
        Reflect.callMethod(owner, "getDefaultNavigationBarView")
    }.getOrElse {
        runCatching { Reflect.callMethod(owner, "getDefaultNavigationBar") }.getOrNull()
    }

    private fun injectorOf(owner: Any): Any? = runCatching {
        Reflect.getObjectField(owner, "mNavigationModeControllerInjector")
    }.getOrNull()

    private fun booleanField(owner: Any?, name: String): Boolean? {
        if (owner == null) return null
        return runCatching { Reflect.getObjectField(owner, name) as? Boolean }.getOrNull()
    }

    /** `mHideGestureLine` 是公开字段（含继承查找），直接按 java 反射读写。 */
    private fun setDisableGestureLineFlag(owner: Any?, value: Boolean) {
        if (owner == null) return
        runCatching {
            val field: Field = publicField(owner.javaClass, "mHideGestureLine") ?: return
            field.setBoolean(owner, value)
        }
    }

    private fun publicField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            current.fields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        return null
    }

    // ---------------- 触摸 / 滑动监听 ----------------

    private fun observeMiuiTouch(receiver: Any, action: Int, rawX: Float, rawY: Float) {
        if (!observeMiuiInput) return
        val wasLegacy = touchSource.acceptLegacy
        if (!touchSource.acceptMiui(receiver, action == MotionEvent.ACTION_DOWN)) return
        if (wasLegacy) {
            dispatch {
                finishActiveGesture(SystemClock.uptimeMillis())
                stopInputMonitor()
                HookHelper.log("$tag: using MIUI MultiTaskSwitch input")
            }
        }
        enqueueTouch(null, action, rawX, rawY)
    }

    private fun observeLegacyTouch(frame: View?, event: MotionEvent?) {
        if (event != null && touchSource.acceptLegacy) {
            enqueueTouch(frame, event.actionMasked, event.rawX, event.rawY)
        }
    }

    /**
     * MIUI 的输入回调频率可能高于屏幕刷新率。MOVE 只保留最新坐标并按帧处理，
     * DOWN/UP/CANCEL 则立即排到主线程，避免 Handler 消息堆积拖慢 SystemUI。
     */
    private fun enqueueTouch(frame: View?, action: Int, rawX: Float, rawY: Float) {
        val sample = PendingTouch(frame, action, rawX, rawY)
        if (action == MotionEvent.ACTION_MOVE) {
            val shouldWake = synchronized(touchLock) {
                pendingMove = sample
                if (moveWakeScheduled) {
                    false
                } else {
                    moveWakeScheduled = true
                    true
                }
            }
            if (shouldWake) main?.post(moveWakeRunnable)
            return
        }
        dispatch {
            flushPendingMove()
            observeTouch(frame, action, rawX, rawY)
        }
    }

    private fun scheduleMoveFrame() {
        synchronized(touchLock) {
            moveWakeScheduled = false
            if (moveFrameScheduled) return
            moveFrameScheduled = true
        }
        Choreographer.getInstance().postFrameCallback(moveFrameCallback)
    }

    private fun flushPendingMove() {
        main?.removeCallbacks(moveWakeRunnable)
        Choreographer.getInstance().removeFrameCallback(moveFrameCallback)
        val sample = synchronized(touchLock) {
            moveWakeScheduled = false
            moveFrameScheduled = false
            pendingMove.also { pendingMove = null }
        }
        sample?.let { observeTouch(it.frame, it.action, it.rawX, it.rawY) }
    }

    private fun observeTouch(frame: View?, action: Int, rawX: Float, rawY: Float) {
        val config = lastConfig ?: return
        if (!config.enabled || (!config.touchReveal && !config.motion)) return
        if (frame != null && !appliesTo(frame)) return
        val now = SystemClock.uptimeMillis()
        main?.removeCallbacks(detachedGestureTimeout)
        if (action == MotionEvent.ACTION_DOWN) {
            activeTouchHandle?.let { finishActiveGesture(now) }
            val handle = handleAt(frame, rawX, rawY) ?: return
            if (!appliesTo(handle)) return
            activeTouchHandle = handle
            trace.start()
            touchStartY = rawY
            activeSwipeRevealed = false
            if (config.touchReveal) {
                policy.touchDown(now)
                scheduleHide()
            }
            if (config.motion) motion.start(rawX, rawY, now)
            invalidateHandles()
            return
        }
        val handle = activeTouchHandle ?: return
        val terminal = action == MotionEvent.ACTION_UP ||
            action == MotionEvent.ACTION_CANCEL ||
            action == MotionEvent.ACTION_POINTER_DOWN
        if (config.touchReveal) {
            if (terminal) {
                policy.touchUp(now)
                scheduleHide()
            } else {
                policy.touchEvent(now)
            }
        }
        if (action == MotionEvent.ACTION_MOVE && config.motion) {
            revealForSwipe(handle, rawX, rawY, now)
            if (activeSwipeRevealed) policy.swipeEvent(now)
            updateMotion(handle, rawX, rawY, config)
            invalidateHandles()
        } else if (terminal) {
            if (config.motion && action != MotionEvent.ACTION_POINTER_DOWN) {
                revealForSwipe(handle, rawX, rawY, now)
                updateMotion(handle, rawX, rawY, config)
            }
            finishActiveGesture(now)
        }
    }

    private fun finishActiveGesture(now: Long) {
        if (activeTouchHandle == null) return
        main?.removeCallbacks(detachedGestureTimeout)
        if (lastConfig?.touchReveal == true) policy.touchUp(now)
        if (activeSwipeRevealed) policy.swipeUp(now)
        motion.release(now)
        activeTouchHandle = null
        activeSwipeRevealed = false
        scheduleHide()
        invalidateHandles()
    }

    private fun revealForSwipe(handle: View, rawX: Float, rawY: Float, now: Long) {
        if (activeSwipeRevealed) return
        val slop = ViewConfiguration.get(handle.context).scaledTouchSlop.toFloat()
        if (!motion.movedBeyond(rawX, rawY, slop)) return
        activeSwipeRevealed = true
        policy.swipeDown(now)
        scheduleHide()
    }

    private fun updateMotion(handle: View, rawX: Float, rawY: Float, config: Config) {
        val density = handle.resources.displayMetrics.density
        if (config.motionRangeY > 0f && handle.javaClass.name == HANDLE && pillPaintField != null && pillRadiusField != null &&
            rawY < touchStartY - 6f * density
        ) upperWindow.prepare(handle, config.motionRangeY * density)
        val limits = motionGeometry(handle, config)?.extended ?: GestureHandleBounds.NONE
        trace.sample("input") { "fingerDy=${rawY - touchStartY} limits=$limits" }
        motion.move(
            rawX,
            rawY,
            limits.left,
            limits.right,
            limits.up,
            limits.down,
            SystemClock.uptimeMillis(),
        )
    }

    private fun motionGeometry(
        handle: View,
        config: Config,
        canvas: Canvas? = null,
        styledPill: RectF? = null,
    ): MotionGeometry? {
        // 横屏快捷切换另有绘制几何，不能拿普通 NavigationHandle 的胶囊轮廓做限幅。
        if (handle.javaClass.name != HANDLE || (config.motionRangeX <= 0f && config.motionRangeY <= 0f)) return null
        val area = viewport.resolve(handle) ?: run {
            trace.sample("stock-unavailable") { "layout=${handle.width}x${handle.height} shown=${handle.isShown}" }
            return null
        }
        if (canvas != null && !viewport.intersectCanvasClip(canvas)) {
            trace.sample("stock-canvas-clipped") { "area=$area" }
            return null
        }
        // 每次都获取当前胶囊外框。原有的手指命中检测仍可使用按尺寸缓存的几何。
        val pill = styledPill ?: measuredPill(handle, refresh = canvas != null)?.let { stock ->
            lastConfig?.takeIf { it.pillGeometryChanged }?.let { styledPillRect(handle, stock, it) } ?: stock
        } ?: return null
        val density = handle.resources.displayMetrics.density
        val fits = GestureHandleBounds.fitUpper(
            GestureHandleBounds.Edges(pill.left, pill.top, pill.right, pill.bottom),
            GestureHandleBounds.Edges(area.left, area.top, area.right, area.bottom),
            upperWindow.viewport(handle),
            cap = config.motionRangeX * density,
            margin = 2f * density,
            verticalCap = config.motionRangeY * density,
        )
        return MotionGeometry(pill, fits.first, fits.second)
    }

    private fun drawInUpperWindow(
        handle: View,
        pill: RectF,
        dx: Float,
        dy: Float,
        alpha: Float,
        appearance: PillTransform?,
        effectFade: Float,
        effects: GesturePillEffects.Style?,
    ): Boolean {
        val paint = pillPaintField?.get(handle) as? Paint ?: return false
        val radius = pillRadiusField?.getFloat(handle) ?: return false
        val radiusX = radius * (appearance?.scaleX ?: 1f)
        val radiusY = radius * (appearance?.scaleY ?: 1f)
        return upperWindow.show(handle, pill, dx, dy, paint, radiusX, radiusY, alpha, effectFade, effects)
    }

    private fun handleAt(frame: View?, rawX: Float, rawY: Float): View? {
        val views = synchronized(handles) { handles.keys.toList() }
        for (view in views) {
            if (!view.isAttachedToWindow || view.visibility != View.VISIBLE) continue
            if (view.width <= 0 || view.height <= 0) continue
            var parent: ViewParent? = view.parent
            while (parent != null && parent !== frame) parent = parent.parent
            if (frame != null && parent !== frame) continue
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            val density = view.resources.displayMetrics.density
            val pill = cachedPillRect(view)?.rect?.let { stock ->
                if (getPillRectMethod == null) stock
                else lastConfig?.takeIf { it.pillGeometryChanged }?.let { styledPillRect(view, stock, it) } ?: stock
            }
            val onPill = pill != null &&
                rawX >= location[0] + pill.left - 12f * density &&
                rawX <= location[0] + pill.right + 12f * density &&
                rawY >= location[1] + pill.top - 12f * density &&
                rawY <= location[1] + pill.bottom + 12f * density
            val display = android.graphics.Point()
            view.display?.getRealSize(display)
            val bottomEdge = location[1] + view.height
            val band = TOUCH_BAND_DP * density
            val inBottomBand = rawY >= bottomEdge - band && rawY <= display.y.toFloat()
            if (onPill || inBottomBand) return view
        }
        return null
    }

    private fun styledPillRect(handle: View, stock: RectF, config: Config): RectF? {
        if (handle.javaClass.name != HANDLE) return null
        val gapDelta = config.pillBottomDp * handle.resources.displayMetrics.density
        val bounds = GestureHandleBounds.resize(
            GestureHandleBounds.Edges(stock.left, stock.top, stock.right, stock.bottom),
            hostWidth = handle.width.toFloat(),
            hostHeight = handle.height.toFloat(),
            widthScale = config.pillWidthScale,
            heightScale = config.pillHeightScale,
            bottomOffset = gapDelta,
        ) ?: return null
        return RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private fun measuredPill(handle: View, refresh: Boolean): RectF? = runCatching {
        if (refresh) refreshPillGeometryMethod?.invoke(handle, true)
        (getPillRectMethod?.invoke(handle) as? RectF)?.let(::RectF)
    }.getOrNull()

    private fun pillRect(handle: View): RectF? {
        runCatching {
            val method = handle.javaClass.getMethod("getPillRect")
            return method.invoke(handle) as? RectF
        }
        // 部分版本不再暴露 getPillRect，按 mRadius / mBottom 还原
        val radius = runCatching { Reflect.getObjectField(handle, "mRadius") as? Number }.getOrNull() ?: return null
        val bottom = runCatching { Reflect.getObjectField(handle, "mBottom") as? Number }.getOrNull() ?: return null
        val bottomEdge = handle.height - bottom.toFloat()
        return RectF(0f, bottomEdge - 2f * radius.toFloat(), handle.width.toFloat(), bottomEdge)
    }

    private fun cachedPillRect(handle: View): CachedPill? {
        val width = handle.width
        val height = handle.height
        val existing = synchronized(pillCache) { pillCache[handle] }
        if (existing != null && existing.width == width && existing.height == height) return existing
        val rect = pillRect(handle)?.let { RectF(it) } ?: return null
        return CachedPill(
            width = width,
            height = height,
            density = handle.resources.displayMetrics.density,
            rect = rect,
        ).also { cached ->
            synchronized(pillCache) { pillCache[handle] = cached }
        }
    }

    private fun trackHandle(view: View) {
        synchronized(handles) {
            if (handles.containsKey(view)) return
            handles[view] = null
        }
        motion.rebaseForNewHost(SystemClock.uptimeMillis())
        initialize(view.context)
        applyConfig(SystemClock.uptimeMillis())
    }

    // ---------------- 初始化 / 调度 ----------------

    private fun initialize(context: Context) {
        if (receiverInstalled) return
        main = Handler(Looper.getMainLooper())
        runtimeContext = context.applicationContext ?: context
        receiverInstalled = true
        if (!prefsListenerInstalled) {
            prefsListenerInstalled = true
            HookPrefs.registerListener {
                configDirty = true
                dispatch { applyConfig(SystemClock.uptimeMillis()) }
            }
        }
        installInputMonitor()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(ignored: Context?, intent: Intent?) {
                    val now = SystemClock.uptimeMillis()
                    when (intent?.action) {
                        Intent.ACTION_USER_PRESENT -> {
                            policy.reveal(now)
                            scheduleHide()
                        }

                        Intent.ACTION_SCREEN_OFF -> {
                            policy.clearTouchReveal()
                            policy.clearSwipeReveal()
                            motion.reset()
                            upperWindow.close()
                            activeTouchHandle = null
                            main?.removeCallbacks(detachedGestureTimeout)
                            main?.removeCallbacks(hideRunnable)
                        }
                    }
                    invalidateHandles()
                }
            }, filter, Context.RECEIVER_NOT_EXPORTED)
        }
        // 附着可能晚于观察者的首次回调，主动取一次快照兜底
        Thread {
            runCatching {
                val wrapper = Class.forName(
                    "com.android.systemui.shared.system.ActivityManagerWrapper", false, loader
                )
                val instance = wrapper.getField("sInstance").get(null)
                val result = wrapper.getMethod("getRunningTasks", Int::class.javaPrimitiveType)
                    .invoke(instance, 0)
                if (result is Array<*>) {
                    val first = result.firstOrNull() as? ActivityManager.RunningTaskInfo
                    dispatch {
                        if (!foregroundObserved) foreground(first)
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "hypernavbar-gesture-task"
        }.start()
    }

    private fun installInputMonitor() {
        if (!enabled() || !touchSource.acceptLegacy || hasInputMonitor() || loader == null) return
        var monitor: Any? = null
        runCatching {
            // 导航栏窗口收不到全部手势输入流：改用与 SystemUI 相同的被动监听包装，不抢占事件
            val monitorType = Class.forName(
                "com.android.systemui.shared.system.InputMonitorCompat", false, loader
            )
            val listenerType = Class.forName(
                "com.android.systemui.shared.system.InputChannelCompat\$InputEventListener", false, loader
            )
            val listener = Proxy.newProxyInstance(loader, arrayOf(listenerType)) { _, method, args ->
                if (method.name == "onInputEvent" && args?.size == 1 && args[0] is MotionEvent) {
                    runCatching { observeLegacyTouch(null, args[0] as MotionEvent) }
                }
                null
            }
            monitor = monitorType.getConstructor(String::class.java, Int::class.javaPrimitiveType)
                .newInstance("hypernavbar-gesture-handle", 0)
            val receiver = monitorType.getMethod(
                "getInputReceiver", Looper::class.java, Choreographer::class.java, listenerType
            ).invoke(monitor, Looper.getMainLooper(), Choreographer.getInstance(), listener)
            inputMonitor = monitor
            inputReceiver = receiver
            inputMonitorInstalled = true
        }.onFailure { error ->
            HookHelper.log("$tag: input monitor unavailable", error)
            monitor?.let { runCatching { Reflect.callMethod(it, "dispose") } }
        }
    }

    private fun hasInputMonitor(): Boolean = inputMonitorInstalled && inputMonitor != null && inputReceiver != null

    private fun stopInputMonitor() {
        val receiver = inputReceiver
        val monitor = inputMonitor
        inputReceiver = null
        inputMonitor = null
        inputMonitorInstalled = false
        receiver?.let { runCatching { Reflect.callMethod(it, "dispose") } }
        monitor?.let { runCatching { Reflect.callMethod(it, "dispose") } }
    }

    private fun scheduleHide() {
        val handler = main ?: return
        handler.removeCallbacks(hideRunnable)
        if (!enabled()) return
        val remaining = policy.remaining(SystemClock.uptimeMillis())
        if (remaining > 0L) handler.postDelayed(hideRunnable, remaining)
    }

    private fun invalidateHandles() {
        val views = synchronized(handles) { handles.keys.toList() }
        for (view in views) if (view.isAttachedToWindow) view.invalidate()
    }

    private fun appliesTo(view: View): Boolean {
        if (view.display?.displayId != 0) return false
        val keyguard = view.context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return keyguard == null || !keyguard.isKeyguardLocked
    }

    private fun dispatch(action: Runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            Handler(Looper.getMainLooper()).post(action)
        }
    }

    private class HandleVisual(hidden: Boolean) {
        val fade = GestureHandleFade(hidden)
    }

    private data class MotionGeometry(
        val pill: RectF,
        val local: GestureHandleBounds,
        val extended: GestureHandleBounds,
    )

    private class PillTransform(private val stock: RectF, val bounds: RectF) {
        val scaleX = bounds.width() / stock.width()
        val scaleY = bounds.height() / stock.height()

        fun applyTo(canvas: Canvas) {
            canvas.translate(bounds.centerX(), bounds.centerY())
            canvas.scale(scaleX, scaleY)
            canvas.translate(-stock.centerX(), -stock.centerY())
        }
    }

    private data class CachedPill(
        val width: Int,
        val height: Int,
        val density: Float,
        val rect: RectF,
    )

    private data class PendingTouch(
        val frame: View?,
        val action: Int,
        val rawX: Float,
        val rawY: Float,
    )

    private data class Config(
        val enabled: Boolean,
        val motion: Boolean,
        val touchReveal: Boolean,
        val globalMode: String,
        val follow: String,
        val autoHideOnActivity: Boolean,
        val rules: Map<String, String>,
        val motionHoldMs: Float,
        val motionScaleX: Float,
        val motionScaleY: Float,
        val motionRangeX: Float,
        val motionRangeY: Float,
        val motionReturn: Float,
        val hasPolicy: Boolean,
        val pillHeightScale: Float,
        val pillWidthScale: Float,
        val pillOpacity: Float,
        val pillEffects: GesturePillEffects.Style,
        val pillBottomDp: Float,
    ) {
        val pillGeometryChanged: Boolean
            get() = pillHeightScale != 1f || pillWidthScale != 1f || pillBottomDp != 0f
    }

    private companion object {
        const val HANDLE = "com.android.systemui.navigationbar.gestural.NavigationHandle"
        const val QUICKSWITCH_HANDLE = "com.android.systemui.navigationbar.gestural.QuickswitchOrientedNavHandle"
        const val NAV_BAR_FRAME = "com.android.systemui.navigationbar.views.NavigationBarFrame"
        const val MIUI_INPUT_RECEIVER =
            "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MulWinSwitchEventController\$EventReceiver"
        const val TOP_OBSERVER = "com.miui.systemui.functions.MiuiTopActivityObserver"
        const val CONTROLLER = "com.android.systemui.navigationbar.NavigationBarControllerImpl"

        /** 底部触摸唤醒区域高度（dp）。 */
        const val TOUCH_BAND_DP = 16f
    }
}
