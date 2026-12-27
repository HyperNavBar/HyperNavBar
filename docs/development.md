# 开发规范（组件与交互）

> 本文档同步自脚手架 [MiuixGuiTemplate](https://github.com/Ianzb/MiuixGuiTemplate) 0.5.4 的接口文档（`docs/API.md`）与二次开发指南（`docs/CUSTOMIZE.md`）中与本项目相关的通用规范，组件名与路径已按本项目调整。修改相关代码前请先阅读本文档。

<br>

## 1. 配置项与依赖

### 1.1 依赖前置：始终显示、禁用灰显

需要前置选项解锁的功能**必须始终显示**；前置未满足时统一为**禁用（灰显）**，**禁止隐藏**——不得使用 `AnimatedVisibility` 或条件渲染按配置值隐藏组件或分区。依赖一律用 `OptionSpec.dependsOn`（`+ dependsOnValue`）声明，由 `rememberDependencyEnabled(spec)` 统一判定 `enabled`。

**系统版本要求**同样用声明式表达：`OptionSpec.osRequirement`（`NONE` / `IMMERSIVE` / `OS_4`，取值见 `prefs/OsRequirement.kt`，判定统一走 `SystemVersion`）。未满足时与依赖未满足一致——**禁用灰显、不隐藏**，并在所属分区标题下显示对应说明；依赖链上任一前置项被版本禁用时，下级选项一并禁用。

### 1.2 多级依赖链

依赖支持**多级链**（如 总开关 → 功能开关 → 滑条）：`rememberDependencyEnabled` 会沿 `dependsOn` 向上逐级检查，链上任意一环节未满足时，组件同样置灰不可交互。

<br>

## 2. 滑条（`HookSliderCard`）

- `masterKey` 非空时，卡片顶部渲染一个 `SwitchPreference`（标题取 `spec.titleRes`），其开关状态**只控制滑块启用 / 禁用**（`enabled = enabled && masterEnabled`）；滑块**始终显示**，不随开关隐藏。
- **标题必须用 `sliderValueLabelRes`（可直接复用 `titleRes` 的字符串资源）**：该标签显示在滑块行**数值左侧**，与滑块同属一个组件；`sliderUnitRes` 显示在数值**右侧**作为单位后缀（如 `%`、`dp`）。两者都不设时，组件才会退化为「滑动组件外部的独立标题」（规范不推荐）。
- 点击滑块行空白打开贴底玻璃弹层，显示最小值、最大值、当前值和默认值，并提供「取消 / 恢复默认 / 确定」。文本、数值弹层使用 GlassTextField；包名列表通过统一应用选择页多选。

<br>

## 3. 功能页提示与搜索

功能首页显示分组入口，版本要求和生效条件放在对应二级页顶部。搜索从功能页顶栏，或悬浮玻璃底栏的搜索按钮打开，结果点击后定位到命中的单张卡片并灰色闪烁，或打开二级页面并在进入转场落位后滚动定位、闪烁目标卡片（统一规范见「搜索结果定位与高亮规范」）。官方 GlassSearchOverlay 通过结果滚动驱动渐进模糊并遵循背景模糊设置。宽屏可在搜索时切换侧栏形态，保留关键词并实时调整搜索框和结果位置。

功能首页的分组入口通过 `AppSubPage` 打开，设置页复用 `SubPageScaffold` 和 `HookOptionView`。作用域和安全模式从功能首页的「模块」卡片组打开。全局搜索通过 `HookSubPage` 索引各组设置。

<br>

## 4. 主页 Pager 手势与横向拖拽子组件

主页 `HorizontalPager` 采用 Cross-Axis 拦截模式（`userScrollEnabled = false` + 自实现拖拽接管，见 `MainActivity`）。该模式在 `PointerEventPass.Initial` 阶段（父级先收到事件）消费横向拖拽，**页面内需要横向拖动的组件（如滑条）默认收不到手势、无法拖动**。

本项目在 `ui/util/PagerSwipeOverride.kt`（改编自 miuix `PagerGestureUtils.horizontalPagerSwipeOverride`，Apache-2.0）提供放行机制：

- **Pager 侧**：以 `Modifier.pagerSwipeOverride(pagerState = pagerState)` 替代 miuix 的 `pagerGestureOverride`；其余配置（`userScrollEnabled = false`、`pageNestedScrollConnection = PagerGestureNestedScrollConnection`）保持不变。
- **子组件侧**：`Modifier.claimPagerSwipe()` 在按下时同步「认领」本次手势（只观察、不消费事件），被认领的手势 Pager 不再拦截翻页。`HookSliderCard` 已内置；自定义横向拖拽子组件必须手工挂上。
- 非拖拽区域的左右滑动切页、惯性分页、触控板滚轮 / Pan 翻页、无障碍翻页均不受影响。

<br>

## 5. Root 检测时机

`XposedServiceManager.checkRoot()` 会真正拉起一次 `su`，在部分 Root 管理器上会弹出授权 / 使用提示，因此只在两个时机调用：

1. 应用启动时（`XposedServiceManager.init()`，以及主页启动时的一次检测）；
2. 用户在主页**手动点按状态卡片**时。

**不要**做定时轮询，也不要在每次回到前台时检测；其余场景一律复用上一次结果（`isRootAvailable` / `rootChecked`）。

<br>

## 6. 跨进程配置读取（`HookPrefs.registerListener`）

Hook 侧 `HookPrefs` 提供 `registerListener(onChange)`，用于需要「改配置即时生效」的功能。宿主 / 框架不支持偏好变化监听时会**静默忽略**，此时功能退化为目标进程重启后生效——因此**不要把它当作唯一生效路径**，仍要在使用点按当前配置读取（或 `init()` 时）套用一次。

## 7. HyperOS 4 玻璃组件

顶栏统一走 `AppTopAppBar`。顶栏采样全宽正文，弹层通过 LocalPreferenceBackdrop 采样含顶栏的页面。根 Scaffold 在采样层之外绘制弹层。下拉、对话框和底部弹层使用 miuix Glass 组件，从 `LocalPreferenceBackdrop` 读取背景并在根 Scaffold 的弹层宿主渲染。关闭背景模糊时传入空背景，由组件渲染实色材质。

新增顶栏动作使用 `AppTopBarAction`，文本对话框动作使用 `AppDialogButton`。项目通过 Android SDK 37.2 编译以兼容 miuix 0.9.5-rc06。

## 8. 卡片分组标题

常规分组标题使用 `SectionTitle`。位于页面顶部的标题沿用 miuix 内边距，接在上一张卡片或说明后的标题传入 `followsContent = true`，由组件统一增加 12 dp 的组间留白。相邻分组之间的卡片无需另加底部间距。

## 9. 宽屏二级页与默认外观

作用域、安全模式和许可证页用 AppSubPage 路由接入主导航。通过 rememberOpenAppSubPage 打开，独立 Activity 入口继续复用相同内容，并提供外层 Scaffold 承载弹层。宽屏二级页取消主标签高亮，选择侧栏标签时直接退出二级路由。侧栏形变的留白在布局阶段计算，标题透明度在绘制阶段读取。App 模块编译目标为 JVM 21。

页面安全区按每条边取系统栏、窗口标题栏和挖孔占用的最大值。顶栏、搜索框和搜索结果共用横向安全区，并在布局起始边加入实时侧栏宽度。主页面和许可证列表通过 `appPageListPadding` 接入，作用域与安全模式复用 `SubPageScaffold`。关于页标志与列表共用边距，背景和玻璃采样层保持全宽。对话框与规则底部弹层按窗口安全区定位，横屏切换旋转方向时分别读取当前窗口的左右 inset。

默认使用悬浮底栏、宽屏左侧面板和背景模糊，已保存的界面配置继续生效。安全模式页直接显示应用列表。设置页使用 AppCardRow 和 appGroupedCardItems 按行加载，以字符串资源 ID 作为行键。分组统一处理首尾圆角、外边距和模糊采样接缝。

## 模板 0.9.0

应用内更新从 HyperNavBar 的 GitHub Release 选取与发布工作流命名一致的 APK，下载至应用缓存，校验包名与版本后交给 Android 安装器。Monet 自定义色与界面设置一同保存。

新版设置备份按 `backupVersion` 区分结构，保存应用设置、规则订阅、功能偏好及已连接时可读取的安全模式开关。旧版平铺功能配置和 HyperNavBar 旧版设置备份仍可导入。

## 模板 0.9.1

应用选择统一使用 `AppPickerContract` / `AppPickerActivity`：支持按名称或包名搜索、多选与仅看已选，取消返回 `null`，确认返回选中的包名列表；功能页包名列表不再使用多行输入对话框。作用域列表搜索栏改用 `AppListSearchBar`。

底栏位于主导航的主路由内，进入二级页或返回时跟随首页一起转场。设置页在后台线程限量读取备份（`ConfigBackupValidator.MAX_JSON_CHARS`），完整校验并归一化后在主线程写入；规则订阅随应用设置一起校验恢复，安全模式包名列表为可选字段。规则发布与作用域流程写入的派生偏好（`DerivedPrefKeys`）随备份原样保存，校验时按派生类型放宽字符串与集合长度上限。Root 操作统一经 `RootCommandPolicy` 校验构造命令，执行带超时和输出上限。

自动崩溃计数只统计目标主进程，系统框架只统计 `system_server`；手动安全模式仍对所有进程生效。依赖同步 miuix 0.9.5-rc06、Compose BOM 2026.12.00、AndroidX、DexKit 2.3.1 与 CommonMark 0.33.0。

## 模板 0.9.2

搜索浮层常驻组合在主路由 `AppPageRoute.Main` 条目内（`Scaffold` 之后的同级 `Box` 子节点），不随二级页面入栈出栈销毁重组：浮层跟随 `Main` 条目一起参与 `NavDisplay` 的标准转场（`NavTransitions.MiuixDefault` + `NavDisplayEffects`），从搜索结果进入二级页时作为下层页面平移并叠加暗幕，返回时反向还原并露出原搜索页。点击导航项（底栏 / 侧栏）时关闭搜索、清空待处理搜索键并退出二级页。

返回事件通过 `SearchBackScope` 提供子 `NavigationEventDispatcher`（父分发器为 Activity 宿主分发器，而非 `Main` 条目分发器，保证二级页退场动画期间仍能接管返回），仅在 `searchState.expanded && !isSubPage` 时启用：根页面打开搜索时返回交给搜索浮层关闭；进入二级页后交回 `NavDisplay` 的预测返回，避免误关底层搜索会话；二级页退场动画期间页面已出栈，此时再次返回直接交给搜索浮层关闭搜索，而不是落到 Activity 默认返回退出应用。

搜索结果由常驻的 `AppSearchResults` 与 `AppSearchIndex` 提供：点击分区结果关闭搜索并交给 `HookOptionsPage` 定位目标卡片；点击子页面结果保留搜索会话、清除焦点并收起键盘，搜索页随 `Main` 条目作为下层页面参与标准转场，返回后可原样恢复关键词、结果和滚动位置。依赖新增 `androidx.navigationevent` 1.2.0。

### 搜索结果定位与高亮规范（强制统一）

所有接入全局搜索的页面都通过 `HookOptionsPage` / `HookSectionList` 的搜索跳转逻辑完成定位与强调，实现位于 `ui/component/pref/SearchJump.kt`、`HookOptionsPage.kt`、`HookSectionList.kt` 与 `ui/component/search/AppSearchJump.kt`。不得在页面里另写滚动 / 闪烁逻辑，也不得在调用处改写下列目标、层级与数值。

- **目标解析**：`buildSearchTargets` 将配置键映射为 `SearchTarget.Section(section, specKey)`（本页卡片）或 `SearchTarget.SubPage(subPage, path, specKey)`（子页面卡片）。直接键优先，`masterKey` 仅在未被任何配置项直接占用时作为别名指向引用它的卡片，同一别名先出现者生效；配置键在分区与子页面重复属于配置错误（后遍历的子页面生效，且会绕过本页卡片定位闪烁），本页已有入口卡片的项（如「模块」分组的作用域、安全模式）不得再登记为 `HookSubPage`。目标卡片是命中的那一张 `OptionSpec` 渲染块（滑块主开关行 + 滑块行、单选组等视为同一张卡片），不是整个分区卡片组。`AppSearchIndex` 的摘要路径与子页面标记由同一份目标表派生。
- **时序**：本页目标先等搜索浮层收起 `APP_SEARCH_OVERLAY_TRANSITION_MS`（400 ms）再滚动与高亮；子页面目标打开页面后等转场落位 `SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS`（500 ms）再滚动与高亮。新请求取消旧请求；用户手势打断滚动时以用户操作为准。
- **两步滚动与顶栏同步**：① `animateScrollToItem(leadingItemCount + sectionIndex)` 把分区小标题滚到顶栏下沿；② 通过 `onGloballyPositioned` 坐标锚点计算目标卡片位置，按 `searchJumpVisibilityDelta` 追加一次最小 `animateScrollBy`，使卡片完整落在「顶栏下沿 ~ 底部内边距上沿」之间（已完整可见不滚动，底边越界则最小下滚，顶边越界则回滚到顶边对齐，卡片高于可视区则顶边对齐）。两次滚动结束后按最终位置同步顶栏：已离开顶部时 `heightOffset = heightOffsetLimit`、`contentOffset = -饱和距离`；仍在顶部时归零；仅当顶栏已量出折叠高度（`heightOffsetLimit < 0f && heightOffsetLimit > -10_000f`）时才写入。不得通过改 `contentPadding`、插入占位项或直接改 `firstVisibleItemIndex` 凑位置。
- **目标卡片高亮**：只通过 `HookOptionView(modifier = …)` 作用于命中卡片根节点，严禁整组 `Card` 或分区标题变色。颜色为 `MiuixTheme.colorScheme.onSurface` 以 `drawBehind` 叠加在卡片背面（峰值不透明度 `0.12f`）；2 次脉冲，每次 140 ms 渐入 + 360 ms 渐出，间隔 80 ms，共 1080 ms，使用 `tween` 遵守系统动画时长缩放；进度仅在绘制阶段读取，开始与结束归零，滚动与顶栏同步完成后才播放。
- **二级页面定位与交接**：`AppSearchJump` 为进程内单例；`HookOptionsPage` 每次新搜索跳转先 `clear()`，命中子页面项时 `request(specKey)` 后再 `HookSubPage.onOpen()`。二级页面用 `HookSectionList` 渲染分区，进入组合后读取并 `consume` 一次、解析本页目标，未命中本页时静默丢弃；独立 Activity 二级页与主导航内二级页走同一路径，无需改 `onOpen: () -> Unit` 签名。`HookSectionList` 也支持 `externalSearchKey`；HyperNavBar 的二级页通过 `topContent` 承载顶部提示并在定位时计入前置项，通过 `showTitle` 控制单分区页是否隐藏与页面标题重复的分区小标题。
- **唯一数值来源**：`ui/component/pref/SearchJump.kt`（调用处与页面不得覆盖）：`SEARCH_JUMP_HIGHLIGHT_PEAK_ALPHA = 0.12f`、`SEARCH_JUMP_HIGHLIGHT_FADE_IN_MS = 140`、`SEARCH_JUMP_HIGHLIGHT_FADE_OUT_MS = 360`、`SEARCH_JUMP_HIGHLIGHT_GAP_MS = 80L`、`SEARCH_JUMP_HIGHLIGHT_PULSES = 2`、`SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS = 500L`。
