package com.learnrun.feature.records.distance

import com.learnrun.feature.records.distance.scene.DistanceSceneLayout
import com.learnrun.feature.records.distance.scene.DistanceSceneState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DistanceSceneStateTest {
    @Test
    fun `nearby target stays selected after programmatic scroll settles`() =
        runTest {
            val layout = DistanceSceneLayout()
            val state = DistanceSceneState(layout, 12_000.0, null, true, backgroundScope, 1f, { _, key -> key })
            state.attachViewport(390)
            state.enter()
            state.focusTarget("MARIANA_TRENCH")
            runCurrent()
            assertTrue(state.atHome())
            state.onScrollSettled()
            assertEquals("MARIANA_TRENCH", state.focusKey)
            assertEquals(listOf("MARIANA_TRENCH"), state.reelLines)

            state.onUserScrollStarted()
            state.scroll.scrollTo(layout.homeScroll(12_000.0, 390f).toInt())
            state.onScrollSettled()
            assertNull(state.focusKey)
        }
}
