package cn.ianzb.hypernavbar.prefs

import java.util.concurrent.TimeUnit
import cn.ianzb.hypernavbar.xposed.RootCommandPolicy

internal sealed class RootProcessResult {
    data class Finished(
        val exitCode: Int,
        val output: String,
        val outputTruncated: Boolean = false,
    ) : RootProcessResult()

    object TimedOut : RootProcessResult()
}

internal object RootProcessRunner {
    fun run(
        process: Process,
        timeoutMs: Long,
        maxOutputChars: Int = RootCommandPolicy.MAX_OUTPUT_CHARS,
    ): RootProcessResult {
        // Drain merged stdout/stderr while the child runs, even after the capture limit.
        val outputTask = java.util.concurrent.FutureTask {
            process.inputStream.bufferedReader().use { readBounded(it, maxOutputChars) }
        }
        val budget = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val start = System.nanoTime()
        try {
            // Give short commands a chance to exit before reading. Never open a timed-out child's pipe.
            val initialWait = minOf(50L, timeoutMs)
            val exited = process.waitFor(initialWait, TimeUnit.MILLISECONDS)
            if (!exited && initialWait == timeoutMs) {
                process.destroyForcibly()
                return RootProcessResult.TimedOut
            }
            Thread(outputTask, "RootOutput").apply { isDaemon = true }.start()
            val left = (budget - (System.nanoTime() - start)).coerceAtLeast(0L)
            if (!exited && !process.waitFor(left, TimeUnit.NANOSECONDS)) {
                process.destroyForcibly()
                return RootProcessResult.TimedOut
            }
            val remaining = (budget - (System.nanoTime() - start)).coerceAtLeast(0L)
            val (output, truncated) = outputTask.get(remaining, TimeUnit.NANOSECONDS)
            return RootProcessResult.Finished(process.exitValue(), output.trim(), truncated)
        } catch (_: java.util.concurrent.TimeoutException) {
            return RootProcessResult.TimedOut
        } catch (t: Throwable) {
            process.destroyForcibly()
            if (t is InterruptedException) Thread.currentThread().interrupt()
            throw t
        } finally {
            outputTask.cancel(true)
            closeStreams(process)
        }
    }

    private fun readBounded(reader: java.io.Reader, maxChars: Int): Pair<String, Boolean> {
        val limit = maxChars.coerceAtLeast(0)
        val out = StringBuilder(minOf(limit, 4096))
        val buffer = CharArray(4096)
        var truncated = false
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (out.length + count > limit) {
                val remaining = (limit - out.length).coerceAtLeast(0)
                if (remaining > 0) out.append(buffer, 0, remaining)
                truncated = true
                continue
            }
            out.append(buffer, 0, count)
        }
        return out.toString() to truncated
    }

    private fun closeStreams(process: Process) {
        try {
            process.outputStream.close()
        } catch (_: Throwable) {
        }
        try {
            process.inputStream.close()
        } catch (_: Throwable) {
        }
        try {
            process.errorStream.close()
        } catch (_: Throwable) {
        }
    }
}
