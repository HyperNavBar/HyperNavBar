package cn.ianzb.hypernavbar.ui.component.pref

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.hook.rule.SystemVersion
import cn.ianzb.hypernavbar.prefs.ConfigState
import cn.ianzb.hypernavbar.prefs.OptionRegistry
import cn.ianzb.hypernavbar.prefs.OptionSpec
import cn.ianzb.hypernavbar.prefs.OptionType
import cn.ianzb.hypernavbar.ui.component.AppLazyPage
import cn.ianzb.hypernavbar.ui.component.AppSectionCard
import cn.ianzb.hypernavbar.ui.component.AppTopAppBarIconAction
import cn.ianzb.hypernavbar.ui.component.search.APP_SEARCH_OVERLAY_TRANSITION_MS
import cn.ianzb.hypernavbar.ui.component.search.AppSearchIndex
import cn.ianzb.hypernavbar.ui.component.search.AppSearchJump
import cn.ianzb.hypernavbar.ui.component.sectionCardPadding
import cn.ianzb.hypernavbar.ui.util.LocalPreferenceBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/**
 * 一个组件分区。
 *
 * @param titleRes 分区标题（中文描述）字符串资源。
 * @param specs 分区内包含的配置项，按顺序渲染。
 * @param titleEn 英文组件名，非空时以「中文（English）」拼接。**仅用于模板示例展示 API 英文名**；
 *   实际功能页应省略该参数，保持单语言小标题。
 */
data class HookSection(
    val titleRes: Int,
    val specs: List<OptionSpec>,
    val titleEn: String = "",
)

/**
 * 子页面搜索入口：把子页面内的配置项并入父页面搜索（支持多级嵌套）。
 *
 * 子页面自身不必再放搜索栏，其功能统一由最上层页面的搜索栏检索；命中后调用对应层级的
 * [onOpen] 直接打开目标页面，目标页面使用 [HookSectionList] 渲染时会在进入后滚动定位并
 * 灰色闪烁命中的卡片。嵌套时搜索结果摘要以「父 / 子」路径展示。
 *
 * @param titleRes 子页面标题，作为搜索结果摘要（多级路径）的一部分。
 * @param specs 该层子页面直接包含的配置项（通常已在 App 启动时注册到 [OptionRegistry]，此处用于建立搜索映射）。
 * @param onOpen 点击搜索结果时打开该子页面。
 * @param subPages 更深一层的子页面，递归并入搜索。
 */
data class HookSubPage(
    val titleRes: Int,
    val specs: List<OptionSpec>,
    val onOpen: () -> Unit,
    val subPages: List<HookSubPage> = emptyList(),
)

/** 分区标题：默认仅渲染 `titleRes`；`titleEn` 非空时拼接为 `中文（English）`（仅示例 / API 展示用）。 */
@Composable
fun hookSectionTitle(section: HookSection): String = buildString {
    append(stringResource(section.titleRes))
    if (section.titleEn.isNotBlank()) {
        append("（").append(section.titleEn).append("）")
    }
}

/**
 * 通用组件页面：顶栏 + 分区列表。
 *
 * - 自动注册分区内全部 [OptionSpec] 到 [OptionRegistry]，标题 / 摘要接入全局搜索；
 * - 页面本身不再内联搜索栏：全局搜索命中本页的配置项后，通过 [externalSearchKey] 定位到
 *   命中配置项所在的目标卡片（滚动 + 卡片级灰色闪烁，规范见 docs/development.md「搜索结果定位与高亮规范」），
 *   子页面内的功能则交接目标键并直接打开对应子页面；
 * - 通过 [subPages] 可把子页面内的功能并入搜索（支持多级 [HookSubPage.subPages] 递归）；
 * - 背景模糊等模块配置由 [isBlurEnabled] 控制。
 *
 * @param title 页面标题。
 * @param sections 组件分区列表。
 * @param subPages 子页面入口：把子页面（及其嵌套子页面）内的配置项并入搜索（不渲染在本页）。
 * @param isBlurEnabled 是否启用背景模糊。
 * @param extraBottomPadding 额外底部内边距（用于底部导航栏遮挡）。
 * @param topContent 页面顶部提示区（显示在列表上方）；为空则不显示。
 * @param onArrowClick 箭头卡片点击回调，参数为被点击的 [OptionSpec]。
 * @param customActionPackages 额外注入重启应用的包名（供二次开发直接暴露自定义应用）。
 * @param topBarActions 顶栏右侧扩展槽（显示在自动生成的「重启应用」按钮之前），为空则不显示。
 * @param sectionActions 分区内追加的自定义入口。
 * @param externalSearchKey 由全局搜索（底栏 / 顶栏搜索入口）命中的配置键：本页据此定位到对应卡片，
 *   或交接给对应子页面并打开；为 null 表示没有待处理项。
 * @param onExternalSearchHandled [externalSearchKey] 接管完毕后的回调（父级据此清空状态）。
 */
@Composable
fun HookOptionsPage(
    title: String,
    sections: List<HookSection>,
    subPages: List<HookSubPage> = emptyList(),
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    topContent: (@Composable () -> Unit)? = null,
    onArrowClick: (OptionSpec) -> Unit = {},
    customActionPackages: List<String> = emptyList(),
    topBarActions: (@Composable () -> Unit)? = null,
    sectionActions: @Composable (HookSection) -> Unit = {},
    externalSearchKey: String? = null,
    onExternalSearchHandled: () -> Unit = {},
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    var showQuickActions by remember { mutableStateOf(false) }
    // 全局搜索定位状态（与二级页面 HookSectionList 共用同一套实现）与顶栏折叠饱和距离。
    val searchJumpState = remember { SearchJumpState() }
    val saturatePx = rememberSearchJumpSaturatePx()

    // 递归展开子页面（记录标题路径），供搜索 / 包名汇总 / 注册使用。
    val flatSubPages = remember(subPages) { flattenSubPages(subPages) }

    // 汇总「包名列表」选项中的包名，并叠加二次开发注入的自定义包名。
    val allSpecs = sections.flatMap { it.specs } + flatSubPages.flatMap { it.first.specs }
    val configActionPackages = allSpecs
        .filter { it.type == OptionType.PACKAGE_LIST }
        .flatMap { parsePackageList(ConfigState.string(it.key, it.defaultString)) }
    val quickActionPackages = remember(configActionPackages, customActionPackages) {
        (configActionPackages + customActionPackages).distinct()
    }

    // 配置键 → 搜索目标（本页分区内的具体卡片 / 子页面及其中的卡片），含滑块主开关等被引用的别名键。
    val searchTargets = remember(sections, flatSubPages) {
        buildSearchTargets(sections, flatSubPages)
    }

    LaunchedEffect(sections, flatSubPages) {
        OptionRegistry.registerAll(allSpecs)
    }

    // 搜索结果摘要：从同一份搜索目标表派生「配置键 → 分区 / 子页面路径」，
    // 保证摘要路径与定位目标（直接键优先、masterKey 别名）完全一致。
    LaunchedEffect(searchTargets) {
        val labels = searchTargets.mapValues { (_, target) ->
            when (target) {
                is SearchTarget.Section -> listOf(target.section.titleRes)
                is SearchTarget.SubPage -> target.path
            }
        }
        val subPageKeys = searchTargets.filterValues { it is SearchTarget.SubPage }.keys
        AppSearchIndex.putAll(labels, subPageKeys)
    }

    // 处理父级传入的一次性搜索键（立即回调清空父级状态）：
    // - 本页配置项：转为页内定位请求，由下方请求 effect 执行定位与灰色闪烁；
    // - 子页面配置项：先把目标键交接给目标二级页面（AppSearchJump），再打开页面，
    //   由目标页面的 HookSectionList 消费后定位并闪烁。
    LaunchedEffect(externalSearchKey) {
        val key = externalSearchKey ?: return@LaunchedEffect
        onExternalSearchHandled()
        // 每次新的搜索跳转先清掉上一次未消费的二级页面交接键，避免旧键残留。
        AppSearchJump.clear()
        when (val target = searchTargets[key] ?: return@LaunchedEffect) {
            is SearchTarget.Section -> searchJumpState.start(target)
            is SearchTarget.SubPage -> {
                AppSearchJump.request(target.specKey)
                target.subPage.onOpen()
            }
        }
    }

    // 本页搜索定位（统一规范见 docs/development.md「搜索结果定位与高亮规范」）：
    // 等浮层收起 → 分区锚点滚动 → 目标卡片完整可见 → 顶栏状态同步 → 目标卡片灰色闪烁。
    LaunchedEffect(searchJumpState.request) {
        val target = searchJumpState.request?.target ?: return@LaunchedEffect
        searchJumpState.executeJump(
            target = target,
            sections = sections,
            listState = listState,
            scrollBehavior = scrollBehavior,
            leadingItemCount = if (topContent != null) 1 else 0,
            saturatePx = saturatePx,
            waitMs = APP_SEARCH_OVERLAY_TRANSITION_MS,
        )
    }

    AppLazyPage(
        title = title,
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        listState = listState,
        scrollBehavior = scrollBehavior,
        // 本页是唯一可搜索的页面：顶栏搜索入口只在这里出现（底栏入口同样只在功能页）。
        topBarSearchAction = true,
        topBarActions = {
            topBarActions?.invoke()
            if (quickActionPackages.isNotEmpty()) {
                AppTopAppBarIconAction(onClick = { showQuickActions = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                        modifier = Modifier.size(28.dp),
                        contentDescription = stringResource(R.string.quick_action_title),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    ) {
        // 页面搜索入口统一放在容器层（底栏 / 顶栏，见 AppSearchOverlay），列表本身不再内联搜索栏，
        // 因此这里始终渲染完整内容，命中结果时由上面的 LaunchedEffect 定位并高亮目标卡片。
        if (topContent != null) {
            item(key = "top_content") { topContent() }
        }

        sections.forEach { section ->
            item(key = section.titleRes) {
                HookSectionCard(
                    section = section,
                    modifier = searchJumpState.sectionModifier(section),
                ) {
                    section.specs.forEach { spec ->
                        HookOptionView(
                            spec = spec,
                            modifier = searchJumpState.cardModifier(
                                section = section,
                                specKey = spec.key,
                                highlightColor = MiuixTheme.colorScheme.onSurface,
                            ),
                            onArrowClick = { onArrowClick(spec) },
                            backdrop = LocalPreferenceBackdrop.current,
                        )
                    }
                    sectionActions(section)
                }
            }
        }
    }

    if (showQuickActions) {
        QuickActionDialog(
            packages = quickActionPackages,
            onDismiss = { showQuickActions = false },
        )
    }
}

/**
 * 组件分区卡片：`SmallTitle`（`中文（English）`）+ 卡片容器。
 *
 * 搜索定位高亮不再作用于整张分区卡片，而是由 [HookOptionsPage] / [HookSectionList] 挂到命中的
 * 那张卡片（[HookOptionView] 的 `modifier`）上，见 [searchJumpHighlight]。
 */
@Composable
fun HookSectionCard(
    section: HookSection,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    content: @Composable () -> Unit,
) {
    val osVersion = remember { SystemVersion.current() }
    val unmetNoteRes = section.specs
        .map { it.osRequirement }
        .firstOrNull { it.noteRes != 0 && !it.satisfiedBy(osVersion) }
        ?.noteRes
    if (unmetNoteRes == null) {
        AppSectionCard(
            title = if (showTitle) hookSectionTitle(section) else null,
            modifier = modifier,
        ) {
            content()
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            if (showTitle) SmallTitle(text = hookSectionTitle(section))
            MiuixText(
                text = stringResource(unmetNoteRes),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            )
            Card(
                modifier = Modifier.sectionCardPadding(),
            ) {
                content()
            }
        }
    }
}
