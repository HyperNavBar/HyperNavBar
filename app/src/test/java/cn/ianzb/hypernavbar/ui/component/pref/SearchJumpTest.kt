package cn.ianzb.hypernavbar.ui.component.pref

import cn.ianzb.hypernavbar.prefs.OptionSpec
import cn.ianzb.hypernavbar.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SearchJumpTest {

    private fun spec(
        key: String,
        masterKey: String? = null,
    ) = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = 0,
        masterKey = masterKey,
    )

    @Test
    fun targetsTheMatchedCardInsideMultiCardSection() {
        val first = spec("first")
        val second = spec("second")
        val section = HookSection(titleRes = 1, specs = listOf(first, second))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "first"), targets["first"])
        assertEquals(SearchTarget.Section(section, "second"), targets["second"])
    }

    @Test
    fun mapsDirectKeyAndMasterKeyToOwningCard() {
        val slider = spec("slider", masterKey = "slider_enable")
        val section = HookSection(titleRes = 1, specs = listOf(slider))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "slider"), targets["slider"])
        assertEquals(SearchTarget.Section(section, "slider"), targets["slider_enable"])
    }

    @Test
    fun directKeyWinsOverMasterKeyAlias() {
        val direct = spec("shared")
        val directSection = HookSection(titleRes = 2, specs = listOf(direct))
        val aliasOwner = spec("owner", masterKey = "shared")
        val ownerSection = HookSection(titleRes = 1, specs = listOf(aliasOwner))

        val targets = buildSearchTargets(listOf(directSection, ownerSection), emptyList())

        assertEquals(SearchTarget.Section(directSection, "shared"), targets["shared"])
        assertEquals(SearchTarget.Section(ownerSection, "owner"), targets["owner"])
    }

    @Test
    fun firstMasterKeyAliasWins() {
        val first = spec("first", masterKey = "alias")
        val second = spec("second", masterKey = "alias")
        val section = HookSection(titleRes = 1, specs = listOf(first, second))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "first"), targets["alias"])
    }

    @Test
    fun mapsSubPageSpecsToSubPageTarget() {
        val subPage = HookSubPage(titleRes = 10, specs = listOf(spec("sub_item", masterKey = "sub_master")), onOpen = {})

        val targets = buildSearchTargets(emptyList(), flattenSubPages(listOf(subPage)))

        // 子页面目标同样精确到命中的配置项卡片（别名归到引用它的卡片）。
        assertEquals(SearchTarget.SubPage(subPage, listOf(10), "sub_item"), targets["sub_item"])
        assertEquals(SearchTarget.SubPage(subPage, listOf(10), "sub_item"), targets["sub_master"])
        assertSame(subPage, (targets["sub_item"] as SearchTarget.SubPage).subPage)
    }

    @Test
    fun keepsNestedSubPagePath() {
        val child = HookSubPage(titleRes = 20, specs = listOf(spec("child")), onOpen = {})
        val parent = HookSubPage(
            titleRes = 10,
            specs = listOf(spec("parent")),
            onOpen = {},
            subPages = listOf(child),
        )

        val targets = buildSearchTargets(emptyList(), flattenSubPages(listOf(parent)))

        val target = targets["child"] as SearchTarget.SubPage
        assertEquals(listOf(10, 20), target.path)
        assertEquals("child", target.specKey)
        assertSame(child, target.subPage)
    }

    @Test
    fun visibilityDeltaCoversMainCases() {
        // 已完整可见：不滚动。
        assertEquals(0f, searchJumpVisibilityDelta(cardTop = 100f, cardHeight = 200f, viewportHeight = 1000f))
        // 底边越过可视区底部：向下滚动到卡片底边对齐可视区底部。
        assertEquals(200f, searchJumpVisibilityDelta(cardTop = 900f, cardHeight = 300f, viewportHeight = 1000f))
        // 顶边越过可视区顶部：向上回滚到顶边对齐。
        assertEquals(-120f, searchJumpVisibilityDelta(cardTop = -120f, cardHeight = 200f, viewportHeight = 1000f))
        // 卡片高于可视区：顶边对齐可视区顶部。
        assertEquals(150f, searchJumpVisibilityDelta(cardTop = 150f, cardHeight = 1400f, viewportHeight = 1000f))
    }

    @Test
    fun visibilityDeltaIgnoresDegenerateSizes() {
        assertEquals(0f, searchJumpVisibilityDelta(cardTop = 50f, cardHeight = 200f, viewportHeight = 0f))
        assertEquals(0f, searchJumpVisibilityDelta(cardTop = 50f, cardHeight = 0f, viewportHeight = 1000f))
    }
}
