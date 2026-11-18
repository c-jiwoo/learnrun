package com.learnrun.feature.records

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.album.AlbumChrome
import com.learnrun.feature.records.album.AlbumRoute
import com.learnrun.feature.records.album.AlbumViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

// S15P31E104-665: 하루 시트를 앨범 화면 안에 그린다. 뒤로가기·하단 메뉴 숨김·상세 다녀오기·닫는 움직임을 AlbumRoute로 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class AlbumRouteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val month = YearMonth.of(2026, 10)
    private val detail = detailOf(fixture())
    private val cell = AlbumDayCell(month, month.atDay(23), listOf(detail.runId), AlbumCardKind.NONE, false)

    // 2026-10-23은 금요일이다.
    private val title = "10월 23일 금요일"
    private val store = ViewModelStore()
    private val records =
        object : RecordsReadRepository by UiRecordsRepository(detail) {
            override fun observeAlbumMonths(): Flow<List<YearMonth>> = flowOf(listOf(month))

            override fun observeAlbumMonth(month: YearMonth): Flow<AlbumMonth> = flowOf(AlbumMonth(month, listOf(cell)))
        }
    private val model =
        AlbumViewModel(records, NoAlbumCards, RecordsScenarios.clock(), RecordsScenarios.OWNER, month).also { store.put("album", it) }

    @After fun tearDown() {
        store.clear()
    }

    private fun openDay() {
        compose.onNodeWithTag("album_day_${cell.localDate}").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(title).assertExists()
    }

    // 시트 내용이 처음 그려질 때까지 한 프레임씩 넘긴다. 뷰모델 값이 메인 루퍼를 거쳐 오므로 몇 프레임 걸릴 수 있다.
    private fun advanceUntilTitle() {
        repeat(FRAMES_UNTIL_TITLE) {
            if (compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()) return
            compose.mainClock.advanceTimeByFrame()
        }
        compose.onNodeWithText(title).assertExists()
    }

    private fun titleTop(): Float =
        compose
            .onNodeWithText(title)
            .fetchSemanticsNode()
            .boundsInRoot.top

    @Test fun `system back closes only the day sheet and stays on the album`() {
        var leftAlbum = false
        compose.setContent { LearnRunTheme { AlbumRoute(model, onBack = { leftAlbum = true }, onOpenDetail = {}) } }
        openDay()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        compose.onAllNodesWithText(title).assertCountEquals(0)
        compose.onNodeWithTag("album_list").assertExists()
        assertNull(model.day.value.date)
        assertFalse(leftAlbum)
        assertFalse(compose.activity.isFinishing)
    }

    @Test fun `day sheet hides the bottom bar only while it is open`() {
        compose.setContent { LearnRunTheme { AlbumRoute(model, onBack = {}, onOpenDetail = {}) } }
        compose.waitForIdle()
        assertFalse(AlbumChrome.coversBottomBar)

        openDay()
        assertTrue(AlbumChrome.coversBottomBar)

        compose.onNodeWithContentDescription("닫기").performClick()
        compose.waitForIdle()
        assertFalse(AlbumChrome.coversBottomBar)
    }

    // 닫으면 뷰모델은 바로 날짜를 비운다. 내려가는 동안에도 보던 날짜가 남고 "불러오는 중"으로 바뀌지 않는다.
    @Test fun `closing sheet keeps the day content while it slides out`() {
        compose.setContent { LearnRunTheme { AlbumRoute(model, onBack = {}, onOpenDetail = {}) } }
        openDay()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("닫기").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()

        assertNull(model.day.value.date)
        compose.onNodeWithText(title).assertExists()
        compose.onAllNodesWithText("앨범을 불러오고 있어요").assertCountEquals(0)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onAllNodesWithText(title).assertCountEquals(0)
    }

    // 처음 열 때는 아래에서 올라오고, 기록 상세에 다녀와 같은 날짜 시트를 다시 그릴 때는 열린 채로 바로 보인다.
    // 내비게이션처럼 화면을 composition에서 뺐다가 같은 저장 상태로 다시 넣는다.
    @Test fun `day sheet slides up on first open but not when coming back from detail`() {
        var shown by mutableStateOf(true)
        compose.setContent {
            val saved = rememberSaveableStateHolder()
            LearnRunTheme {
                if (shown) saved.SaveableStateProvider("album") { AlbumRoute(model, onBack = {}, onOpenDetail = {}) }
            }
        }
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("album_day_${cell.localDate}").performClick()
        advanceUntilTitle()
        val sliding = titleTop()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val settled = titleTop()
        assertTrue("처음 열 때는 아래에서 올라온다: $sliding > $settled", sliding > settled)

        // 기록 상세로 갔다가 돌아온다.
        shown = false
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        shown = true
        advanceUntilTitle()
        assertEquals(settled, titleTop())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(settled, titleTop())

        // 돌아온 뒤 닫았다가 같은 날짜를 다시 열면 다시 아래에서 올라온다.
        compose.onNodeWithContentDescription("닫기").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("album_day_${cell.localDate}").performClick()
        advanceUntilTitle()
        assertTrue(titleTop() > settled)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(settled, titleTop())
    }

    private companion object {
        const val FRAMES_UNTIL_TITLE = 10
    }
}
