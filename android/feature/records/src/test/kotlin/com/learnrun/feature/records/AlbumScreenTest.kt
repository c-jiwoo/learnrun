package com.learnrun.feature.records

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.album.AlbumScreen
import com.learnrun.feature.records.album.AlbumSelection
import com.learnrun.feature.records.album.AlbumState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AlbumScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `sixteen grid positions month and page controls retain distinct empty and loading states`() {
        val month = YearMonth.of(2026, 10)
        val cell = AlbumDayCell(month, 1, month.atDay(7), listOf(RecordsScenarios.OWNER), AlbumCardKind.NONE, false)
        var state by mutableStateOf(AlbumState(AlbumSelection(month, 1), AlbumPage(month, 1, listOf(cell), 17, 2)))
        var requestedMonth = 0L
        var requestedPage = 0
        var selected: AlbumDayCell? = null
        compose.setContent { LearnRunTheme { AlbumScreen(state, {}, { requestedMonth = it }, { requestedPage = it }, { selected = it }) } }
        (0..15).forEach { compose.onAllNodesWithTag("album_slot_$it").assertCountEquals(1) }
        compose.onNodeWithTag("album_day_2026-10-07").performClick()
        assertEquals(cell, selected)
        compose.onNodeWithText("이전 페이지").performScrollTo().performClick()
        assertEquals(-1, requestedPage)
        compose.onNodeWithContentDescription("다음 달").performClick()
        assertEquals(1L, requestedMonth)
        compose.runOnIdle { state = AlbumState(AlbumSelection(month.plusMonths(1))) }
        compose.onNodeWithText("앨범을 불러오고 있어요").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(album = AlbumPage(month.plusMonths(1), 0, emptyList(), 0, 0)) }
        compose.onNodeWithText("이번 달에는 달린 기록이 없어요").assertIsDisplayed()
    }
}
