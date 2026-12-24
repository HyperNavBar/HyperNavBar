package cn.ianzb.hypernavbar.xposed

/**
 * Root 命令的纯 Kotlin 输入校验与命令构造策略。
 *
 * 所有参数在进入 shell 前都按白名单格式校验并单引号转义，非法输入直接拒绝，不拼接原始文本。
 */
object RootCommandPolicy {

    const val COMMAND_TIMEOUT_MS = 10_000L
    const val MAX_OUTPUT_CHARS = 64 * 1024
    const val MAX_PACKAGES = 256
    const val MAX_CACHE_DIR_LENGTH = 64

    const val ID_COMMAND = "id"
    const val REBOOT_COMMAND = "reboot"

    private const val MAX_NAME_LENGTH = 255
    private val PACKAGE_NAME_REGEX =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val PROCESS_NAME_REGEX =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+(:[A-Za-z0-9_.]+)?")
    private val CACHE_DIR_REGEX = Regex("[A-Za-z0-9][A-Za-z0-9_.-]*")

    private val SYSTEM_PACKAGES = setOf("system", "android", "system_server")

    fun isFrameworkAlias(value: String): Boolean = value in SYSTEM_PACKAGES

    fun isValidPackageName(value: String): Boolean =
        value.length <= MAX_NAME_LENGTH && PACKAGE_NAME_REGEX.matches(value)

    fun isValidProcessName(value: String): Boolean =
        value.length <= MAX_NAME_LENGTH && PROCESS_NAME_REGEX.matches(value)

    fun isValidCacheDirName(value: String): Boolean =
        value.isNotEmpty() &&
            value.length <= MAX_CACHE_DIR_LENGTH &&
            CACHE_DIR_REGEX.matches(value) &&
            !value.contains("..")

    fun isValidRestartTarget(value: String): Boolean =
        isFrameworkAlias(value) || isValidPackageName(value)

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun forceStopCommand(packageName: String): String? {
        if (!isValidPackageName(packageName)) return null
        return "am force-stop ${shellQuote(packageName)}"
    }

    fun killAllCommand(processName: String): String? {
        if (!isValidProcessName(processName)) return null
        return "killall ${shellQuote(processName)}"
    }

    fun pkillFullCommand(processName: String): String? {
        if (!isValidProcessName(processName)) return null
        return "pkill -f ${shellQuote(processName)}"
    }

    fun pidOfCommand(processNames: List<String>): String? {
        if (processNames.isEmpty() || processNames.size > 16) return null
        if (processNames.any { !isValidProcessName(it) }) return null
        return "pidof " + processNames.joinToString(" ") { shellQuote(it) }
    }

    fun deleteDexKitCacheCommand(packages: List<String>, cacheDirName: String): String? {
        if (packages.isEmpty() || packages.size > MAX_PACKAGES) return null
        if (!isValidCacheDirName(cacheDirName)) return null
        val unique = packages.distinct()
        if (unique.any { !isValidPackageName(it) }) return null
        val dirs = unique.flatMap { pkg ->
            listOf(
                "/data/user/0/$pkg/cache/$cacheDirName",
                "/data/data/$pkg/cache/$cacheDirName",
            )
        }.joinToString(" ") { shellQuote(it) }
        return "rm -rf -- $dirs"
    }
}
