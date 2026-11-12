package com.learnrun.feature.records.distance

import com.learnrun.feature.records.distance.scene.DistanceSceneLayout
import com.learnrun.feature.records.distance.scene.GoalKind
import com.learnrun.feature.records.distance.scene.SlotState
import com.learnrun.feature.records.distance.scene.kmLabelText
import com.learnrun.feature.records.distance.scene.totalKmText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

// T253: 누적 거리 장면 배치. 값은 시안(distance-strip2)의 계산과 같아야 한다.
class DistanceSceneLayoutTest {
    private val layout = DistanceSceneLayout()

    @Test
    fun `slots keep prototype order and extra gaps`() {
        assertEquals(18, layout.slots.size)
        assertEquals("EIFFEL_TOWER", layout.slots.first().key)
        assertEquals("MOON", layout.slots.last().key)
        val xs = layout.slots.map { it.x }
        val expected =
            "190 372 554 736 914 1092 1256 1404 1552 1700 1848 1996 2160 2324 2488 2652 2816 2980"
                .split(
                    " ",
                ).map { it.toFloat() }
        assertEquals(expected, xs)
        assertEquals(3170f, layout.width)
    }

    @Test
    fun `islands widen for wide icons and ground ends after the last island`() {
        val islands = layout.islands
        assertEquals(5, islands.size)
        assertEquals(22f, islands[0].xL)
        assertEquals(616f, islands[0].xR)
        assertEquals(676f, islands[1].xL)
        assertEquals(1154f, islands[1].xR)
        assertEquals(1196f, islands[2].xL)
        assertEquals(1596f, islands[2].xR)
        assertEquals(2086f, islands[4].xL)
        assertEquals(2532f, islands[4].xR)
        assertEquals(listOf(162f, 154f, 168f, 158f, 166f), islands.map { it.yF })
        assertEquals(2552f, layout.groundEnd)
        assertEquals(29.2f, layout.pathStartX, 0.001f)
    }

    @Test
    fun `marker x and meters at x are inverse`() {
        assertEquals(layout.pathStartX, layout.markerX(0.0))
        assertEquals(190f, layout.markerX(330.0), 0.001f)
        assertEquals(802.2455f, layout.markerX(37_420.0), 0.01f)
        assertEquals(2980f, layout.markerX(400_000_000.0))
        listOf(100.0, 37_420.0, 812_000.0, 9_800_000.0, 38_000_000.0, 192_200_000.0).forEach { meters ->
            val back = layout.metersAtX(layout.markerX(meters))
            assertTrue(abs(back - meters) / meters < 1e-4, "$meters -> $back")
        }
        assertEquals(0.0, layout.metersAtX(0f))
    }

    @Test
    fun `home key is the last passed target or the first one`() {
        assertEquals("EIFFEL_TOWER", layout.homeKey(0.0))
        assertEquals("EIFFEL_TOWER", layout.homeKey(200.0))
        assertEquals("MARIANA_TRENCH", layout.homeKey(37_420.0))
        assertEquals("MOON", layout.homeKey(400_000_000.0))
        assertEquals("PANAMA_CANAL", layout.slots[layout.nextSlotIndex(37_420.0)].key)
        assertEquals(-1, layout.nextSlotIndex(400_000_000.0))
    }

    @Test
    fun `slot states split done next later`() {
        assertEquals(SlotState.DONE, layout.slotState(3, 37_420.0))
        assertEquals(SlotState.NEXT, layout.slotState(4, 37_420.0))
        assertEquals(SlotState.LATER, layout.slotState(5, 37_420.0))
        assertEquals(SlotState.DONE, layout.slotState(17, 400_000_000.0))
    }

    @Test
    fun `next goal shows distance left and segment progress`() {
        val goal = layout.goal(37_420.0)!!
        assertEquals(GoalKind.NEXT, goal.kind)
        assertEquals("44.6", goal.km)
        assertEquals((37_420.0 - 10_994.0) / (82_000.0 - 10_994.0), goal.progress.toDouble(), 1e-4)
        assertEquals("0.33", layout.goal(0.0)!!.km)
        assertEquals("988", layout.goal(812_000.0)!!.km)
        assertEquals("1,128", layout.goal(2_812_000.0)!!.km)
        assertNull(layout.goal(400_000_000.0))
    }

    @Test
    fun `focused goal says left or over`() {
        val ahead = layout.focusGoal("JEJU_OLLE", 37_420.0)
        assertEquals(GoalKind.LEFT, ahead.kind)
        assertEquals("400", ahead.km)
        assertEquals((37_420.0 / 437_000.0), ahead.progress.toDouble(), 1e-4)
        val passed = layout.focusGoal("EVEREST", 37_420.0)
        assertEquals(GoalKind.OVER, passed.kind)
        assertEquals("28.6", passed.km)
        assertEquals(1f, passed.progress)
        assertEquals("4.78", layout.focusGoal("EVEREST", 4_070.0).km)
    }

    @Test
    fun `tapping at home cycles nearby and fully visible targets`() {
        val center = layout.markerX(37_420.0)
        assertEquals(listOf("MARIANA_TRENCH", "PANAMA_CANAL"), layout.visibleKeys(37_420.0, center, 322f))
        assertEquals(listOf("EVEREST", "MARIANA_TRENCH", "PANAMA_CANAL"), layout.visibleKeys(37_420.0, center, 600f))
        val keys = layout.visibleKeys(37_420.0, center, 322f)
        assertEquals("PANAMA_CANAL", layout.nextInCycle(keys, "MARIANA_TRENCH"))
        assertEquals("MARIANA_TRENCH", layout.nextInCycle(keys, "PANAMA_CANAL"))
        assertEquals("MARIANA_TRENCH", layout.nextInCycle(keys, "MOON"))
    }

    @Test
    fun `newly passed targets between last shown and now`() {
        assertEquals(listOf("PANAMA_CANAL"), layout.newlyPassed(37_420.0, 84_000.0))
        assertEquals(listOf("EVEREST", "MARIANA_TRENCH"), layout.newlyPassed(8_200.0, 12_000.0))
        assertEquals(emptyList<String>(), layout.newlyPassed(84_000.0, 84_000.0))
        // 짧은 달리기도 최소 110 뒤에서 달려온다.
        assertEquals(layout.markerX(84_000.0) - 110f, layout.runStartX(83_000.0, 84_000.0), 0.001f)
        assertEquals(layout.pathStartX, layout.runStartX(0.0, 400.0))
    }

    @Test
    fun `flight path leaves the ground without a jump`() {
        val end = layout.groundEnd
        assertEquals(layout.pathY(end), layout.flightY(end))
        assertEquals(layout.flightY(end), layout.flightY(end + 0.01f), 0.01f)
        assertEquals(layout.flightY(end), layout.trailY(end))
        assertEquals(128f + kotlin.math.sin(200f / 64f) * 5f, layout.flightY(end + 200f), 0.001f)
        assertTrue(layout.isFlying(layout.markerX(38_000_000.0)))
        assertTrue(!layout.isFlying(layout.markerX(9_800_000.0)))
    }

    @Test
    fun `stars are seeded and fill the space below the ground line`() {
        val first = layout.stars
        assertEquals(first, DistanceSceneLayout().stars)
        assertTrue(first.any { it.x > layout.groundEnd && it.y > 130f })
        assertTrue(first.all { it.alpha in 0f..1f })
    }

    @Test
    fun `texts follow ko-KR grouping and label rounding`() {
        assertEquals("192,200.00", totalKmText(192_200_000.0))
        assertEquals("37.42", totalKmText(37_420.0))
        assertEquals("0.33", kmLabelText(330.0))
        assertEquals("8.85", kmLabelText(8_850.0))
        assertEquals("11", kmLabelText(10_994.0))
        assertEquals("165", kmLabelText(164_800.0))
        assertEquals("384,400", kmLabelText(384_400_000.0))
    }
}
