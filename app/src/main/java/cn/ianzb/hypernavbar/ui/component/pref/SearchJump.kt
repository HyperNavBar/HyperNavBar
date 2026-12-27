package cn.ianzb.hypernavbar.ui.component.pref

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults

/**
 * 搜索结果定位的页内目标。
 *
 * - [Section]：目标在本页分区内，定位到 [section] 中的 [specKey] 卡片（命中 `masterKey` 时同样归属到
 *   引用它的那张配置项卡片）。
 * - [SubPage]：目标在子页面内，由调用方交接 [specKey] 并直接打开子页面（见
 *   [cn.ianzb.hypernavbar.ui.component.search.AppSearchJump] 与 [HookSectionList]）。
 */
internal sealed interface SearchTarget {
    data class Section(val section: HookSection, val specKey: String) : SearchTarget
    data class SubPage(val subPage: HookSubPage, val path: List<Int>, val specKey: String) : SearchTarget
}

/**
 * 一次页内搜索定位请求（目标为本页分区内的某张卡片）。
 *
 * 按实例区分（不使用数据类相等性），保证连续两次命中同一个目标也能重新触发定位与高亮动画。
 */
internal class SearchJumpRequest(val target: SearchTarget.Section)

/** 递归展开子页面，并记录每层的标题路径（用于搜索结果摘要）。 */
internal fun flattenSubPages(
    subPages: List<HookSubPage>,
    prefix: List<Int> = emptyList(),
): List<Pair<HookSubPage, List<Int>>> = subPages.flatMap { subPage ->
    val path = prefix + subPage.titleRes
    listOf(subPage to path) + flattenSubPages(subPage.subPages, path)
}

/**
 * 建立「配置键 → 搜索目标」映射，解析优先级统一如下：
 *
 * 1. **直接命中优先**：配置项自身的 `key` 永远指向该项所在的分区与卡片（子页面项指向子页面及其中的卡片）；
 * 2. **别名次之**：`masterKey`（如滑块的主开关键）只有在它没有被任何配置项直接占用时，
 *    才补位指向引用它的那张配置项卡片；
 * 3. 同一别名被多处引用时，先出现的生效；配置键在分区与子页面重复属于配置错误，后遍历的子页面生效。
 */
internal fun buildSearchTargets(
    sections: List<HookSection>,
    flatSubPages: List<Pair<HookSubPage, List<Int>>>,
): Map<String, SearchTarget> = buildMap {
    sections.forEach { section ->
        section.specs.forEach { spec ->
            put(spec.key, SearchTarget.Section(section, spec.key))
        }
    }
    flatSubPages.forEach { (subPage, path) ->
        subPage.specs.forEach { spec ->
            put(spec.key, SearchTarget.SubPage(subPage, path, spec.key))
        }
    }
    sections.forEach { section ->
        section.specs.forEach { spec ->
            spec.masterKey?.let { alias ->
                putIfAbsent(alias, SearchTarget.Section(section, spec.key))
            }
        }
    }
    flatSubPages.forEach { (subPage, path) ->
        subPage.specs.forEach { spec ->
            spec.masterKey?.let { alias ->
                putIfAbsent(alias, SearchTarget.SubPage(subPage, path, spec.key))
            }
        }
    }
}

/** 搜索定位高亮：主题 `onSurface`（浅色近黑、深色近白）叠加在目标卡片底色上的峰值不透明度（灰色闪烁）。 */
internal const val SEARCH_JUMP_HIGHLIGHT_PEAK_ALPHA = 0.12f

/** 搜索定位高亮：单次脉冲渐入时长（毫秒）。 */
internal const val SEARCH_JUMP_HIGHLIGHT_FADE_IN_MS = 140

/** 搜索定位高亮：单次脉冲渐出时长（毫秒）。 */
internal const val SEARCH_JUMP_HIGHLIGHT_FADE_OUT_MS = 360

/** 搜索定位高亮：两次脉冲之间的停顿（毫秒）。 */
internal const val SEARCH_JUMP_HIGHLIGHT_GAP_MS = 80L

/** 搜索定位高亮：脉冲次数。 */
internal const val SEARCH_JUMP_HIGHLIGHT_PULSES = 2

/** 二级页面由搜索命中打开后的等待时长（毫秒）：等页面进入转场基本落位后再滚动与闪烁。 */
internal const val SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS = 500L

/**
 * 在目标卡片背面叠加搜索定位高亮（灰色闪烁）。
 *
 * 只画一层半透明 `color` 垫在卡片内容之下（默认主题 `onSurface`，与把卡片底色向 `onSurface`
 * 插值等价），不改卡片底色、文字颜色与控件状态；分区卡片组由父级 `Card` / `squircleSurface`
 * 裁剪，因此位于组首、组尾的卡片自动贴合圆角，中间卡片为通栏矩形。
 *
 * [progress] 在绘制阶段读取（0..1），动画逐帧只触发重绘，不会引起重组。
 */
internal fun Modifier.searchJumpHighlight(
    progress: () -> Float,
    color: Color,
): Modifier = drawBehind {
    val fraction = progress().coerceIn(0f, 1f)
    if (fraction > 0f) {
        drawRect(color = color.copy(alpha = SEARCH_JUMP_HIGHLIGHT_PEAK_ALPHA * fraction))
    }
}

/**
 * 播放一次搜索定位高亮：[SEARCH_JUMP_HIGHLIGHT_PULSES] 次脉冲，每次
 * 「渐入 [SEARCH_JUMP_HIGHLIGHT_FADE_IN_MS] ms → 渐出 [SEARCH_JUMP_HIGHLIGHT_FADE_OUT_MS] ms」，
 * 两次之间停顿 [SEARCH_JUMP_HIGHLIGHT_GAP_MS] ms，总时长 1080 ms。
 *
 * 使用 `tween` 驱动，遵守系统动画时长缩放（系统关闭动画时脉冲直接结束，不闪烁）。
 * 开始与结束都归零，重复触发不会残留亮度。
 */
internal suspend fun Animatable<Float, AnimationVector1D>.playSearchJumpHighlight() {
    snapTo(0f)
    repeat(SEARCH_JUMP_HIGHLIGHT_PULSES) { index ->
        if (index > 0) delay(SEARCH_JUMP_HIGHLIGHT_GAP_MS)
        animateTo(1f, tween(durationMillis = SEARCH_JUMP_HIGHLIGHT_FADE_IN_MS))
        animateTo(0f, tween(durationMillis = SEARCH_JUMP_HIGHLIGHT_FADE_OUT_MS))
    }
    snapTo(0f)
}

/**
 * 计算让目标卡片完整落入可视区所需的追加滚动距离（像素）。
 *
 * 坐标基准：可视区顶部（顶栏下方）为 0，向下为正；返回正数表示继续向下滚动（内容上移），
 * 负数表示向上回滚，0 表示已完整可见、无需追加滚动。
 *
 * 规则：
 * - 卡片高度 ≥ 可视区高度：卡片顶边对齐可视区顶部（优先展示卡片上半部分）；
 * - 卡片顶边越过可视区顶部：回滚到顶边对齐；
 * - 卡片底边越过可视区底部：向下滚动到卡片底边对齐可视区底部（最小滚动量）；
 * - 其余情况不滚动。
 */
internal fun searchJumpVisibilityDelta(
    cardTop: Float,
    cardHeight: Float,
    viewportHeight: Float,
): Float {
    if (viewportHeight <= 0f || cardHeight <= 0f) return 0f
    return when {
        cardHeight >= viewportHeight -> cardTop
        cardTop < 0f -> cardTop
        cardTop + cardHeight > viewportHeight -> cardTop + cardHeight - viewportHeight
        else -> 0f
    }
}

/**
 * 搜索定位期间的坐标锚点：目标分区项根节点与目标卡片根节点的布局坐标。
 *
 * 两者是祖先 / 后代关系，只用于计算目标卡片在分区项内的纵向偏移；由 `onGloballyPositioned`
 * 写入普通字段，不进入组合状态，避免滚动逐帧触发布局或重组。
 */
internal class SearchJumpAnchor {
    var section: LayoutCoordinates? = null
    var card: LayoutCoordinates? = null

    fun reset() {
        section = null
        card = null
    }
}

/**
 * 搜索定位状态（[HookOptionsPage] 与 [HookSectionList] 共用）。
 *
 * 持有当前定位请求（驱动目标分区 / 卡片挂载坐标采集与高亮修饰符）、高亮脉冲进度与坐标锚点。
 * 主页面和二级页面使用完全相同的定位与高亮实现，规则见 docs/development.md「搜索结果定位与高亮规范」。
 */
@Stable
internal class SearchJumpState {

    var request by mutableStateOf<SearchJumpRequest?>(null)
        internal set

    val flash = Animatable(0f)

    val anchor = SearchJumpAnchor()

    /** 开始一次新的定位请求：复位锚点并切换目标（高亮进度在 [executeJump] 开始时归零）。 */
    fun start(target: SearchTarget.Section) {
        anchor.reset()
        request = SearchJumpRequest(target)
    }

    /** 目标分区项根节点修饰符：仅目标分区挂载坐标采集。 */
    fun sectionModifier(section: HookSection): Modifier {
        val target = request?.target
        return if (target?.section == section) {
            Modifier.onGloballyPositioned { anchor.section = it }
        } else {
            Modifier
        }
    }

    /** 卡片根节点修饰符：仅目标卡片挂载坐标采集与灰色高亮。 */
    fun cardModifier(section: HookSection, specKey: String, highlightColor: Color): Modifier {
        val target = request?.target
        return if (target != null && target.section == section && target.specKey == specKey) {
            Modifier
                .onGloballyPositioned { anchor.card = it }
                .searchJumpHighlight(progress = { flash.value }, color = highlightColor)
        } else {
            Modifier
        }
    }
}

/** 顶栏「折叠饱和距离」（像素）：与 demo 一致，越过这段距离后带区 / 渐变模糊达到满强度。 */
@Composable
internal fun rememberSearchJumpSaturatePx(): Float {
    val density = LocalDensity.current
    return with(density) {
        maxOf(
            GlassTopAppBarDefaults.RampStart + GlassTopAppBarDefaults.RampDistance,
            GlassTopAppBarDefaults.ProgressiveBlurRampDistance,
        ).toPx()
    }
}

/**
 * 执行一次页内搜索定位：
 * 等页面 / 浮层转场落位（[waitMs]）→ 分区锚点滚动 → 目标卡片完整可见 → 顶栏同步（可选）→ 灰色闪烁。
 */
internal suspend fun SearchJumpState.executeJump(
    target: SearchTarget.Section,
    sections: List<HookSection>,
    listState: LazyListState,
    scrollBehavior: ScrollBehavior?,
    leadingItemCount: Int,
    saturatePx: Float,
    waitMs: Long,
) {
    val sectionIndex = sections.indexOf(target.section)
    if (sectionIndex < 0) {
        request = null
        return
    }
    // 新一次定位开始：高亮进度归零（同时取消可能仍在播放的旧脉冲），避免新目标继承旧进度。
    flash.snapTo(0f)
    anchor.reset()
    // 等浮层收起 / 页面转场落位后再滚动与高亮，避免动画叠加。
    delay(waitMs)
    // ① 分区锚点：把目标分区（含小标题）滚到顶栏下方；topContent 等前置项计入 leadingItemCount。
    val sectionItemIndex = leadingItemCount + sectionIndex
    listState.animateScrollToItem(sectionItemIndex)
    // ② 目标卡片：分区较长或卡片被底部遮挡时，追加最小滚动让目标卡片完整可见。
    listState.ensureTargetCardVisible(sectionItemIndex, anchor)
    // ③ 顶栏：程序化滚动不经过 nestedScroll，按最终滚动位置补齐折叠 / 展开状态。
    if (scrollBehavior != null) syncTopBarAfterSearchJump(scrollBehavior, listState, saturatePx)
    // ④ 高亮：仅目标卡片播放两次灰色脉冲（结束后进度归零）。
    flash.playSearchJumpHighlight()
    // 定位与高亮结束：清空请求以移除高亮修饰符并复位锚点。
    anchor.reset()
    request = null
}

/**
 * 目标分区项落位后，按需追加最小滚动，让目标卡片完整落在「顶栏下方、底部安全区上方」的可视区内。
 *
 * 依赖请求期间挂在目标分区 / 目标卡片上的 `onGloballyPositioned`：
 * 卡片顶边在可视区坐标系中的位置 = 分区项在列表中的偏移（`LazyListItemInfo.offset`，
 * 0 即顶栏下方）+ 卡片相对分区项根节点的纵向偏移；可视区高度取
 * `viewportEndOffset - afterContentPadding`（即列表高度扣除顶栏与底部内边距）。
 */
private suspend fun LazyListState.ensureTargetCardVisible(
    sectionItemIndex: Int,
    anchor: SearchJumpAnchor,
) {
    // 目标卡片可能在本轮滚动的最后一帧才完成首次布局，最多等几帧让坐标回调送达。
    var frames = 0
    while ((anchor.section == null || anchor.card == null) && frames < 3) {
        withFrameNanos { }
        frames++
    }
    val sectionCoordinates = anchor.section ?: return
    val cardCoordinates = anchor.card ?: return
    if (!sectionCoordinates.isAttached || !cardCoordinates.isAttached) return
    val info = layoutInfo
    val itemInfo = info.visibleItemsInfo.firstOrNull { it.index == sectionItemIndex } ?: return
    val cardTop = itemInfo.offset +
        sectionCoordinates.localPositionOf(cardCoordinates, Offset.Zero).y
    val viewportHeight = (info.viewportEndOffset - info.afterContentPadding).toFloat()
    val delta = searchJumpVisibilityDelta(
        cardTop = cardTop,
        cardHeight = cardCoordinates.size.height.toFloat(),
        viewportHeight = viewportHeight,
    )
    if (delta != 0f) animateScrollBy(delta)
}

/**
 * 程序化定位结束后，把顶栏同步成「手动滑到该位置」应有的状态：
 * - 列表已离开顶部（`firstVisibleItemIndex > 0` 或 `firstVisibleItemScrollOffset > 0`）：
 *   收起大标题（`heightOffset = heightOffsetLimit`）并使带区 / 渐进模糊饱和（`contentOffset = -饱和距离`）；
 * - 列表仍在顶部：顶栏展开、带区 / 模糊复位。
 */
private fun syncTopBarAfterSearchJump(
    scrollBehavior: ScrollBehavior,
    listState: LazyListState,
    saturatePx: Float,
) {
    val state = scrollBehavior.state
    val scrolledAway = listState.firstVisibleItemIndex > 0 ||
        listState.firstVisibleItemScrollOffset > 0
    if (!scrolledAway) {
        state.heightOffset = 0f
        state.contentOffset = 0f
        return
    }
    // 顶栏尚未完成首次测量时 heightOffsetLimit 仍是 -Float.MAX_VALUE，不能直接用作折叠目标。
    if (state.heightOffsetLimit < 0f && state.heightOffsetLimit > -10_000f) {
        state.heightOffset = state.heightOffsetLimit
        state.contentOffset = -saturatePx
    }
}
