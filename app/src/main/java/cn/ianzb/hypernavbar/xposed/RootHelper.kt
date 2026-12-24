package cn.ianzb.hypernavbar.xposed

import android.util.Log
import cn.ianzb.hypernavbar.prefs.RootProcessResult
import cn.ianzb.hypernavbar.prefs.RootProcessRunner

/**
 * 受控的 root 执行工具。
 *
 * 所有命令必须由 [RootCommandPolicy] 校验并构造；执行带超时与输出上限，
 * 失败时记录原因供界面反馈与日志排查。
 */
object RootHelper {

    private const val TAG = "HyperNavBarRoot"

    internal sealed interface ExecutionResult {
        data class Completed(
            val exitCode: Int,
            val output: String,
            val outputTruncated: Boolean,
        ) : ExecutionResult

        object TimedOut : ExecutionResult

        data class StartFailed(val message: String) : ExecutionResult
    }

    fun isRootAvailable(): Boolean {
        return when (val result = runCommand(RootCommandPolicy.ID_COMMAND, logFailure = false)) {
            is ExecutionResult.Completed -> result.output.contains("uid=0")
            is ExecutionResult.TimedOut -> {
                Log.w(TAG, "root availability check timed out")
                false
            }
            is ExecutionResult.StartFailed -> {
                Log.w(TAG, "root availability check unavailable: ${result.message}")
                false
            }
        }
    }

    internal fun exec(command: String, logFailure: Boolean = true): Boolean {
        val result = runCommand(command, logFailure = logFailure)
        return result is ExecutionResult.Completed && result.exitCode == 0
    }

    internal fun runCommand(
        command: String,
        timeoutMs: Long = RootCommandPolicy.COMMAND_TIMEOUT_MS,
        logFailure: Boolean = true,
    ): ExecutionResult {
        val process = try {
            ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (t: Throwable) {
            if (logFailure) Log.w(TAG, "root command start failed", t)
            return ExecutionResult.StartFailed(t.message ?: t.javaClass.simpleName)
        }
        return try {
            when (val result = RootProcessRunner.run(process, timeoutMs)) {
                is RootProcessResult.TimedOut -> {
                    if (logFailure) Log.w(TAG, "root command timed out after ${timeoutMs}ms")
                    ExecutionResult.TimedOut
                }
                is RootProcessResult.Finished -> {
                    val completed = ExecutionResult.Completed(
                        exitCode = result.exitCode,
                        output = result.output,
                        outputTruncated = result.outputTruncated,
                    )
                    if (logFailure && result.exitCode != 0) {
                        Log.w(
                            TAG,
                            "root command failed exit=${result.exitCode} " +
                                "truncated=${result.outputTruncated} output=${result.output.take(200)}",
                        )
                    }
                    completed
                }
            }
        } catch (t: Throwable) {
            if (logFailure) Log.w(TAG, "root command execution failed", t)
            ExecutionResult.StartFailed(t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * 删除指定应用包名下的 DexKit 缓存目录。
     *
     * 包名与目录名严格校验后再构造命令；框架别名（`system` / `android`）没有应用缓存目录，跳过。
     */
    fun deleteDexKitCache(packages: List<String>, cacheDirName: String): Boolean {
        if (packages.isEmpty()) return false
        val targets = packages
            .map { it.trim() }
            .filterNot { it.isEmpty() || RootCommandPolicy.isFrameworkAlias(it) }
            .distinct()
        if (targets.isEmpty()) {
            Log.w(TAG, "delete DexKit cache skipped: no application package targets")
            return false
        }
        val command = RootCommandPolicy.deleteDexKitCacheCommand(targets, cacheDirName)
        if (command == null) {
            Log.w(TAG, "delete DexKit cache rejected invalid input")
            return false
        }
        return exec(command)
    }
}
