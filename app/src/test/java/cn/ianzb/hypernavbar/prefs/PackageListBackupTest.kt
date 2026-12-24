package cn.ianzb.hypernavbar.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageListBackupTest {
    private val spec = OptionSpec(key = "apps", titleRes = 0, type = OptionType.PACKAGE_LIST)

    private fun restore(value: Any) = ConfigBackupValidator.validate(
        ConfigBackupValidator.RawBackup(false, null, null, mapOf(spec.key to value), null),
        mapOf(spec.key to spec),
    ).features[spec.key]

    @Test
    fun longPickerListRoundTrips() {
        val apps = List(250) { "com.example.application$it" }
        val saved = apps.joinToString("\n")
        assertTrue(saved.length > ConfigBackupValidator.MAX_STRING_LENGTH)
        assertEquals(saved, restore(saved))
        assertEquals(saved, restore(apps))
    }

    @Test
    fun rejectsBadPackageAndTooManyEntries() {
        assertTrue(runCatching { restore("com.example.app\nbad name") }.isFailure)
        assertTrue(runCatching {
            restore(List(ConfigBackupValidator.MAX_LIST_ITEMS + 1) { "com.example.p$it" })
        }.isFailure)
    }
}
