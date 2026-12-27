package cn.ianzb.hypernavbar.ui.screen.features

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.hook.prefs.GesturePillSlider
import cn.ianzb.hypernavbar.prefs.ConfigState
import cn.ianzb.hypernavbar.prefs.OptionSpec
import cn.ianzb.hypernavbar.prefs.OptionType
import cn.ianzb.hypernavbar.prefs.OsRequirement
import cn.ianzb.hypernavbar.ui.component.AppArrowPreference
import cn.ianzb.hypernavbar.ui.component.AppSectionCard
import cn.ianzb.hypernavbar.ui.component.QuickActionsAction
import cn.ianzb.hypernavbar.ui.component.SubPageScaffold
import cn.ianzb.hypernavbar.ui.component.pref.HookOptionsPage
import cn.ianzb.hypernavbar.ui.component.pref.HookOptionView
import cn.ianzb.hypernavbar.ui.component.pref.HookSectionCard
import cn.ianzb.hypernavbar.ui.component.pref.HookSubPage
import cn.ianzb.hypernavbar.ui.component.pref.HookSection
import cn.ianzb.hypernavbar.ui.screen.subpage.AppSubPage
import cn.ianzb.hypernavbar.ui.screen.subpage.rememberOpenAppSubPage
import cn.ianzb.hypernavbar.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hypernavbar.ui.util.pageScrollModifiers
import cn.ianzb.hypernavbar.xposed.XposedServiceManager
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/**
 * 功能页：Hook 相关功能的统一入口。
 *
 * 高级功能与手势提示线设置使用二级页，模块管理入口显示在功能首页。
 * 规则注入与旧版残留还原为核心机制，默认自动启用，不提供界面开关。
 */
@Composable
fun FeaturesPageView(
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    pendingSearchKey: String? = null,
    onSearchKeyHandled: () -> Unit = {},
) {
    val openAdvanced = rememberOpenAppSubPage(AppSubPage.AdvancedFeatures)
    val openAppearance = rememberOpenAppSubPage(AppSubPage.GestureAppearance)
    val openAnimation = rememberOpenAppSubPage(AppSubPage.GestureAnimationRules)
    val openScope = rememberOpenAppSubPage(AppSubPage.Scope)
    val openSafeMode = rememberOpenAppSubPage(AppSubPage.SafeMode)
    val (advanced, gesture, appearance, animation, module) = remember { featureSections(featureSpecs()) }
    val sections = remember(gesture, module) { listOf(gesture, module) }
    val pages = remember(sections, advanced, appearance, animation, module, openAdvanced, openAppearance, openAnimation, openScope, openSafeMode) {
        listOf(
            HookSubPage(advanced.titleRes, advanced.specs, openAdvanced),
            HookSubPage(appearance.titleRes, appearance.specs, openAppearance),
            HookSubPage(animation.titleRes, animation.specs, openAnimation),
            HookSubPage(AppSubPage.Scope.titleRes, listOf(specByKey(module.specs, "feature_scope")), openScope),
            HookSubPage(AppSubPage.SafeMode.titleRes, listOf(specByKey(module.specs, "feature_safemode")), openSafeMode),
        )
    }

    // 开启「手势提示线」时申请 SystemUI 作用域（Hook 仅安装在系统界面进程）
    val gestureEnabled = ConfigState.bool("gesture_handle", false)
    LaunchedEffect(gestureEnabled) {
        if (gestureEnabled) {
            XposedServiceManager.ensureScope(listOf(XposedServiceManager.SYSTEM_UI_PACKAGE))
        }
    }

    HookOptionsPage(
        title = stringResource(R.string.tab_features),
        sections = sections,
        subPages = pages,
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        customActionPackages = listOf(XposedServiceManager.SYSTEM_UI_PACKAGE),
        onArrowClick = { spec ->
            when (spec.key) {
                "feature_scope" -> openScope()
                "feature_safemode" -> openSafeMode()
            }
        },
        topContent = {
            AppSectionCard(topSpace = 12.dp) {
                AppArrowPreference(title = stringResource(advanced.titleRes), onClick = openAdvanced)
            }
        },
        sectionActions = { section ->
            if (section == gesture) {
                AppArrowPreference(title = stringResource(appearance.titleRes), onClick = openAppearance)
                AppArrowPreference(title = stringResource(animation.titleRes), onClick = openAnimation)
            }
        },
        externalSearchKey = pendingSearchKey,
        onExternalSearchHandled = onSearchKeyHandled,
    )
}

/** 二级页进入转场结束前不滚动 / 闪烁，避免动画叠加。 */
private const val FEATURE_SUBPAGE_ENTER_SETTLE_MS = 500L

@Composable
internal fun FeatureGroupPage(
    page: AppSubPage,
    isBlurEnabled: Boolean,
    onBack: () -> Unit,
    pendingSearchKey: String? = null,
    onSearchKeyHandled: () -> Unit = {},
) {
    val note = when (page) {
        AppSubPage.AdvancedFeatures -> R.string.feature_note_advanced
        AppSubPage.GestureAppearance -> R.string.feature_note_appearance
        AppSubPage.GestureAnimationRules -> R.string.feature_note_animation
        else -> error("Unsupported feature page: ${page.name}")
    }
    val sections = remember(page) {
        val specs = featureSpecs()
        if (page == AppSubPage.GestureAnimationRules) animationSections(specs)
        else listOf(featureSections(specs).first { it.titleRes == page.titleRes })
    }
    val density = LocalDensity.current
    val saturatePx = with(density) {
        maxOf(
            GlassTopAppBarDefaults.RampStart + GlassTopAppBarDefaults.RampDistance,
            GlassTopAppBarDefaults.ProgressiveBlurRampDistance,
        ).toPx()
    }
    SubPageScaffold(
        title = stringResource(page.titleRes),
        isBlurEnabled = isBlurEnabled,
        onBack = onBack,
        topBarActions = {
            if (page == AppSubPage.GestureAppearance || page == AppSubPage.GestureAnimationRules) {
                QuickActionsAction(listOf(XposedServiceManager.SYSTEM_UI_PACKAGE))
            }
        },
    ) { padding ->
        val state = rememberLazyListState()
        val scrollBehavior = checkNotNull(LocalSubPageScrollBehavior.current)
        var flashedSectionIndex by remember { mutableIntStateOf(-1) }
        var flashToken by remember { mutableIntStateOf(0) }
        LaunchedEffect(pendingSearchKey) {
            val key = pendingSearchKey ?: return@LaunchedEffect
            val index = sections.indexOfFirst { section ->
                section.specs.any { it.key == key || it.masterKey == key }
            }
            if (index >= 0) {
                delay(FEATURE_SUBPAGE_ENTER_SETTLE_MS)
                state.animateScrollToItem(1 + index)
                if (index > 0) {
                    val topBarState = scrollBehavior.state
                    if (topBarState.heightOffsetLimit < 0f && topBarState.heightOffsetLimit > -10_000f) {
                        topBarState.heightOffset = topBarState.heightOffsetLimit
                        topBarState.contentOffset = -saturatePx
                    }
                }
                flashedSectionIndex = index
                flashToken++
            }
            onSearchKeyHandled()
        }
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().pageScrollModifiers(true, scrollBehavior, contentState = state),
            contentPadding = padding,
        ) {
            item(key = note) {
                MiuixText(
                    text = stringResource(note),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            sections.forEachIndexed { index, section ->
                item(key = section.titleRes) {
                    HookSectionCard(
                        section = section,
                        flashToken = if (flashedSectionIndex == index) flashToken else 0,
                        showTitle = page == AppSubPage.GestureAnimationRules,
                    ) {
                        section.specs.forEach { spec -> HookOptionView(spec = spec) }
                    }
                }
            }
        }
    }
}

private fun featureSections(specs: List<OptionSpec>): List<HookSection> = listOf(
    HookSection(
        titleRes = R.string.section_force,
        specs = listOf(
            specByKey(specs, "force_master"),
            specByKey(specs, "force_ignore_version"),
            specByKey(specs, "force_bypass_e2e"),
            specByKey(specs, "force_bypass_virtual_display"),
            specByKey(specs, "force_gesture_nav"),
            specByKey(specs, "force_fullscreen"),
            specByKey(specs, "force_show_nav"),
        ),
    ),
    HookSection(
        titleRes = R.string.section_gesture,
        specs = listOf(specByKey(specs, "gesture_handle")),
    ),
    HookSection(
        titleRes = R.string.gesture_appearance,
        specs = listOf(
            specByKey(specs, GesturePillSlider.HEIGHT.key),
            specByKey(specs, GesturePillSlider.WIDTH.key),
            specByKey(specs, "gesture_pill_blur"),
            specByKey(specs, GesturePillSlider.BLUR_RADIUS.key),
            specByKey(specs, GesturePillSlider.OPACITY.key),
            specByKey(specs, GesturePillSlider.BOTTOM.key),
            specByKey(specs, "gesture_pill_stroke"),
            specByKey(specs, GesturePillSlider.STROKE_WIDTH.key),
            specByKey(specs, GesturePillSlider.STROKE_OPACITY.key),
            specByKey(specs, "gesture_pill_stroke_color"),
        ),
    ),
    HookSection(
        titleRes = R.string.gesture_animation_rules,
        specs = animationSections(specs).flatMap { it.specs },
    ),
    HookSection(
        titleRes = R.string.section_module,
        specs = listOf(
            specByKey(specs, "feature_scope"),
            specByKey(specs, "feature_safemode"),
        ),
    ),
)

private fun animationSections(specs: List<OptionSpec>): List<HookSection> = listOf(
    HookSection(
        titleRes = R.string.gesture_visibility_group,
        specs = listOf(
            specByKey(specs, "gesture_handle_global_mode"),
            specByKey(specs, "gesture_handle_follow_rules"),
            specByKey(specs, "gesture_handle_touch_reveal"),
            specByKey(specs, "gesture_handle_auto_hide_on_activity"),
        ),
    ),
    HookSection(
        titleRes = R.string.gesture_follow_group,
        specs = listOf(
            specByKey(specs, "gesture_handle_motion"),
            specByKey(specs, GesturePillSlider.FOLLOW_SCALE_Y.key),
            specByKey(specs, GesturePillSlider.FOLLOW_RANGE_Y.key),
            specByKey(specs, GesturePillSlider.FOLLOW_SCALE_X.key),
            specByKey(specs, GesturePillSlider.FOLLOW_RANGE_X.key),
        ),
    ),
    HookSection(
        titleRes = R.string.gesture_return_group,
        specs = listOf(
            specByKey(specs, GesturePillSlider.RETURN_HOLD.key),
            specByKey(specs, GesturePillSlider.RETURN_SPEED.key),
        ),
    ),
)

private fun specByKey(specs: List<OptionSpec>, key: String): OptionSpec =
    specs.first { it.key == key }

/** 功能页全部配置项（App 启动时注册，供全局搜索使用）。 */
internal fun featureSpecs(): List<OptionSpec> = listOf(
    OptionSpec(
        key = "force_master",
        type = OptionType.SWITCH,
        titleRes = R.string.force_master_title,
        summaryRes = R.string.force_master_summary,
        defaultBoolean = false,
        // 「强制生效」系列 Hook 只安装在沉浸支持版本（HyperOS 3.3 / 4.0）
        osRequirement = OsRequirement.IMMERSIVE,
    ),
    OptionSpec(
        key = "force_ignore_version",
        type = OptionType.SWITCH,
        titleRes = R.string.force_ignore_version_title,
        summaryRes = R.string.force_ignore_version_summary,
        defaultBoolean = true,
        dependsOn = "force_master",
    ),
    OptionSpec(
        key = "force_bypass_e2e",
        type = OptionType.SWITCH,
        titleRes = R.string.force_bypass_e2e_title,
        summaryRes = R.string.force_bypass_e2e_summary,
        defaultBoolean = true,
        dependsOn = "force_master",
    ),
    OptionSpec(
        key = "force_bypass_virtual_display",
        type = OptionType.SWITCH,
        titleRes = R.string.force_bypass_virtual_display_title,
        summaryRes = R.string.force_bypass_virtual_display_summary,
        defaultBoolean = true,
        dependsOn = "force_master",
    ),
    OptionSpec(
        key = "force_gesture_nav",
        type = OptionType.SWITCH,
        titleRes = R.string.force_gesture_nav_title,
        summaryRes = R.string.force_gesture_nav_summary,
        defaultBoolean = true,
        dependsOn = "force_master",
    ),
    OptionSpec(
        key = "force_fullscreen",
        type = OptionType.SWITCH,
        titleRes = R.string.force_fullscreen_title,
        summaryRes = R.string.force_fullscreen_summary,
        defaultBoolean = true,
        dependsOn = "force_master",
    ),
    OptionSpec(
        key = "force_show_nav",
        type = OptionType.SWITCH,
        titleRes = R.string.force_show_nav_title,
        summaryRes = R.string.force_show_nav_summary,
        defaultBoolean = true,
        dependsOn = "force_master",
    ),
    OptionSpec(
        key = "gesture_handle",
        type = OptionType.SWITCH,
        titleRes = R.string.gesture_handle_title,
        summaryRes = R.string.gesture_handle_summary,
        defaultBoolean = false,
        // 手势提示线 Hook 仅 HyperOS 4.0 提供
        osRequirement = OsRequirement.OS_4,
    ),
    pillSlider(
        GesturePillSlider.HEIGHT, R.string.gesture_pill_height, step = 5f,
    ),
    pillSlider(
        GesturePillSlider.WIDTH, R.string.gesture_pill_width, step = 5f,
    ),
    OptionSpec(
        key = "gesture_pill_blur",
        type = OptionType.SWITCH,
        titleRes = R.string.gesture_pill_blur,
        summaryRes = R.string.gesture_pill_blur_summary,
        dependsOn = "gesture_handle",
    ),
    pillSlider(
        GesturePillSlider.BLUR_RADIUS, R.string.gesture_pill_blur_radius, step = 1f,
        dependsOn = "gesture_pill_blur",
        unitRes = R.string.gesture_unit_dp,
    ),
    OptionSpec(
        key = "gesture_pill_stroke",
        type = OptionType.SWITCH,
        titleRes = R.string.gesture_pill_stroke,
        dependsOn = "gesture_handle",
    ),
    pillSlider(
        GesturePillSlider.STROKE_WIDTH, R.string.gesture_pill_stroke_width, step = 0.5f,
        dependsOn = "gesture_pill_stroke",
        unitRes = R.string.gesture_unit_dp,
        decimals = 1,
    ),
    pillSlider(
        GesturePillSlider.STROKE_OPACITY, R.string.gesture_pill_stroke_opacity, step = 5f,
        dependsOn = "gesture_pill_stroke",
    ),
    OptionSpec(
        key = "gesture_pill_stroke_color",
        type = OptionType.TEXT,
        titleRes = R.string.gesture_pill_stroke_color,
        dependsOn = "gesture_pill_stroke",
        defaultString = "#FFFFFF",
        summaryRes = R.string.gesture_pill_stroke_color_summary,
    ),
    pillSlider(
        GesturePillSlider.OPACITY, R.string.gesture_pill_opacity, step = 5f,
    ),
    pillSlider(
        GesturePillSlider.BOTTOM, R.string.gesture_pill_bottom, step = 1f,
        unitRes = R.string.gesture_unit_dp,
    ),
    OptionSpec(
        key = "gesture_handle_motion",
        type = OptionType.SWITCH,
        titleRes = R.string.gesture_handle_motion_title,
        summaryRes = R.string.gesture_handle_motion_summary,
        defaultBoolean = true,
        dependsOn = "gesture_handle",
    ),
    OptionSpec(
        key = "gesture_handle_touch_reveal",
        type = OptionType.SWITCH,
        titleRes = R.string.gesture_handle_touch_reveal_title,
        summaryRes = R.string.gesture_handle_touch_reveal_summary,
        defaultBoolean = true,
        dependsOn = "gesture_handle",
    ),
    OptionSpec(
        key = GesturePillSlider.RETURN_HOLD.key,
        type = OptionType.SLIDER,
        titleRes = R.string.gesture_motion_hold_title,
        summaryRes = R.string.gesture_motion_hold_summary,
        defaultFloat = GesturePillSlider.RETURN_HOLD.default,
        dependsOn = "gesture_handle_motion",
        sliderMin = GesturePillSlider.RETURN_HOLD.min,
        sliderMax = GesturePillSlider.RETURN_HOLD.max,
        sliderStep = 20f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.gesture_unit_ms,
        sliderValueLabelRes = R.string.gesture_motion_hold_title,
    ),
    OptionSpec(
        key = GesturePillSlider.FOLLOW_SCALE_X.key,
        legacySliderKey = GesturePillSlider.FOLLOW_SCALE_X.legacyKey,
        type = OptionType.SLIDER,
        titleRes = R.string.gesture_motion_scale_x_title,
        summaryRes = R.string.gesture_motion_scale_summary,
        defaultFloat = GesturePillSlider.FOLLOW_SCALE_X.default,
        dependsOn = "gesture_handle_motion",
        sliderMin = GesturePillSlider.FOLLOW_SCALE_X.min,
        sliderMax = GesturePillSlider.FOLLOW_SCALE_X.max,
        sliderStep = 5f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.gesture_unit_percent,
        sliderValueLabelRes = R.string.gesture_motion_scale_x_title,
    ),
    OptionSpec(
        key = GesturePillSlider.FOLLOW_SCALE_Y.key,
        legacySliderKey = GesturePillSlider.FOLLOW_SCALE_Y.legacyKey,
        type = OptionType.SLIDER,
        titleRes = R.string.gesture_motion_scale_y_title,
        summaryRes = R.string.gesture_motion_scale_summary,
        defaultFloat = GesturePillSlider.FOLLOW_SCALE_Y.default,
        dependsOn = "gesture_handle_motion",
        sliderMin = GesturePillSlider.FOLLOW_SCALE_Y.min,
        sliderMax = GesturePillSlider.FOLLOW_SCALE_Y.max,
        sliderStep = 5f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.gesture_unit_percent,
        sliderValueLabelRes = R.string.gesture_motion_scale_y_title,
    ),
    OptionSpec(
        key = GesturePillSlider.FOLLOW_RANGE_X.key,
        legacySliderKey = GesturePillSlider.FOLLOW_RANGE_X.legacyKey,
        type = OptionType.SLIDER,
        titleRes = R.string.gesture_motion_range_x_title,
        summaryRes = R.string.gesture_motion_range_summary,
        defaultFloat = GesturePillSlider.FOLLOW_RANGE_X.default,
        dependsOn = "gesture_handle_motion",
        sliderMin = GesturePillSlider.FOLLOW_RANGE_X.min,
        sliderMax = GesturePillSlider.FOLLOW_RANGE_X.max,
        sliderStep = 2f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.gesture_unit_dp,
        sliderValueLabelRes = R.string.gesture_motion_range_x_title,
    ),
    OptionSpec(
        key = GesturePillSlider.FOLLOW_RANGE_Y.key,
        legacySliderKey = GesturePillSlider.FOLLOW_RANGE_Y.legacyKey,
        type = OptionType.SLIDER,
        titleRes = R.string.gesture_motion_range_y_title,
        summaryRes = R.string.gesture_motion_range_summary,
        defaultFloat = GesturePillSlider.FOLLOW_RANGE_Y.default,
        dependsOn = "gesture_handle_motion",
        sliderMin = GesturePillSlider.FOLLOW_RANGE_Y.min,
        sliderMax = GesturePillSlider.FOLLOW_RANGE_Y.max,
        sliderStep = 2f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.gesture_unit_dp,
        sliderValueLabelRes = R.string.gesture_motion_range_y_title,
    ),
    OptionSpec(
        key = GesturePillSlider.RETURN_SPEED.key,
        type = OptionType.SLIDER,
        titleRes = R.string.gesture_motion_return_title,
        summaryRes = R.string.gesture_motion_return_summary,
        defaultFloat = GesturePillSlider.RETURN_SPEED.default,
        dependsOn = "gesture_handle_motion",
        sliderMin = GesturePillSlider.RETURN_SPEED.min,
        sliderMax = GesturePillSlider.RETURN_SPEED.max,
        sliderStep = 10f,
        sliderDecimals = 0,
        sliderUnitRes = R.string.gesture_unit_percent,
        sliderValueLabelRes = R.string.gesture_motion_return_title,
    ),
    OptionSpec(
        key = "gesture_handle_global_mode",
        type = OptionType.DROPDOWN,
        titleRes = R.string.gesture_handle_global_mode_title,
        summaryRes = R.string.gesture_handle_global_mode_summary,
        defaultString = "alwaysShow",
        entryResIds = listOf(
            R.string.gesture_mode_always_show,
            R.string.gesture_mode_auto_hide,
            R.string.gesture_mode_always_hide,
        ),
        entryValues = listOf("alwaysShow", "autoHide", "alwaysHide"),
        dependsOn = "gesture_handle",
    ),
    OptionSpec(
        key = "gesture_handle_auto_hide_on_activity",
        type = OptionType.SWITCH,
        titleRes = R.string.gesture_handle_auto_hide_on_activity_title,
        summaryRes = R.string.gesture_handle_auto_hide_on_activity_summary,
        defaultBoolean = true,
        dependsOn = "gesture_handle",
        dependsOnString = "gesture_handle_global_mode",
        dependsOnStringValue = "autoHide",
    ),
    OptionSpec(
        key = "gesture_handle_follow_rules",
        type = OptionType.DROPDOWN,
        titleRes = R.string.gesture_handle_follow_rules_title,
        summaryRes = R.string.gesture_handle_follow_rules_summary,
        defaultString = "follow",
        entryResIds = listOf(
            R.string.gesture_follow_on,
            R.string.gesture_follow_off,
        ),
        entryValues = listOf("follow", "off"),
        dependsOn = "gesture_handle",
    ),
    OptionSpec(
        key = "feature_scope",
        type = OptionType.ARROW,
        titleRes = R.string.features_scope_title,
    ),
    OptionSpec(
        key = "feature_safemode",
        type = OptionType.ARROW,
        titleRes = R.string.features_safemode_title,
    ),
)

private fun pillSlider(
    slider: GesturePillSlider,
    titleRes: Int,
    step: Float,
    dependsOn: String = "gesture_handle",
    unitRes: Int = R.string.gesture_unit_percent,
    decimals: Int = 0,
): OptionSpec = OptionSpec(
    key = slider.key,
    type = OptionType.SLIDER,
    titleRes = titleRes,
    defaultFloat = slider.default,
    dependsOn = dependsOn,
    sliderMin = slider.min,
    sliderMax = slider.max,
    sliderStep = step,
    sliderDecimals = decimals,
    sliderUnitRes = unitRes,
    sliderValueLabelRes = titleRes,
)
