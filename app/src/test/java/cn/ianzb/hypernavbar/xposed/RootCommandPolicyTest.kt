package cn.ianzb.hypernavbar.xposed

import cn.ianzb.hypernavbar.prefs.RootProcessResult
import cn.ianzb.hypernavbar.prefs.RootProcessRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

class RootCommandPolicyTest {

    @Test
    fun validCommandsAreQuotedAndStrictlyValidated() {
        assertEquals("'com.example.app'", RootCommandPolicy.shellQuote("com.example.app"))
        assertEquals("'a'\\''b'", RootCommandPolicy.shellQuote("a'b"))
        assertEquals(
            "am force-stop 'com.example.app'",
            RootCommandPolicy.forceStopCommand("com.example.app"),
        )
        assertEquals(
            "killall 'com.android.bluetooth'",
            RootCommandPolicy.killAllCommand("com.android.bluetooth"),
        )
        assertEquals(
            "pkill -f 'com.android.systemui'",
            RootCommandPolicy.pkillFullCommand("com.android.systemui"),
        )
        assertEquals(
            "pidof 'com.miui.securitycenter' 'com.miui.securitycenter:ui' " +
                "'com.miui.securitycenter.remote' 'com.miui.securitycenter:cache'",
            RootCommandPolicy.pidOfCommand(
                listOf(
                    "com.miui.securitycenter",
                    "com.miui.securitycenter:ui",
                    "com.miui.securitycenter.remote",
                    "com.miui.securitycenter:cache",
                ),
            ),
        )
    }

    @Test
    fun invalidInputsAreRejected() {
        val badPackages = listOf(
            "",
            "system",
            "android",
            "com.example.app;rm -rf /",
            "com.example.app && reboot",
            "com.example.app'",
            "com.example.app\nreboot",
            "1com.example.app",
            "com..example",
            "a.b".repeat(200),
        )
        badPackages.forEach { pkg ->
            assertFalse("expected package rejection: $pkg", RootCommandPolicy.isValidPackageName(pkg))
            assertNull(RootCommandPolicy.forceStopCommand(pkg))
        }
        assertTrue(RootCommandPolicy.isValidRestartTarget("system"))
        assertTrue(RootCommandPolicy.isValidRestartTarget("android"))
        assertFalse(RootCommandPolicy.isValidRestartTarget("system;reboot"))

        val badProcesses = listOf(
            "",
            "com.example.app;killall -9",
            "com.example.app|other",
            "com.example.app:",
            "com.example.app:../x",
            "com.android.systemui --signal",
            "android",
        )
        badProcesses.forEach { name ->
            assertFalse("expected process rejection: $name", RootCommandPolicy.isValidProcessName(name))
            assertNull(RootCommandPolicy.killAllCommand(name))
            assertNull(RootCommandPolicy.pkillFullCommand(name))
        }
        assertTrue(RootCommandPolicy.isValidProcessName("com.miui.securitycenter:ui"))
        assertNull(RootCommandPolicy.pidOfCommand(emptyList()))
        assertNull(RootCommandPolicy.pidOfCommand(List(17) { "com.example.app" }))
    }

    @Test
    fun cacheDeletionCommandQuotesEveryValidatedPath() {
        val command = RootCommandPolicy.deleteDexKitCacheCommand(
            listOf("com.example.one", "com.example.one", "com.example.two"),
            "hypernavbar",
        )
        assertEquals(
            "rm -rf -- " +
                "'/data/user/0/com.example.one/cache/hypernavbar' " +
                "'/data/data/com.example.one/cache/hypernavbar' " +
                "'/data/user/0/com.example.two/cache/hypernavbar' " +
                "'/data/data/com.example.two/cache/hypernavbar'",
            command,
        )
        assertNull(RootCommandPolicy.deleteDexKitCacheCommand(emptyList(), "hypernavbar"))
        assertNull(RootCommandPolicy.deleteDexKitCacheCommand(listOf("com.example.app"), ""))
        assertNull(RootCommandPolicy.deleteDexKitCacheCommand(listOf("com.example.app"), "../x"))
        assertNull(RootCommandPolicy.deleteDexKitCacheCommand(listOf("com.example.app"), "cache;id"))
        assertNull(RootCommandPolicy.deleteDexKitCacheCommand(listOf("com.example.app;id"), "hypernavbar"))
        assertNull(
            RootCommandPolicy.deleteDexKitCacheCommand(
                List(RootCommandPolicy.MAX_PACKAGES + 1) { "com.example.app$it" },
                "hypernavbar",
            ),
        )
    }

    @Test
    fun rootProcessOutputIsBounded() {
        val output = "x".repeat(RootCommandPolicy.MAX_OUTPUT_CHARS + 2048)
        val process = FixedOutputProcess(output, exitCode = 0)
        val result = RootProcessRunner.run(process, timeoutMs = 1_000L)
        val finished = result as RootProcessResult.Finished
        assertEquals(0, finished.exitCode)
        assertEquals(RootCommandPolicy.MAX_OUTPUT_CHARS, finished.output.length)
        assertTrue(finished.outputTruncated)
        assertFalse(process.destroyed)
    }

    @Test
    fun rootProcessShortOutputIsNotTruncated() {
        val process = FixedOutputProcess(" ok \n", exitCode = 3)
        val result = RootProcessRunner.run(process, timeoutMs = 1_000L)
        val finished = result as RootProcessResult.Finished
        assertEquals(3, finished.exitCode)
        assertEquals("ok", finished.output)
        assertFalse(finished.outputTruncated)
    }

    @Test
    fun drainsOutputBeyondLimitBeforeChildCanExit() {
        val child = object : FixedOutputProcess("x".repeat(65536), 0) {
            override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
                val deadline = System.nanoTime() + unit.toNanos(timeout)
                while (inputStream.available() > 0 && System.nanoTime() < deadline) Thread.sleep(1)
                return inputStream.available() == 0
            }
        }
        val result = RootProcessRunner.run(child, 1500, 32)
        assertEquals(RootProcessResult.Finished(0, "x".repeat(32), true), result)
    }

    private open class FixedOutputProcess(
        private val output: String,
        private val exitCode: Int,
    ) : Process() {
        var destroyed = false
            private set
        private val input = ByteArrayInputStream(output.toByteArray(Charsets.UTF_8))

        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()

        override fun getInputStream(): InputStream = input

        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))

        override fun waitFor(): Int = exitCode

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = true

        override fun exitValue(): Int = exitCode

        override fun destroy() {
            destroyed = true
        }

        override fun destroyForcibly(): Process {
            destroyed = true
            return this
        }
    }
}
