package cn.ianzb.hypernavbar.ui.component.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchIndexTest {

    @Test
    fun classifiesSectionAndSubPageTargets() {
        AppSearchIndex.putAll(
            mapOf(
                "section_key" to listOf(1),
                "sub_page_key" to listOf(2),
                "sub_page_master" to listOf(2),
            ),
            setOf("sub_page_key", "sub_page_master"),
        )

        assertEquals(listOf(1), AppSearchIndex.labelFor("section_key"))
        assertFalse(AppSearchIndex.opensSubPage("section_key"))
        assertTrue(AppSearchIndex.opensSubPage("sub_page_key"))
        assertTrue(AppSearchIndex.opensSubPage("sub_page_master"))
        assertFalse(AppSearchIndex.opensSubPage("missing_key"))
    }

    @Test
    fun updatesTargetKindWhenSpecMovesToSection() {
        AppSearchIndex.putAll(mapOf("moving_key" to listOf(3)), setOf("moving_key"))
        assertTrue(AppSearchIndex.opensSubPage("moving_key"))

        AppSearchIndex.putAll(mapOf("moving_key" to listOf(4)), emptySet())
        assertFalse(AppSearchIndex.opensSubPage("moving_key"))
        assertEquals(listOf(4), AppSearchIndex.labelFor("moving_key"))
    }
}
