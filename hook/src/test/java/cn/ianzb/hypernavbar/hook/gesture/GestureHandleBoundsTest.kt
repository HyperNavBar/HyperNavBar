package cn.ianzb.hypernavbar.hook.gesture

import cn.ianzb.hypernavbar.hook.gesture.GestureHandleBounds.Edges
import org.junit.Assert.assertEquals
import org.junit.Test

class GestureHandleBoundsTest {
    private val pill = Edges(4f, 12f, 104f, 16f)
    private val handle = Edges(0f, 0f, 108f, 24f)
    private val upperPanel = Edges(-160f, -64f, 268f, 24f)

    @Test
    fun appearanceKeepsHorizontalCenterAndOffsetsTheBottomEdge() {
        val styled = GestureHandleBounds.resize(pill, 108f, 24f, 0.5f, 2f, 3f)
        assertEquals(Edges(29f, 5f, 79f, 13f), styled)
    }

    @Test
    fun appearanceClampsSizeAndBottomGapToTheHost() {
        val enlarged = GestureHandleBounds.resize(pill, 108f, 24f, 1.5f, 2f, 30f)
        val lowered = GestureHandleBounds.resize(pill, 108f, 24f, 1f, 1f, -30f)
        assertEquals(Edges(0f, 0f, 108f, 8f), enlarged)
        assertEquals(Edges(4f, 20f, 104f, 24f), lowered)
    }

    @Test
    fun zeroHorizontalRangeStillAllowsVerticalMotion() {
        val (local, extended) = GestureHandleBounds.fitUpper(
            pill, handle, upperPanel, cap = 0f, margin = 2f, verticalCap = 16f,
        )
        assertEquals(GestureHandleBounds(0f, 0f, 10f, 6f), local)
        assertEquals(GestureHandleBounds(0f, 0f, 16f, 6f), extended)
    }

    @Test
    fun tallerPanelExtendsOnlyTheUpwardRange() {
        val (local, extended) = GestureHandleBounds.fitUpper(pill, handle, upperPanel, 48f, 2f)
        assertEquals(GestureHandleBounds(2f, 2f, 10f, 6f), local)
        assertEquals(local.copy(up = 48f), extended)
    }

    @Test
    fun clippedPanelFallsBackToTheStockWindow() {
        val (local, extended) = GestureHandleBounds.fitUpper(
            pill, handle, Edges(5f, -64f, 108f, 15f), 48f, 2f
        )
        assertEquals(local, extended)
    }

    @Test
    fun fadeOrReturnFrameUsesNewBoundsIfTheViewportShrinks() {
        val limits = GestureHandleBounds.fitUpper(pill, handle, upperPanel.copy(top = -10f), 48f, 2f).second
        assertEquals(-20f, limits.clampY(-48f), 0f)
        assertEquals(6f, limits.clampY(48f), 0f)
    }

    @Test
    fun noExtraMotionWhenTheStockPillIsAlreadyClipped() {
        assertEquals(
            GestureHandleBounds.NONE,
            GestureHandleBounds.fit(pill, Edges(-12f, 14f, 170f, 18f), 48f, 2f),
        )
    }
}
