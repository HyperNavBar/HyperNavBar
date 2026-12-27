package cn.ianzb.hypernavbar.ui.screen.rules

import android.annotation.SuppressLint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.RootHelper
import cn.ianzb.hypernavbar.hook.prefs.HookKeys
import cn.ianzb.hypernavbar.prefs.HookBlacklist
import cn.ianzb.hypernavbar.prefs.PrefsStore
import cn.ianzb.hypernavbar.rules.HookRulePublisher
import cn.ianzb.hypernavbar.rules.RootApplier
import cn.ianzb.hypernavbar.rules.RuleCombiner
import cn.ianzb.hypernavbar.rules.RuleConfigSource
import cn.ianzb.hypernavbar.rules.RuleConverter
import cn.ianzb.hypernavbar.rules.RuleFetcher
import cn.ianzb.hypernavbar.rules.RuleMountStrategy
import cn.ianzb.hypernavbar.rules.RuleType
import cn.ianzb.hypernavbar.rules.RulesManager
import cn.ianzb.hypernavbar.ui.component.AppDialog
import cn.ianzb.hypernavbar.ui.component.AppDialogButton
import cn.ianzb.hypernavbar.ui.component.AppDialogButtonRow
import cn.ianzb.hypernavbar.ui.component.AppPageContentWindowInsets
import cn.ianzb.hypernavbar.ui.component.AppPageSafeWindowInsets
import cn.ianzb.hypernavbar.ui.component.AppTopAppBar
import cn.ianzb.hypernavbar.ui.component.AppTopAppBarIconAction
import cn.ianzb.hypernavbar.ui.component.AppTopBarAction
import cn.ianzb.hypernavbar.ui.component.SectionTitle
import cn.ianzb.hypernavbar.ui.component.appPageListPadding
import cn.ianzb.hypernavbar.ui.util.LocalPreferenceBackdrop
import cn.ianzb.hypernavbar.ui.util.PageBodyBackdrop
import cn.ianzb.hypernavbar.ui.util.pageScrollModifiers
import cn.ianzb.hypernavbar.ui.util.rememberBlurBackdrop
import cn.ianzb.hypernavbar.xposed.XposedServiceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.time.Duration.Companion.milliseconds
import top.yukonga.miuix.kmp.basic.Text as MiuixText

private fun getEmptyJsonTemplate(context: android.content.Context): String {
    val date = RuleConverter.todayDataVersion()
    val name = context.getString(R.string.default_rule_name)
    return """{
    "name": "$name",
    "dataVersion": "$date",
    "modules": "navigation_bar_immersive_application_config_new",
    "modifyApps": "modifyApps",
    "NBIRules": {}
}"""
}

/** 模块本体必须 Hook 的系统框架包，始终保留在作用域中；其余应用（含系统应用）不在规则列表即移出。 */
private val SCOPE_ALWAYS_KEEP = setOf("android", "system", "system_server")

private data class PresetSource(val name: String, val summary: String, val url: String)

private fun getPresetSources(context: android.content.Context): List<PresetSource> = listOf(
    PresetSource(context.getString(R.string.preset_community_name), context.getString(R.string.preset_community_summary), RuleConfigSource.PRESET_COMMUNITY_URL),
    PresetSource(context.getString(R.string.preset_official_name), context.getString(R.string.preset_official_summary), RuleConfigSource.PRESET_OFFICIAL_URL),
)

private fun formatElapsedTime(context: android.content.Context, timestamp: Long, @Suppress("UNUSED_PARAMETER") tick: Int): String {
    if (timestamp == 0L) return "—"
    val diff = System.currentTimeMillis() - timestamp
    if (diff < 1000) return context.getString(R.string.rules_just_now)
    val seconds = (diff / 1000).toInt()
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        days > 0 -> context.getString(R.string.rules_time_day, days)
        hours > 0 -> context.getString(R.string.rules_time_hour, hours)
        minutes > 0 -> context.getString(R.string.rules_time_minute, minutes)
        else -> context.getString(R.string.rules_time_second, seconds)
    }
}

@SuppressLint("LocalContext")
@Composable
fun RulesPageView(
    applyIntervalMinutes: Int = 1,
    autoApplyAfterEdit: Boolean = true,
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val title = stringResource(R.string.tab_rules)
    val rulesRootRequiredText = stringResource(R.string.rules_root_required)
    val exportSuccessText = stringResource(R.string.export_success)
    val exportFailedText = stringResource(R.string.export_failed)
    val rulesPresetFailedText = stringResource(R.string.rules_preset_failed)

    val configs = remember { mutableStateListOf<RuleConfigSource>() }
    var isApplying by remember { mutableStateOf(false) }
    var updatingIds by remember { mutableStateOf(emptySet<String>()) }
    var mergedAppCount by remember { mutableIntStateOf(0) }
    var lastApplyTime by remember { mutableLongStateOf(0L) }
    var tick by remember { mutableIntStateOf(0) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var showActionsSheet by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf<RuleConfigSource?>(null) }
    var editingConfig by remember { mutableStateOf<RuleConfigSource?>(null) }
    var actionsTarget by remember { mutableStateOf<RuleConfigSource?>(null) }
    var pendingEditConfig by remember { mutableStateOf<RuleConfigSource?>(null) }
    var pendingDeleteConfig by remember { mutableStateOf<RuleConfigSource?>(null) }
    var hasRoot by remember { mutableStateOf(RootHelper.isRootAvailable) }
    var isCustomApplied by remember { mutableStateOf(false) }
    var ruleType by remember { mutableStateOf(RuleType.CLOUD) }
    var urlInput by remember { mutableStateOf("") }
    var jsonInput by remember { mutableStateOf("") }
    var intervalInput by remember { mutableStateOf("1") }
    var showPresetSheet by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    
    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            toastMessage = null
        }
    }
    var isSaving by remember { mutableStateOf(false) }
    var showJsonEditor by remember { mutableStateOf(false) }

    // Drag-to-reorder state
    var draggedConfigId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    val pageBackdrop = if (isBlurEnabled) rememberBlurBackdrop() else null
    val blurActive = pageBackdrop != null
    val popupBackdrop = LocalPreferenceBackdrop.current
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface

    fun reloadConfigs() {
        val updated = RulesManager.loadAll(context).sortedBy { it.priority }
        configs.clear()
        configs.addAll(updated)
    }

    suspend fun fetchAndParseConfigs(): MutableMap<String, RuleFetcher.FetchResult> {
        val results = mutableMapOf<String, RuleFetcher.FetchResult>()
        for (config in configs) {
            if (!config.enabled) continue
            val content = when {
                config.type == RuleType.LOCAL -> config.jsonContent
                config.cachedContent.isNotEmpty() -> config.cachedContent
                else -> RuleFetcher.fetch(config).getOrNull()?.rawJson ?: ""
            }
            if (content.isEmpty()) continue
            RuleFetcher.parseJson(content).onSuccess { result ->
                results[config.id] = result
            }
        }
        return results
    }

    suspend fun saveApplyState(time: Long, count: Int, isCustom: Boolean) {
        withContext(NonCancellable + Dispatchers.IO) {
            RulesManager.saveApplyState(context, time, count, isCustom)
        }
        mergedAppCount = count
        lastApplyTime = time
        if (isCustom) isCustomApplied = true
    }

    /**
     * 文件挂载（HyperOS 4.0 以下：2.2 / 3.0 / 3.3）：官方基底 + 模块规则覆盖合并后由 Root 写入系统规则文件。
     *
     * 目标文件与格式按系统版本选择（[RuleMountStrategy.fileVersion]）：2.2 写 XML，3.0 / 3.3 写 JSON。
     * 合并结果为空（规则里没有任何应用）时还原官方文件。
     */
    suspend fun applyByRuleFile(mergedJson: JSONObject): Boolean = withContext(Dispatchers.IO) {
        if (!hasRoot) return@withContext false
        val version = RuleMountStrategy.fileVersion(context)
        val targetPath = RuleConverter.getTargetPath(version)
        val payloads = RuleConverter.buildHookPayloads(mergedJson)
        if (payloads.isEmpty()) return@withContext RootApplier.restoreOfficial(targetPath)
        val base = RootApplier.readOfficialBase(version) ?: return@withContext false
        RootApplier.applyRules(RootApplier.buildFileContent(base, payloads, version), targetPath, context.cacheDir)
    }

    /** 合并订阅规则并发布给 Hook 进程（4.0 以下额外以 Root 替换系统规则文件），可选显示结果 Toast */
    suspend fun doApply(cachedResults: MutableMap<String, RuleFetcher.FetchResult>, showToast: Boolean) {
        val mergedJson = RuleCombiner.combine(configs.toList(), cachedResults)
        val totalApps = RuleCombiner.getTotalAppCount(cachedResults)
        val published = withContext(Dispatchers.IO) { HookRulePublisher.publish(mergedJson) }
        // 应用规则时按合并配置重写作用域：
        // - 仅在「强制生效」总开关开启时才有意义：应用进程侧全部 Hook（含非全屏取色）都受其控制，
        //   关闭时不会安装任何 Hook，申请作用域只会把模块注入第三方应用进程、增加被检测风险；
        // - 开启时按 hookExcluded=false（显式要求注入应用进程）申请作用域，已在作用域 / 申请记录中的不重复申请；
        // - 不在规则列表（含 hookExcluded=true 默认排除）却仍在作用域内的应用取消其作用域，规则仍由 system_server 注入生效；
        // - 仅 system（系统框架）始终保留，其余包括系统应用不在规则列表也会被移出。
        // 用户在作用域页手动排除（HookBlacklist）的应用不自动申请，避免注入即闪退。
        // 立即生效前先在后台刷新一次作用域，确保基于 LSPosed 最新状态做增删。
        withContext(Dispatchers.IO) { XposedServiceManager.refreshScope() }
        val required = RuleConverter.scopeRequestPackages(
            mergedJson,
            masterEnabled = PrefsStore.getBoolean(HookKeys.MASTER, false),
            blacklist = HookBlacklist.all(),
        )
        if (required.isNotEmpty()) XposedServiceManager.ensureScope(required)
        // 「手势提示线」开启时，SystemUI 需要保留在作用域内（Hook 仅安装在系统界面进程）
        val gestureEnabled = PrefsStore.getBoolean(HookKeys.GESTURE_HANDLE, false)
        if (gestureEnabled) {
            XposedServiceManager.ensureScope(listOf(XposedServiceManager.SYSTEM_UI_PACKAGE))
        }
        val keepPackages = if (gestureEnabled) {
            SCOPE_ALWAYS_KEEP + XposedServiceManager.SYSTEM_UI_PACKAGE
        } else {
            SCOPE_ALWAYS_KEEP
        }
        val toRemove = withContext(Dispatchers.IO) {
            XposedServiceManager.scope.filter { pkg ->
                pkg !in required && pkg !in keepPackages
            }
        }
        if (toRemove.isNotEmpty()) XposedServiceManager.removeScope(toRemove)

        // HyperOS 4.0 以下（2.2 / 3.0 / 3.3）：规则注入 Hook 不安装，规则改由替换系统规则文件的方式挂载（需要 Root）
        val usesRuleFile = RuleMountStrategy.usesRuleFile()
        if (usesRuleFile && !hasRoot) hasRoot = RootHelper.checkRoot()
        val fileApplied = if (usesRuleFile) applyByRuleFile(mergedJson) else true

        isCustomApplied = published.isNotEmpty() && fileApplied
        saveApplyState(System.currentTimeMillis(), totalApps, isCustomApplied)
        if (showToast) {
            withContext(Dispatchers.Main) {
                @Suppress("LocalContext")
                val text = if (usesRuleFile && !fileApplied) {
                    context.getString(if (hasRoot) R.string.rules_file_apply_failed else R.string.rules_root_required)
                } else {
                    context.getString(R.string.rules_update_success, totalApps)
                }
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Load persisted state
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            reloadConfigs()
        }
        hasRoot = RootHelper.isRootAvailable || RootHelper.checkRoot()
        mergedAppCount = RulesManager.loadAppliedCount(context)
        lastApplyTime = RulesManager.loadLastApplyTime(context)
        isCustomApplied = RulesManager.loadIsCustomApplied(context)
    }

    // 1s ticker: refresh UI + trigger auto-update + auto-apply
    LaunchedEffect(applyIntervalMinutes) {
        while (true) {
            delay(1000.milliseconds)
            tick++

            if (isApplying || updatingIds.isNotEmpty()) continue

            // Auto-update subscriptions
            val current = configs.toList()
            val toUpdate = current.filter {
                it.enabled && it.type == RuleType.CLOUD && it.refreshIntervalMs > 0 &&
                        System.currentTimeMillis() - it.lastRefreshTime >= it.refreshIntervalMs
            }
            if (toUpdate.isNotEmpty()) {
                val ids = toUpdate.map { it.id }.toSet()
                updatingIds = updatingIds + ids
                var anyUpdated = false
                for (cfg in toUpdate) {
                    RuleFetcher.fetch(cfg).onSuccess { result ->
                        RulesManager.updateRefreshTime(context, cfg.id, System.currentTimeMillis(), result.appCount, result.configName, result.rawJson)
                        anyUpdated = true
                    }
                }
                updatingIds = updatingIds - ids
                if (anyUpdated) reloadConfigs()
                continue
            }

            // Auto-apply rules
            val applyIntervalMs = applyIntervalMinutes * 60_000L
            if (applyIntervalMs > 0 && lastApplyTime > 0 &&
                System.currentTimeMillis() - lastApplyTime >= applyIntervalMs
            ) {
                isApplying = true
                scope.launch {
                    try {
                        val cachedResults = fetchAndParseConfigs()
                        if (cachedResults.isNotEmpty()) {
                            doApply(cachedResults, showToast = false)
                        }
                    } finally {
                        isApplying = false
                    }
                }
            }
        }
    }

    fun applyRules() {
        isApplying = true
        scope.launch {
            try {
                val cachedResults = fetchAndParseConfigs()
                if (cachedResults.isNotEmpty()) {
                    doApply(cachedResults, showToast = true)
                }
            } finally {
                isApplying = false
            }
        }
    }

    fun maybeAutoApply() {
        if (autoApplyAfterEdit) {
            applyRules()
        }
    }

    fun resetAddState() {
        showAddSheet = false
        ruleType = RuleType.CLOUD
        urlInput = ""
        jsonInput = ""
        intervalInput = "1"
    }

    fun resetEditState() {
        showEditSheet = false
        editingConfig = null
        urlInput = ""
        jsonInput = ""
        intervalInput = "0"
    }

    fun addConfig() {
        if (isSaving) return
        isSaving = true

        scope.launch {
            try {
                when (ruleType) {
                    RuleType.CLOUD -> {
                        val url = urlInput.trim()
                        if (url.isEmpty()) {
                            return@launch
                        }

                        RuleFetcher.fetch(RuleConfigSource(id = "", url = url, type = RuleType.CLOUD))
                            .fold(
                                onSuccess = { result ->
                                    val intervalMs = (intervalInput.toIntOrNull() ?: 0) * 60_000L
                                    val newConfig = RulesManager.add(
                                        context,
                                        RuleType.CLOUD,
                                        url,
                                        name = result.configName,
                                        appCount = result.appCount
                                    )
                                    RulesManager.update(
                                        context,
                                        newConfig.copy(
                                            refreshIntervalMs = intervalMs,
                                            cachedContent = result.rawJson
                                        )
                                    )
                                    reloadConfigs()
                                    withContext(Dispatchers.Main) {
                                        resetAddState()
                                    }
                                    maybeAutoApply()
                                },
                                onFailure = { e ->
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.rules_fetch_failed, e.message ?: "unknown error"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            )
                    }

                    RuleType.LOCAL -> {
                        var jsonContent = formatNbiJson(jsonInput.trim())
                        if (jsonContent.isEmpty()) {
                            return@launch
                        }
                        // 本地规则保存时，将版本号更新为当天日期
                        jsonContent = RuleConverter.withDataVersion(jsonContent, RuleConverter.todayDataVersion())

                        RuleFetcher.fetch(RuleConfigSource(id = "", jsonContent = jsonContent, type = RuleType.LOCAL))
                            .fold(
                                onSuccess = { result ->
                                    val intervalMs = (intervalInput.toIntOrNull() ?: 0) * 60_000L
                                    val newConfig = RulesManager.add(
                                        context,
                                        RuleType.LOCAL,
                                        "",
                                        jsonContent,
                                        result.configName,
                                        result.appCount
                                    )
                                    RulesManager.update(
                                        context,
                                        newConfig.copy(
                                            refreshIntervalMs = intervalMs,
                                            cachedContent = jsonContent
                                        )
                                    )
                                    reloadConfigs()
                                    withContext(Dispatchers.Main) {
                                        jsonInput = jsonContent
                                        resetAddState()
                                    }
                                    maybeAutoApply()
                                },
                                onFailure = { e ->
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.rules_parse_failed, e.message ?: "unknown error"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            )
                    }
                }
            } finally {
                isSaving = false
            }
        }
    }

    fun editConfig() {
        if (isSaving) return
        isSaving = true

        scope.launch {
            try {
                val dialog = editingConfig ?: return@launch

                var formattedJson = formatNbiJson(jsonInput.trim())
                // 本地规则编辑后最终保存时，将版本号更新为当天日期
                if (dialog.type == RuleType.LOCAL && formattedJson.isNotEmpty()) {
                    formattedJson = RuleConverter.withDataVersion(formattedJson, RuleConverter.todayDataVersion())
                }
                val contentToParse = formattedJson.ifEmpty {
                    if (dialog.type == RuleType.CLOUD) dialog.cachedContent else dialog.jsonContent
                }
                val newAppCount = RuleFetcher.parseJson(contentToParse).fold(
                    onSuccess = { it.appCount },
                    onFailure = { dialog.appCount },
                )
                val updated = if (dialog.type == RuleType.CLOUD) {
                    dialog.copy(
                        url = urlInput.trim().ifEmpty { dialog.url },
                        cachedContent = formattedJson.ifEmpty { dialog.cachedContent },
                        refreshIntervalMs = (intervalInput.toIntOrNull() ?: 0) * 60_000L,
                        appCount = newAppCount,
                    )
                } else {
                    dialog.copy(
                        url = urlInput.trim().ifEmpty { dialog.url },
                        jsonContent = formattedJson.ifEmpty { dialog.jsonContent },
                        refreshIntervalMs = (intervalInput.toIntOrNull() ?: 0) * 60_000L,
                        appCount = newAppCount,
                    )
                }

                withContext(Dispatchers.IO) {
                    RulesManager.update(context, updated)
                }

                withContext(Dispatchers.Main) {
                    val idx = configs.indexOfFirst { it.id == updated.id }
                    if (idx >= 0) {
                        configs[idx] = updated
                    }
                    jsonInput = formattedJson
                    resetEditState()
                    maybeAutoApply()
                }
            } finally {
                isSaving = false
            }
        }
    }

    fun deleteConfig(config: RuleConfigSource) {
        RulesManager.remove(context, config.id)
        reloadConfigs()
        maybeAutoApply()
        showDeleteDialog = null
    }

    fun moveUp(config: RuleConfigSource) {
        RulesManager.moveUp(context, config.id)
        reloadConfigs()
        maybeAutoApply()
        showActionsSheet = false
    }

    fun moveDown(config: RuleConfigSource) {
        RulesManager.moveDown(context, config.id)
        reloadConfigs()
        maybeAutoApply()
        showActionsSheet = false
    }

    LaunchedEffect(ruleType) {
        if (ruleType == RuleType.LOCAL && jsonInput.isEmpty()) {
            jsonInput = getEmptyJsonTemplate(context)
        }
    }

    val jsonFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            try {
                context.contentResolver.openInputStream(it)?.use { input ->
                    jsonInput = input.bufferedReader().readText()
                }
            } catch (_: Exception) {
                Toast.makeText(context, context.getString(R.string.rules_file_read_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val jsonFileSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            try {
                context.contentResolver.openOutputStream(it)?.use { output ->
                    output.write(formatNbiJson(jsonInput).toByteArray())
                }
                Toast.makeText(context, exportSuccessText, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(context, exportFailedText, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(pendingEditConfig) {
        val cfg = pendingEditConfig ?: return@LaunchedEffect
        urlInput = cfg.url
        jsonInput = when (cfg.type) {
            RuleType.LOCAL -> cfg.jsonContent.ifEmpty { getEmptyJsonTemplate(context) }
            RuleType.CLOUD -> cfg.cachedContent.ifEmpty { getEmptyJsonTemplate(context) }
        }
        intervalInput = (cfg.refreshIntervalMs / 60_000).toString()
        editingConfig = cfg
        showActionsSheet = false
        showEditSheet = true
        pendingEditConfig = null
    }

    LaunchedEffect(pendingDeleteConfig) {
        val cfg = pendingDeleteConfig ?: return@LaunchedEffect
        pendingDeleteConfig = null
        showDeleteDialog = cfg
    }

    Scaffold(
        topBar = {
            AppTopAppBar(
                title = title,
                color = barColor,
                backdrop = pageBackdrop,
                scrollBehavior = scrollBehavior,
                actions = {
                    AppTopAppBarIconAction(onClick = { showPresetSheet = true }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Backup.toImageVector(),
                            contentDescription = stringResource(R.string.rules_preset),
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    AppTopAppBarIconAction(onClick = {
                        resetAddState()
                        showAddSheet = true
                    }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                            contentDescription = stringResource(R.string.rules_add),
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                },
            )
        },
        contentWindowInsets = AppPageContentWindowInsets,
    ) { innerPadding ->

        // Preset sources sheet
        GlassBottomSheet(
            modifier = Modifier.windowInsetsPadding(AppPageContentWindowInsets),
            backdrop = popupBackdrop,
            title = stringResource(R.string.rules_preset),
            show = showPresetSheet,
            onDismissRequest = { showPresetSheet = false },
            startAction = {
                AppTopBarAction(glassSurface = true, onClick = { showPresetSheet = false }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = stringResource(R.string.rules_cancel),
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollEndHaptic()
                    .overScrollVertical(),
            ) {
                items(getPresetSources(context)) { preset ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        onClick = {
                            showPresetSheet = false
                            scope.launch {
                                val result = RuleFetcher.fetch(RuleConfigSource(id = "", url = preset.url, type = RuleType.CLOUD)).getOrNull()
                                if (result != null) {
                                    val newConfig = RulesManager.add(context, RuleType.CLOUD, preset.url, name = result.configName, appCount = result.appCount)
                                    RulesManager.updateRefreshTime(context, newConfig.id, System.currentTimeMillis(), result.appCount, result.configName, result.rawJson)
                                    reloadConfigs()
                                    @Suppress("LocalContext")
                                    val presetAddedMsg = context.getString(R.string.rules_preset_added, result.configName)
                                    Toast.makeText(context, presetAddedMsg, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, rulesPresetFailedText, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        showIndication = true,
                    ) {
                        BasicComponent(
                            title = preset.name,
                            summary = preset.summary,
                        )
                    }
                }
                item {
                    Spacer(Modifier.windowInsetsBottomHeight(AppPageSafeWindowInsets))
                }
            }
        }

        // Add subscription sheet
        GlassBottomSheet(
            modifier = Modifier.windowInsetsPadding(AppPageContentWindowInsets),
            backdrop = popupBackdrop,
            title = stringResource(R.string.rules_add),
            show = showAddSheet,
            onDismissRequest = { resetAddState() },
            startAction = {
                AppTopBarAction(glassSurface = true, onClick = { resetAddState() }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = stringResource(R.string.rules_cancel),
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
            endAction = {
                AppTopBarAction(
                    glassSurface = true,
                    onClick = { addConfig() },
                    enabled = !isSaving
                ) {
                    if (isSaving) {
                        InfiniteProgressIndicator()
                    } else {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Ok.toImageVector(),
                            contentDescription = stringResource(R.string.rules_confirm),
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        ) {
            SubscriptionForm(
                ruleType = ruleType,
                onRuleTypeChange = { ruleType = it },
                urlInput = urlInput,
                onUrlChange = { urlInput = it },
                jsonInput = jsonInput,
                onJsonChange = { jsonInput = it },
                intervalInput = intervalInput,
                onIntervalChange = { v -> intervalInput = v.filter(Char::isDigit) },
                jsonFilePicker = jsonFilePicker,
                showInterval = true,
                enabled = !isSaving,
                onOpenEditor = { showJsonEditor = true },
                onExport = {
                    val name = try {
                        JSONObject(jsonInput.trim()).optString("name", "nbi_rules")
                    } catch (_: Exception) {
                        "nbi_rules"
                    }
                    jsonFileSaver.launch("${name}.json")
                },
                onExportCloud = {
                    scope.launch {
                        val results = fetchAndParseConfigs()
                        val merged = RuleCombiner.combine(configs, results)
                        jsonInput = merged.toString(4)
                        val name = try {
                            merged.optString("name", "nbi_rules")
                        } catch (_: Exception) {
                            "nbi_rules"
                        }
                        jsonFileSaver.launch("${name}.json")
                    }
                },
            )
        }

        // Edit subscription sheet
        GlassBottomSheet(
            modifier = Modifier.windowInsetsPadding(AppPageContentWindowInsets),
            backdrop = popupBackdrop,
            title = stringResource(R.string.rules_edit),
            show = showEditSheet,
            onDismissRequest = { resetEditState() },
            startAction = {
                AppTopBarAction(glassSurface = true, onClick = { resetEditState() }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = stringResource(R.string.rules_cancel),
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
            endAction = {
                AppTopBarAction(
                    glassSurface = true,
                    onClick = { editConfig() },
                    enabled = !isSaving
                ) {
                    if (isSaving) {
                        InfiniteProgressIndicator()
                    } else {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Ok.toImageVector(),
                            contentDescription = stringResource(R.string.rules_confirm),
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            },
        ) {
            val cfg = editingConfig
            if (cfg != null) {
                SubscriptionForm(
                    ruleType = cfg.type,
                    onRuleTypeChange = {},
                    urlInput = urlInput,
                    onUrlChange = { urlInput = it },
                    jsonInput = jsonInput,
                    onJsonChange = { jsonInput = it },
                    intervalInput = intervalInput,
                    onIntervalChange = { v -> intervalInput = v.filter(Char::isDigit) },
                    jsonFilePicker = jsonFilePicker,
                    showInterval = cfg.type == RuleType.CLOUD,
                    showTypeSelector = false,
                    isEditMode = true,
                    enabled = !isSaving,
                    onOpenEditor = { showJsonEditor = true },
                    onExport = {
                        val name = try {
                            JSONObject(jsonInput.trim()).optString("name", "nbi_rules")
                        } catch (_: Exception) {
                            "nbi_rules"
                        }
                        jsonFileSaver.launch("${name}.json")
                    },
                    onExportCloud = {
                        scope.launch {
                            val results = fetchAndParseConfigs()
                            val merged = RuleCombiner.combine(configs, results)
                            jsonInput = merged.toString(4)
                            val name = try {
                                merged.optString("name", "nbi_rules")
                            } catch (_: Exception) {
                                "nbi_rules"
                            }
                            jsonFileSaver.launch("${name}.json")
                        }
                    },
                )
            }
        }

        // Delete confirmation dialog
        AppDialog(
            title = stringResource(R.string.rules_delete),
            summary = stringResource(R.string.rules_delete_confirm),
            show = showDeleteDialog != null,
            onDismissRequest = { showDeleteDialog = null }
        ) {
            AppDialogButtonRow {
                AppDialogButton(text = stringResource(R.string.rules_cancel), onClick = { showDeleteDialog = null }, modifier = Modifier.weight(1f))
                AppDialogButton(text = stringResource(R.string.rules_confirm), onClick = { showDeleteDialog?.let { deleteConfig(it) } }, modifier = Modifier.weight(1f), destructive = true)
            }
        }

        // Actions sheet (edit/move/delete/refresh)
        GlassBottomSheet(
            modifier = Modifier.windowInsetsPadding(AppPageContentWindowInsets),
            backdrop = popupBackdrop,
            title = actionsTarget?.name?.ifEmpty { actionsTarget?.url?.ifEmpty { stringResource(R.string.rules_local_rule) } } ?: "",
            show = showActionsSheet,
            onDismissRequest = { showActionsSheet = false },
            startAction = {
                AppTopBarAction(glassSurface = true, onClick = { showActionsSheet = false }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = stringResource(R.string.rules_cancel),
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
            endAction = {
                val cfg = actionsTarget
                if (cfg?.type == RuleType.CLOUD) {
                    AppTopBarAction(
                        glassSurface = true,
                        onClick = {
                            scope.launch {
                                updatingIds = updatingIds + cfg.id
                                RuleFetcher.fetch(cfg).fold(
                                    onSuccess = { result ->
                                        RulesManager.updateRefreshTime(context, cfg.id, System.currentTimeMillis(), result.appCount, result.configName, result.rawJson)
                                        reloadConfigs()
                                        maybeAutoApply()
                                        actionsTarget = actionsTarget?.copy(
                                            lastRefreshTime = System.currentTimeMillis(),
                                            appCount = result.appCount,
                                            name = result.configName,
                                            cachedContent = result.rawJson,
                                        )
                                    },
                                    onFailure = { }
                                )
                                updatingIds = updatingIds - cfg.id
                            }
                        },
                        enabled = cfg.id !in updatingIds,
                    ) {
                        if (cfg.id in updatingIds) {
                            InfiniteProgressIndicator()
                        } else {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                                contentDescription = stringResource(R.string.rules_refresh_manual),
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            },
        ) {
            val cfg = actionsTarget
            if (cfg != null) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollEndHaptic()
                        .overScrollVertical(),
                ) {
                    item {
                        Card(modifier = Modifier.padding(vertical = 6.dp)) {
                            ArrowPreference(title = stringResource(R.string.rules_edit), onClick = { pendingEditConfig = cfg })
                            ArrowPreference(title = stringResource(R.string.rules_move_up), onClick = { moveUp(cfg) })
                            ArrowPreference(title = stringResource(R.string.rules_move_down), onClick = { moveDown(cfg) })
                            ArrowPreference(title = stringResource(R.string.rules_delete), onClick = { showActionsSheet = false; pendingDeleteConfig = cfg })
                        }
                    }
                    item {
                        Spacer(Modifier.windowInsetsBottomHeight(AppPageSafeWindowInsets))
                    }
                }
            }
        }

        // Visual JSON rule editor sheet
        JsonRuleEditorSheet(
            show = showJsonEditor,
            jsonInput = jsonInput,
            onJsonChange = { jsonInput = it },
            onDismiss = { showJsonEditor = false },
        )

        // Main content
        PageBodyBackdrop(pageBackdrop) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .pageScrollModifiers(showTopAppBar = true, topAppBarScrollBehavior = scrollBehavior),
                contentPadding = appPageListPadding(innerPadding, extraBottomPadding)
            ) {
                // Apply section - always at top
                item {
                    SectionTitle(text = stringResource(R.string.rules_apply))
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.rules_apply_now),
                            summary = stringResource(R.string.rules_merged_count, mergedAppCount) +
                                    " · " + if (isApplying) stringResource(R.string.rules_refreshing) else formatElapsedTime(context, lastApplyTime, tick),
                            onClick = if (isApplying) null else ({ applyRules() }),
                            endActions = {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .padding(end = 8.dp), contentAlignment = Alignment.Center
                                ) {
                                    if (isApplying) {
                                        InfiniteProgressIndicator()
                                    } else {
                                        Icon(
                                            imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                                            contentDescription = stringResource(R.string.rules_apply_now),
                                            tint = MiuixTheme.colorScheme.onBackground,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }

                // Subscriptions section
                item {
                    SectionTitle(text = stringResource(R.string.rules_config_count, configs.size), followsContent = true)
                }

                if (configs.isEmpty()) {
                    item {
                        MiuixText(
                            text = stringResource(R.string.rules_no_configs),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp)
                        )
                    }
                }

                itemsIndexed(configs.toList(), key = { _, c -> c.id }) { index, config ->
                    val density = LocalDensity.current
                    val itemHeightPx = with(density) { 72.dp.toPx() }

                    val isDragged = draggedConfigId == config.id

                    val dragModifier = Modifier.pointerInput(config.id) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            draggedConfigId = config.id
                            dragOffsetY = 0f
                            var moved = false
                            try {
                                drag(down.id) { change ->
                                    change.consume()
                                    dragOffsetY += change.position.y - change.previousPosition.y
                                    val threshold = itemHeightPx * 0.55f

                                    while (dragOffsetY > threshold) {
                                        val currentIdx = configs.indexOfFirst { it.id == config.id }
                                        if (currentIdx < 0 || currentIdx >= configs.lastIndex) {
                                            dragOffsetY = threshold
                                            break
                                        }
                                        val mover = configs.removeAt(currentIdx)
                                        configs.add(currentIdx + 1, mover)
                                        dragOffsetY -= itemHeightPx
                                        moved = true
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }

                                    while (dragOffsetY < -threshold) {
                                        val currentIdx = configs.indexOfFirst { it.id == config.id }
                                        if (currentIdx <= 0) {
                                            dragOffsetY = -threshold
                                            break
                                        }
                                        val mover = configs.removeAt(currentIdx)
                                        configs.add(currentIdx - 1, mover)
                                        dragOffsetY += itemHeightPx
                                        moved = true
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            } finally {
                                draggedConfigId = null
                                dragOffsetY = 0f
                                if (moved) {
                                    val reordered = configs.mapIndexed { i, c -> c.copy(priority = i) }
                                    RulesManager.saveAll(context, reordered)
                                    for (i in configs.indices) { configs[i] = reordered[i] }
                                    maybeAutoApply()
                                }
                            }
                        }
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 6.dp)
                            .zIndex(if (isDragged) 1f else 0f)
                            .graphicsLayer {
                                if (isDragged) {
                                    translationY = dragOffsetY
                                }
                            },
                        onClick = { actionsTarget = config; showActionsSheet = true },
                        showIndication = true,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicComponent(
                                title = "${index + 1}. ${config.name.ifEmpty { config.url.ifEmpty { stringResource(R.string.rules_local_rule) } }}",
                                summary = buildString {
                                    append(if (config.type == RuleType.LOCAL) stringResource(R.string.rules_local_prefix) else stringResource(R.string.rules_cloud_prefix))
                                    // Show dataVersion: 本地规则以 jsonContent 为准（cachedContent 仅云端缓存的镜像，编辑后可能滞后）
                                    val content = if (config.type == RuleType.LOCAL) config.jsonContent else config.cachedContent.ifEmpty { config.jsonContent }
                                    if (content.isNotEmpty()) {
                                        try {
                                            val json = JSONObject(content)
                                            val version = json.optString("dataVersion", "")
                                            if (version.isNotEmpty()) append(" $version ·")
                                        } catch (_: Exception) {
                                        }
                                    }
                                    append(" ${stringResource(R.string.rules_app_count, config.appCount)}")
                                    if (config.type == RuleType.CLOUD) {
                                        append(" · ")
                                        append(if (config.id in updatingIds) stringResource(R.string.rules_refreshing) else formatElapsedTime(context, config.lastRefreshTime, tick))
                                    }
                                },
                                startAction = {
                                    RuleDragHandle(
                                        enabled = config.enabled,
                                        modifier = dragModifier,
                                    )
                                },
                                enabled = config.enabled,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = { enabled ->
                                    val updated = config.copy(enabled = enabled)
                                    RulesManager.update(context, updated)
                                    val idx = configs.indexOfFirst { it.id == config.id }
                                    if (idx >= 0) configs[idx] = updated
                                    maybeAutoApply()
                                },
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(52.dp, 32.dp),
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun RuleDragHandle(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val color = if (enabled) {
        MiuixTheme.colorScheme.onSurfaceVariantActions
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }
    val label = stringResource(R.string.rules_drag_handle)
    Box(
        modifier = Modifier
            .size(40.dp)
            .semantics { contentDescription = label }
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val radius = 1.5.dp.toPx()
            val xs = floatArrayOf(size.width * 0.32f, size.width * 0.68f)
            val ys = floatArrayOf(size.height * 0.25f, size.height * 0.5f, size.height * 0.75f)
            for (x in xs) {
                for (y in ys) {
                    drawCircle(color = color, radius = radius, center = Offset(x, y))
                }
            }
        }
    }
}

@Composable
private fun SubscriptionForm(
    ruleType: RuleType,
    onRuleTypeChange: (RuleType) -> Unit,
    urlInput: String,
    onUrlChange: (String) -> Unit,
    jsonInput: String,
    onJsonChange: (String) -> Unit,
    intervalInput: String,
    onIntervalChange: (String) -> Unit,
    jsonFilePicker: androidx.activity.result.ActivityResultLauncher<String>,
    showInterval: Boolean,
    showTypeSelector: Boolean = true,
    isEditMode: Boolean = false,
    enabled: Boolean = true,
    onOpenEditor: () -> Unit = {},
    onExport: () -> Unit = {},
    onExportCloud: () -> Unit = {},
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .scrollEndHaptic()
            .overScrollVertical(),
    ) {
        if (showTypeSelector) {
            item {
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = stringResource(R.string.rules_cloud),
                        onClick = { onRuleTypeChange(RuleType.CLOUD) },
                        modifier = Modifier.weight(1f),
                        colors = if (ruleType == RuleType.CLOUD) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                        enabled = enabled,
                    )
                    TextButton(
                        text = stringResource(R.string.rules_local),
                        onClick = { onRuleTypeChange(RuleType.LOCAL) },
                        modifier = Modifier.weight(1f),
                        colors = if (ruleType == RuleType.LOCAL) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                        enabled = enabled,
                    )
                }
            }
        }
        item {
            if (ruleType == RuleType.CLOUD) {
                TextField(
                    modifier = Modifier.padding(vertical = 4.dp),
                    value = urlInput,
                    onValueChange = onUrlChange,
                    label = stringResource(R.string.rules_add_url),
                    singleLine = true,
                    enabled = enabled,
                )
                if (isEditMode) {
                    // Edit mode: show visual edit for cloud cache
                    TextButton(
                        text = stringResource(R.string.rules_visual_edit),
                        onClick = onOpenEditor,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            } else {
                TextField(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .height(180.dp),
                    value = jsonInput,
                    onValueChange = onJsonChange,
                    label = stringResource(R.string.rules_json_content),
                    singleLine = false,
                    enabled = enabled,
                )
                if (isEditMode) {
                    // Edit mode: visual edit alone, import+export together
                    TextButton(
                        text = stringResource(R.string.rules_visual_edit),
                        onClick = onOpenEditor,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(
                            text = stringResource(R.string.rules_import_file),
                            onClick = { jsonFilePicker.launch("application/json") },
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.rules_export_file),
                            onClick = onExport,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    // Add mode: visual edit + export together, import alone
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(
                            text = stringResource(R.string.rules_visual_edit),
                            onClick = onOpenEditor,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                        TextButton(
                            text = stringResource(R.string.rules_export_file),
                            onClick = onExport,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TextButton(
                        text = stringResource(R.string.rules_import_file),
                        onClick = { jsonFilePicker.launch("application/json") },
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
        if (showInterval) {
            item {
                TextField(
                    modifier = Modifier.padding(vertical = 4.dp),
                    value = intervalInput,
                    onValueChange = onIntervalChange,
                    label = stringResource(R.string.rules_add_interval),
                    singleLine = true,
                    enabled = enabled,
                )
            }
        }
        item {
            Spacer(Modifier.windowInsetsBottomHeight(AppPageSafeWindowInsets))
        }
    }
}
