package cn.ianzb.hypernavbar.ui.component.pref

import org.junit.Assert.*
import org.junit.Test

class AppPickerTest {
    @Test fun multiPreservesUnknownAndOrder() {
        val request = AppPickerRequest()
        val selected = request.normalize(listOf("gone", "one", "one"))
        assertEquals(listOf("gone", "one", "two"), request.toggle(selected, "two"))
        assertEquals(listOf("gone"), request.toggle(selected, "one"))
    }

    @Test fun singleReplacesSelection() {
        val request = AppPickerRequest(multiple = false)
        assertEquals(listOf("a"), request.normalize(listOf("a", "b")))
        assertEquals(listOf("b"), request.toggle(listOf("a"), "b"))
    }

    @Test fun disabledAndExcludedStayOut() {
        val request = AppPickerRequest(disabled = setOf("old"), excluded = setOf("core"))
        assertEquals(listOf("new"), request.normalize(listOf("old", "new", "core")))
        assertTrue(request.toggle(emptyList(), "old").isEmpty())
        assertTrue(request.toggle(emptyList(), "core").isEmpty())
    }

    @Test fun qualifiedNamesAreOptional() {
        val strict = AppPickerRequest(requireQualifiedName = true)
        assertNull(strict.invalidPackage(listOf("com.example.app_2")))
        assertEquals("bad", strict.invalidPackage(listOf("com.example", "bad")))
        assertNull(AppPickerRequest().invalidPackage(listOf("android")))
    }

    @Test fun searchByNameOrPackage() {
        assertTrue(matchesApp("小米天气", "com.example.weather", "天气"))
        assertTrue(matchesApp("小米天气", "com.example.weather", " EXAMPLE "))
        assertFalse(matchesApp("地图", "com.maps", "天气"))
    }
}
