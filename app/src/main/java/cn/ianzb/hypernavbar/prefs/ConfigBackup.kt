package cn.ianzb.hypernavbar.prefs

import android.content.Context
import cn.ianzb.hypernavbar.AppSettings
import cn.ianzb.hypernavbar.BottomBarStyle
import cn.ianzb.hypernavbar.RailStyle
import cn.ianzb.hypernavbar.rules.RulesManager
import cn.ianzb.hypernavbar.xposed.SafeModeReader
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

/**
 * 统一配置导出 / 导入（JSON）。
 *
 * 导入时先完整解析并按 [ConfigBackupValidator] 校验、归一化，全部通过后才写入本地 / 远程偏好，
 * 避免异常备份造成部分写入或启动读取类型崩溃。
 */
object ConfigBackup {

    private const val VERSION_KEY = "backupVersion"
    private const val APP_SETTINGS = "appSettings"
    private const val FEATURE_SETTINGS = "featureSettings"
    private const val SAFE_MODE_PACKAGES = "safeModePackages"

    fun exportJson(context: Context): String {
        val features = JSONObject()
        PrefsStore.getAll().forEach { (key, value) ->
            if (!PrefsStore.isBackupKey(key)) return@forEach
            features.put(key, if (value is Set<*>) JSONArray(value) else value)
        }
        return JSONObject()
            .put(VERSION_KEY, ConfigBackupValidator.FORMAT_VERSION)
            .put(APP_SETTINGS, AppSettings.load(context).copy(
                rulesConfigsJson = RulesManager.exportJson(RulesManager.loadAll(context)).toString(),
            ).toJsonObject())
            .put(FEATURE_SETTINGS, features)
            .apply {
                SafeModeReader.backupEnabledPackages()?.let { put(SAFE_MODE_PACKAGES, JSONArray(it.sorted())) }
            }
            .toString(2)
    }

    /**
     * 在后台线程完成 JSON 解析与完整校验；不修改任何持久化状态。
     * 返回 `null` 表示备份非法或不受支持。
     */
    fun parseJson(
        json: String,
        specs: Map<String, OptionSpec>,
    ): ConfigBackupValidator.ValidatedBackup? = try {
        require(json.length <= ConfigBackupValidator.MAX_JSON_CHARS) { "backup too large" }
        require(!ConfigBackupValidator.exceedsNestingDepth(json)) { "backup nesting too deep" }
        val root = JSONObject(json)
        val raw = if (root.has(VERSION_KEY)) {
            val appSettings = root.opt(APP_SETTINGS) as? JSONObject
                ?: throw IllegalArgumentException("app settings must be an object")
            val features = root.opt(FEATURE_SETTINGS) as? JSONObject
                ?: throw IllegalArgumentException("feature settings must be an object")
            val safePackages = if (root.has(SAFE_MODE_PACKAGES)) {
                root.opt(SAFE_MODE_PACKAGES) as? JSONArray
                    ?: throw IllegalArgumentException("safe mode packages must be an array")
            } else {
                null
            }
            ConfigBackupValidator.RawBackup(
                hasVersion = true,
                version = plainValue(root.get(VERSION_KEY)),
                appSettings = appSettings.toPlainMap(),
                features = features.toPlainMap(),
                safeModePackages = safePackages?.toPlainList(),
            )
        } else {
            // 旧版只导出平铺功能偏好，按原语义合并。
            ConfigBackupValidator.RawBackup(
                hasVersion = false,
                version = null,
                appSettings = null,
                features = root.toPlainMap(),
                safeModePackages = null,
            )
        }
        ConfigBackupValidator.validate(raw, specs)
    } catch (_: Exception) {
        null
    }

    /** 写入已通过完整校验的备份；应在主线程调用以同步更新 Compose 状态。 */
    fun applyValidated(
        context: Context,
        validated: ConfigBackupValidator.ValidatedBackup,
    ): Boolean = try {
        if (validated.versioned) {
            val settings = validated.appSettings
                ?: throw IllegalArgumentException("missing validated app settings")
            AppSettings.save(context, settings.toAppSettings())
            PrefsStore.restoreBackup(validated.features, replace = true)
            validated.safeModePackages?.let(SafeModeReader::restoreEnabledPackages)
            settings.rulesConfigs?.let { configs ->
                try {
                    val arr = JSONArray()
                    configs.forEach { arr.put(it.toJson()) }
                    RulesManager.importFromJson(context, arr)
                } catch (_: Exception) {
                    // 规则配置恢复失败不影响其余设置写入。
                }
            }
        } else {
            PrefsStore.restoreBackup(validated.features, replace = false)
        }
        ConfigState.reload()
        true
    } catch (_: Exception) {
        false
    }

    fun importJson(context: Context, json: String): Boolean {
        val validated = parseJson(json, OptionRegistry.all().associateBy { it.key }) ?: return false
        return applyValidated(context, validated)
    }

    private fun JSONObject.toPlainMap(): Map<String, Any?> {
        require(length() <= ConfigBackupValidator.MAX_KEYS) { "too many keys" }
        val out = LinkedHashMap<String, Any?>(length())
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            out[key] = plainValue(get(key))
        }
        return out
    }

    private fun JSONArray.toPlainList(): List<Any?> {
        // 派生偏好（如规则排除列表）可能大于普通列表上限；具体键的类型与大小由校验器分别限制。
        require(length() <= ConfigBackupValidator.MAX_DERIVED_SET_ITEMS) { "too many list items" }
        return List(length()) { index -> plainValue(get(index)) }
    }

    private fun plainValue(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is Boolean, is String, is Int, is Long, is Float, is Double, is BigInteger, is BigDecimal -> value
        is Number -> value
        is JSONObject -> value.toPlainMap()
        is JSONArray -> value.toPlainList()
        else -> throw IllegalArgumentException("nested or unsupported preference value")
    }

    private fun ConfigBackupValidator.ValidatedAppSettings.toAppSettings(): AppSettings = AppSettings(
        themeMode = themeMode,
        bottomBarStyle = BottomBarStyle.entries.firstOrNull { it.value == bottomBarStyle } ?: BottomBarStyle.HyperOS,
        railStyle = RailStyle.entries.firstOrNull { it.value == railStyle } ?: RailStyle.Left,
        isBlurEnabled = isBlurEnabled,
        applyIntervalMinutes = applyIntervalMinutes,
        autoApplyAfterEdit = autoApplyAfterEdit,
        checkUpdateOnLaunch = checkUpdateOnLaunch,
        language = language,
        forcedMode = forcedMode,
        rulesConfigsJson = rulesConfigs?.let { configs ->
            JSONArray().apply { configs.forEach { put(it.toJson()) } }.toString()
        } ?: "",
        hideLauncherIcon = hideLauncherIcon,
        monetColor = monetColor,
    )
}
