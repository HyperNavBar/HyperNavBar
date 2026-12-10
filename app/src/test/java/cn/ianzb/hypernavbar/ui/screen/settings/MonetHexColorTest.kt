package cn.ianzb.hypernavbar.ui.screen.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MonetHexColorTest {
    @Test
    fun parsesRgbAsOpaqueArgb() {
        assertEquals(0xFF3482FF.toInt(), parseMonetHexColor(" #3482ff "))
        assertEquals(0xFF000000.toInt(), parseMonetHexColor("000000"))
    }

    @Test
    fun rejectsIncompleteAndUnsupportedFormats() {
        listOf("", "#ABC", "#803482FF", "+3482F", "#34ZZFF").forEach {
            assertNull(parseMonetHexColor(it))
        }
    }
}
