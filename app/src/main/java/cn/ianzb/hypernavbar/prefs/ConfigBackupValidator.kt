package cn.ianzb.hypernavbar.prefs

import cn.ianzb.hypernavbar.hook.device.DeviceType
import cn.ianzb.hypernavbar.rules.RuleConfigSource
import cn.ianzb.hypernavbar.rules.RuleType
import java.math.BigDecimal
import java.math.BigInteger

/**
 * 配置备份的纯 Kotlin 校验策略（不依赖 Android API，便于单测）。
 *
 * 所有值在写入前一次性完成校验并归一化；任何非法值都拒绝整份备份，避免部分写入。
 */
object ConfigBackupValidator {

    const val FORMAT_VERSION = 1

    /** 导入文件大小上限（字符数，约 2 MiB）。 */
    const val MAX_JSON_CHARS = 2 * 1024 * 1024
    const val MAX_JSON_NESTING_DEPTH = 16

    const val MAX_KEYS = 4096
    const val MAX_APP_SETTINGS_KEYS = 32
    const val MAX_STRING_LENGTH = 4096
    private const val MAX_PACKAGE_LIST_CHARS = 256 * 1024
    const val MAX_LIST_ITEMS = 512
    const val MAX_DERIVED_SET_ITEMS = MAX_KEYS
    const val MAX_SAFE_MODE_PACKAGES = 128
    const val MAX_RULES = 256
    private const val MAX_RULE_KEYS = 32

    private const val MAX_KEY_LENGTH = 160
    private val KEY_REGEX = Regex("[A-Za-z0-9_.-]+")
    private val PACKAGE_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val PACKAGE_SPLIT_REGEX = Regex("[,\\s;，；]+")
    private val CHOICE_VALUE_REGEX = Regex("[A-Za-z0-9_.#:/+\\-]{0,128}")

    private val THEME_MODES = setOf("System", "Light", "Dark", "MonetSystem", "MonetLight", "MonetDark")
    private val LANGUAGES = setOf("", "zh-CN", "en")
    private val FORCED_MODES = setOf("auto", "2.2", "3.0", "3.3", "4.0")
    private val RULE_TYPES = setOf("CLOUD", "LOCAL")
    private val DEVICE_TYPES = setOf(
        DeviceType.OVERRIDE_AUTO,
        DeviceType.PHONE.key,
        DeviceType.PAD.key,
        DeviceType.FOLD.key,
    )

    data class RawBackup(
        val hasVersion: Boolean,
        val version: Any?,
        val appSettings: Map<String, Any?>?,
        val features: Map<String, Any?>?,
        val safeModePackages: List<Any?>?,
    )

    data class ValidatedAppSettings(
        val themeMode: String,
        val bottomBarStyle: Int,
        val railStyle: Int,
        val isBlurEnabled: Boolean,
        val checkUpdateOnLaunch: Boolean,
        val language: String,
        val hideLauncherIcon: Boolean,
        val monetColor: Int?,
        val applyIntervalMinutes: Int,
        val autoApplyAfterEdit: Boolean,
        val forcedMode: String,
        val rulesConfigs: List<RuleConfigSource>?,
    )

    data class ValidatedBackup(
        val versioned: Boolean,
        val appSettings: ValidatedAppSettings?,
        val features: Map<String, Any?>,
        val safeModePackages: Set<String>?,
    )

    fun validate(raw: RawBackup, specs: Map<String, OptionSpec>): ValidatedBackup {
        if (!raw.hasVersion) {
            val features = validateFeatures(raw.features ?: fail("missing feature settings"), specs)
            return ValidatedBackup(
                versioned = false,
                appSettings = null,
                features = features,
                safeModePackages = null,
            )
        }
        val version = integralLong(raw.version) ?: fail("invalid backup version")
        require(version == FORMAT_VERSION.toLong()) { "unsupported backup version: $version" }
        val appSettings = validateAppSettings(raw.appSettings ?: fail("missing app settings"))
        val features = validateFeatures(raw.features ?: fail("missing feature settings"), specs)
        val safePackages = raw.safeModePackages?.let(::validateSafeModePackages)
        return ValidatedBackup(
            versioned = true,
            appSettings = appSettings,
            features = features,
            safeModePackages = safePackages,
        )
    }

    fun isValidPackageName(value: String): Boolean = PACKAGE_REGEX.matches(value)

    /** 解析前扫描嵌套深度，避免恶意深层 JSON 触发解析器递归溢出。 */
    fun exceedsNestingDepth(json: String, maxDepth: Int = MAX_JSON_NESTING_DEPTH): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in json) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > maxDepth) return true
                }
                '}', ']' -> if (depth > 0) depth--
            }
        }
        return false
    }

    private fun validateAppSettings(raw: Map<String, Any?>): ValidatedAppSettings {
        require(raw.size <= MAX_APP_SETTINGS_KEYS) { "too many app settings" }
        val themeMode = raw.stringOr("themeMode", "System")
        require(themeMode in THEME_MODES) { "invalid theme mode" }
        val monetColor = when (val value = raw["monetColor"]) {
            null -> null
            is Number -> {
                require(!isFloatingPoint(value)) { "invalid monet color" }
                val long = integralLong(value) ?: fail("invalid monet color")
                require(long in Int.MIN_VALUE..Int.MAX_VALUE) { "invalid monet color" }
                long.toInt()
            }
            else -> fail("invalid monet color")
        }
        val legacyBottom = legacyBottomBarStyle(
            raw.booleanOr("isFloatingNavbar", false),
            raw.booleanOr("isLiquidGlass", false),
        )
        val bottomBarStyle = if (raw.containsKey("bottomBarStyle")) {
            val value = integralLong(raw["bottomBarStyle"]) ?: fail("invalid bottom bar style")
            require(value in 1L..2L) { "invalid bottom bar style" }
            value.toInt()
        } else {
            legacyBottom
        }
        val railStyle = if (raw.containsKey("railStyle")) {
            val value = integralLong(raw["railStyle"]) ?: fail("invalid rail style")
            require(value in 0L..2L) { "invalid rail style" }
            value.toInt()
        } else {
            2
        }
        val language = raw.stringOr("language", "")
        require(language in LANGUAGES) { "invalid language" }
        val forcedMode = raw.stringOr("forcedMode", "auto")
        require(forcedMode in FORCED_MODES) { "invalid forced mode" }
        val applyInterval = raw.integralOr("applyIntervalMinutes", 1L)
        require(applyInterval in 0L..Int.MAX_VALUE.toLong()) { "invalid apply interval" }
        return ValidatedAppSettings(
            themeMode = themeMode,
            bottomBarStyle = bottomBarStyle,
            railStyle = railStyle,
            isBlurEnabled = raw.booleanOr("isBlurEnabled", true),
            checkUpdateOnLaunch = raw.booleanOr("checkUpdateOnLaunch", true),
            language = language,
            hideLauncherIcon = raw.booleanOr("hideLauncherIcon", false),
            monetColor = monetColor,
            applyIntervalMinutes = applyInterval.toInt(),
            autoApplyAfterEdit = raw.booleanOr("autoApplyAfterEdit", true),
            forcedMode = forcedMode,
            rulesConfigs = validateRulesConfigs(raw),
        )
    }

    private fun validateRulesConfigs(raw: Map<String, Any?>): List<RuleConfigSource>? {
        if (!raw.containsKey("rulesConfigs")) return null
        val list = raw["rulesConfigs"] as? List<*> ?: fail("expected list for rulesConfigs")
        require(list.size <= MAX_RULES) { "too many rules configs" }
        return list.map { item -> validateRuleConfig(item) }
    }

    private fun validateRuleConfig(item: Any?): RuleConfigSource {
        val map = item as? Map<*, *> ?: fail("expected object for rules config")
        require(map.size <= MAX_RULE_KEYS) { "too many fields in rules config" }
        val typeName = map.ruleString("type", RuleType.CLOUD.name)
        require(typeName in RULE_TYPES) { "invalid rule config type" }
        return RuleConfigSource(
            id = map.ruleString("id", ""),
            type = RuleType.valueOf(typeName),
            url = map.ruleString("url", ""),
            jsonContent = map.ruleString("jsonContent", "", MAX_JSON_CHARS),
            cachedContent = map.ruleString("cachedContent", "", MAX_JSON_CHARS),
            name = map.ruleString("name", ""),
            priority = map.ruleInt("priority", 0, min = 0),
            lastRefreshTime = map.ruleLong("lastRefreshTime", 0L, min = 0L),
            refreshIntervalMs = map.ruleLong("refreshIntervalMs", 60_000L, min = 0L),
            appCount = map.ruleInt("appCount", 0, min = 0),
            enabled = map.ruleBoolean("enabled", true),
        )
    }

    private fun Map<*, *>.ruleString(key: String, default: String, maxChars: Int = MAX_STRING_LENGTH): String {
        val value = this[key] ?: return default
        val text = value as? String ?: fail("expected string for rule field $key")
        require(text.length <= maxChars) { "rule field $key too long" }
        require(!hasForbiddenControlChars(text)) { "invalid control characters in rule field $key" }
        return text
    }

    private fun Map<*, *>.ruleInt(key: String, default: Int, min: Int = Int.MIN_VALUE): Int {
        val value = this[key] ?: return default
        val long = integralLong(value) ?: fail("expected integer for rule field $key")
        require(long >= min.toLong() && long <= Int.MAX_VALUE.toLong()) { "invalid rule field $key" }
        return long.toInt()
    }

    private fun Map<*, *>.ruleLong(key: String, default: Long, min: Long = Long.MIN_VALUE): Long {
        val value = this[key] ?: return default
        val long = integralLong(value) ?: fail("expected integer for rule field $key")
        require(long >= min) { "invalid rule field $key" }
        return long
    }

    private fun Map<*, *>.ruleBoolean(key: String, default: Boolean): Boolean {
        val value = this[key] ?: return default
        return value as? Boolean ?: fail("expected boolean for rule field $key")
    }

    private fun validateFeatures(
        raw: Map<String, Any?>,
        specs: Map<String, OptionSpec>,
    ): Map<String, Any?> {
        require(raw.size <= MAX_KEYS) { "too many preference keys" }
        val out = LinkedHashMap<String, Any?>(raw.size)
        raw.forEach { (key, value) ->
            validateKey(key)
            out[key] = validateFeatureValue(key, value, specs[key])
        }
        return out
    }

    private fun validateKey(key: String) {
        require(key.isNotEmpty() && key.length <= MAX_KEY_LENGTH) { "invalid preference key length" }
        require(KEY_REGEX.matches(key)) { "invalid preference key" }
        require(!key.startsWith("runtime_")) { "runtime preference cannot be imported" }
        require(!key.startsWith(PrefsStore.KEY_PREFIX)) { "prefixed preference key is invalid" }
    }

    private fun validateFeatureValue(key: String, value: Any?, spec: OptionSpec?): Any? {
        if (value == null) return null
        if (key == DeviceContextKey) {
            val text = value as? String ?: fail("invalid device type")
            require(text in DEVICE_TYPES) { "invalid device type" }
            return text
        }
        // 规则发布 / 作用域流程写入的派生键：不属于用户配置，但可能包含较大的规则载荷或应用集合，
        // 按派生键类型放宽通用字符串 / 列表上限，避免正常导出的备份被拒绝。
        if (DerivedPrefKeys.isRulePayload(key) || key == DerivedPrefKeys.GESTURE_VISIBILITY_RULES) {
            return validateDerivedString(key, value)
        }
        if (key == DerivedPrefKeys.RULE_EXCLUDED_PACKAGES || key == DerivedPrefKeys.SCOPE_REQUESTED_PACKAGES) {
            return validateDerivedStringSet(key, value)
        }
        if (key == DerivedPrefKeys.RULE_PAYLOAD_COUNT) {
            val count = integralLong(value) ?: fail("expected integer for $key")
            require(count in 0L..Int.MAX_VALUE.toLong()) { "invalid $key" }
            return count.toInt()
        }
        if (spec == null) return validateUnknownValue(key, value)
        return when (spec.type) {
            OptionType.SWITCH, OptionType.CHECKBOX, OptionType.ARROW ->
                value as? Boolean ?: fail("expected boolean for $key")

            OptionType.SLIDER -> validateSlider(key, value, spec)
            OptionType.DROPDOWN, OptionType.SPINNER, OptionType.RADIO ->
                validateChoice(key, value, spec)
            OptionType.TEXT -> validateText(key, value, spec)
            OptionType.PACKAGE_LIST -> validatePackageList(key, value, spec)
        }
    }

    private fun validateSlider(key: String, value: Any?, spec: OptionSpec): Float {
        val numeric: Double = when {
            value is Number && !isBoolean(value) -> value.toDouble()
            else -> fail("expected number for $key")
        }
        require(numeric.isFinite()) { "non-finite slider value for $key" }
        require(numeric >= spec.sliderMin.toDouble() && numeric <= spec.sliderMax.toDouble()) {
            "slider value out of range for $key"
        }
        val result = numeric.toFloat()
        require(result.isFinite()) { "slider value overflow for $key" }
        return result
    }

    private fun validateChoice(key: String, value: Any?, spec: OptionSpec): String {
        val normalized = value as? String ?: fail("expected string choice for $key")
        if (spec.entryValues.isNotEmpty()) {
            require(normalized in spec.entryValues) { "unsupported choice value for $key" }
        } else {
            require(CHOICE_VALUE_REGEX.matches(normalized)) { "invalid choice value for $key" }
        }
        return normalized
    }

    private fun validateText(key: String, value: Any?, spec: OptionSpec): String {
        val text = value as? String ?: fail("expected string for $key")
        val normalized = validateString(text)
        if (spec.textValidator != null) {
            require(spec.textValidator.invoke(normalized)) { "text validator rejected $key" }
        }
        return normalized
    }

    private fun validatePackageList(key: String, value: Any?, spec: OptionSpec): String {
        val candidates: List<String> = when (value) {
            is String -> {
                require(value.length <= MAX_PACKAGE_LIST_CHARS) { "package list too long for $key" }
                splitPackages(value)
            }
            is List<*> -> {
                require(value.size <= MAX_LIST_ITEMS) { "package list too large for $key" }
                value.map { item ->
                    val text = item as? String ?: fail("expected string package for $key")
                    validateString(text)
                }
            }
            is Set<*> -> {
                require(value.size <= MAX_LIST_ITEMS) { "package list too large for $key" }
                value.map { item ->
                    val text = item as? String ?: fail("expected string package for $key")
                    validateString(text)
                }
            }
            else -> fail("expected package list for $key")
        }
        val packages = candidates.flatMap { splitPackages(it) }
            .distinct()
        require(packages.size <= MAX_LIST_ITEMS) { "package list too large for $key" }
        val normalized = packages.joinToString("\n")
        require(normalized.length <= MAX_PACKAGE_LIST_CHARS) { "package list too long for $key" }
        packages.forEach { pkg ->
            require(PACKAGE_REGEX.matches(pkg)) { "invalid package name for $key" }
        }
        if (spec.textValidator != null) {
            require(spec.textValidator.invoke(normalized)) { "package list validator rejected $key" }
        }
        return normalized
    }

    private fun splitPackages(raw: String): List<String> =
        raw.split(PACKAGE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun validateUnknownValue(key: String, value: Any?): Any? = when (value) {
        null -> null
        is Boolean -> value
        is Number -> {
            if (isFloatingPoint(value)) {
                val d = value.toDouble()
                require(d.isFinite() && kotlin.math.abs(d) <= Float.MAX_VALUE) { "invalid number for $key" }
                val f = d.toFloat()
                require(f.isFinite()) { "invalid number for $key" }
                f
            } else {
                val l = integralLong(value) ?: fail("invalid integer for $key")
                if (l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else l
            }
        }
        is String -> {
            validateString(value)
        }
        is List<*> -> {
            require(value.size <= MAX_LIST_ITEMS) { "list too large for $key" }
            value.mapTo(LinkedHashSet()) { item ->
                val text = item as? String ?: fail("expected string list for $key")
                validateString(text)
            }
        }
        is Set<*> -> {
            require(value.size <= MAX_LIST_ITEMS) { "list too large for $key" }
            value.mapTo(LinkedHashSet()) { item ->
                val text = item as? String ?: fail("expected string list for $key")
                validateString(text)
            }
        }
        else -> fail("unsupported value for $key")
    }

    private fun validateString(value: String): String {
        require(value.length <= MAX_STRING_LENGTH) { "string value too long" }
        require(!hasForbiddenControlChars(value)) { "invalid control characters" }
        return value
    }

    private fun validateDerivedString(key: String, value: Any?): String {
        val text = value as? String ?: fail("expected string for $key")
        require(text.length <= MAX_JSON_CHARS) { "derived value too long for $key" }
        require(!hasForbiddenControlChars(text)) { "invalid control characters for $key" }
        return text
    }

    private fun validateDerivedStringSet(key: String, value: Any?): Set<String> {
        val items: List<*> = when (value) {
            is List<*> -> value
            is Set<*> -> value.toList()
            else -> fail("expected list for $key")
        }
        require(items.size <= MAX_DERIVED_SET_ITEMS) { "derived list too large for $key" }
        return items.mapTo(LinkedHashSet()) { item ->
            val text = item as? String ?: fail("expected string item for $key")
            validateString(text)
        }
    }

    private fun hasForbiddenControlChars(value: String): Boolean =
        value.any { ch -> ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t' }

    private fun validateSafeModePackages(raw: List<Any?>): Set<String> {
        require(raw.size <= MAX_SAFE_MODE_PACKAGES) { "too many safe mode packages" }
        val out = LinkedHashSet<String>()
        raw.forEach { item ->
            val text = item as? String ?: fail("invalid safe mode package")
            val trimmed = text.trim()
            require(trimmed.length in 1..255) { "invalid safe mode package" }
            val canonical = if (trimmed == "android") "system" else trimmed
            require(canonical == "system" || isValidPackageName(canonical)) { "invalid safe mode package" }
            out.add(canonical)
        }
        return out
    }

    private fun Map<String, Any?>.stringOr(key: String, default: String): String = when (val value = this[key]) {
        null -> default
        is String -> value
        else -> fail("expected string for app setting $key")
    }

    private fun Map<String, Any?>.integralOr(key: String, default: Long): Long {
        if (!containsKey(key)) return default
        return integralLong(this[key]) ?: fail("expected integer for app setting $key")
    }

    private fun Map<String, Any?>.booleanOr(key: String, default: Boolean): Boolean =
        when (val value = this[key]) {
            null -> default
            is Boolean -> value
            else -> fail("expected boolean for app setting $key")
        }

    private fun isBoolean(value: Any): Boolean = value is Boolean

    private fun isFloatingPoint(value: Number): Boolean =
        value is Float || value is Double || value is BigDecimal

    private fun integralLong(value: Any?): Long? = when (value) {
        is Boolean -> null
        is Byte -> value.toLong()
        is Short -> value.toLong()
        is Int -> value.toLong()
        is Long -> value
        is BigInteger -> runCatching { value.longValueExact() }.getOrNull()
        is BigDecimal -> runCatching { value.longValueExact() }.getOrNull()
        else -> null
    }

    private fun legacyBottomBarStyle(floating: Boolean, liquid: Boolean): Int =
        if (floating && liquid) 2 else 1

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

    private const val DeviceContextKey = "device_type"
}
