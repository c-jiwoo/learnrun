package com.learnrun.feature.records

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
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

// T259 (DEC-011-16): 4열 세로 스크롤, 달 카드 통계, 칸에는 그림과 날짜만, 빈 칸·페이지 이동 없음.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AlbumScreenTest {
    @get:Rule val compose = createComposeRule()

    private val month = YearMonth.of(2026, 10)

    private fun cell(
        day: Int,
        kind: AlbumCardKind = AlbumCardKind.AUTO,
        runs: Int = 1,
        today: Boolean = false,
    ) = AlbumDayCell(
        month = month,
        localDate = month.atDay(day),
        runIds = List(runs) { RecordsScenarios.OWNER },
        cardKind = kind,
        isToday = today,
        // 사진 파일이 없는 사진 카드도 섬을 그린다.
        photoPath = if (kind == AlbumCardKind.PHOTO) "cards/missing-photo.webp" else null,
        stageNumber = 3,
        distanceMeters = 2_000.0,
    )

    @Test fun `ALBUM_17 shows every day in one scroll with month stats and no page controls`() {
        val cells = (31 downTo 15).map { cell(it, runs = if (it == 21) 2 else 1, today = it == 31) }
        var state by mutableStateOf(AlbumState(AlbumSelection(month), AlbumMonth(month, cells, photoCards = 2)))
        var requestedMonth = 0L
        var selected: AlbumDayCell? = null
        compose.setContent { LearnRunTheme { AlbumScreen(state, {}, { requestedMonth = it }, { selected = it }, {}) } }

        compose.onNodeWithText("17일").assertIsDisplayed()
        compose.onNodeWithText("34.0km").assertIsDisplayed()
        compose.onNodeWithText("2장").assertIsDisplayed()
        compose.onAllNodesWithText("이전 페이지").assertCountEquals(0)
        compose.onAllNodesWithText("다음 페이지").assertCountEquals(0)

        // 마지막 날까지 스크롤로 연다(SC-009).
        compose.onNodeWithTag("album_list").performScrollToNode(hasTestTag("album_day_2026-10-15"))
        compose.onNodeWithTag("album_day_2026-10-15").performClick()
        assertEquals(month.atDay(15), selected?.localDate)

        compose.onNodeWithContentDescription("다음 달").performClick()
        assertEquals(1L, requestedMonth)
        compose.runOnIdle { state = AlbumState(AlbumSelection(month.plusMonths(1))) }
        compose.onNodeWithText("앨범을 불러오고 있어요").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(album = AlbumMonth(month.plusMonths(1), emptyList())) }
        compose.onNodeWithText("달린 기록이 없어요").assertIsDisplayed()
    }

    @Test fun `달 카드 통계 세 칸은 같은 폭이고 숫자와 설명이 칸 가운데에 있다`() {
        val cells = (31 downTo 15).map { cell(it) }
        val state = AlbumState(AlbumSelection(month), AlbumMonth(month, cells, photoCards = 2))
        compose.setContent { LearnRunTheme { AlbumScreen(state, {}, {}, {}, {}) } }

        val tiles = compose.onAllNodesWithTag("album_stat").fetchSemanticsNodes()
        assertEquals(3, tiles.size)
        val widths = tiles.map { it.boundsInRoot.width }
        widths.forEach { assertEquals(widths.first(), it, 1f) }
        listOf("17일" to "달린 날", "34.0km" to "총 거리", "2장" to "사진 카드").forEachIndexed { index, (value, label) ->
            val tileCenter = tiles[index].boundsInRoot.center.x
            listOf(value, label).forEach { text ->
                val bounds =
                    compose
                        .onNode(hasText(text) and hasAnyAncestor(hasTestTag("album_month")), useUnmergedTree = true)
                        .fetchSemanticsNode()
                        .boundsInRoot
                assertEquals(text, tileCenter, bounds.center.x, 1f)
            }
        }
    }

    @Test fun `뒤로 키는 공용 위 막대 키이고 달 이동 키는 달 이름 옆에 따로 있으며 끝 달에서 막힌다`() {
        var backs = 0
        val moves = mutableListOf<Long>()
        compose.setContent {
            LearnRunTheme {
                AlbumScreen(
                    AlbumState(AlbumSelection(month), AlbumMonth(month, listOf(cell(23))), canGoNext = false),
                    { backs++ },
                    { moves += it },
                    {},
                    {},
                )
            }
        }

        // 뒤로 키는 다른 하위 화면과 같은 설명("뒤로")이고 달 카드 밖(위 막대)에 있다.
        compose.onNodeWithTag("album_back").assertContentDescriptionEquals("뒤로").performClick()
        assertEquals(1, backs)
        compose.onNode(hasTestTag("album_back") and hasAnyAncestor(hasTestTag("album_month"))).assertDoesNotExist()
        // 달 이동 키는 달 카드 안 달 이름 양옆에 있고 설명이 따로 있다.
        compose
            .onNode(hasTestTag("album_previous_month") and hasAnyAncestor(hasTestTag("album_month")))
            .assertContentDescriptionEquals("이전 달")
            .assertIsEnabled()
            .performClick()
        compose
            .onNode(hasTestTag("album_next_month") and hasAnyAncestor(hasTestTag("album_month")))
            .assertContentDescriptionEquals("다음 달")
            .assertIsNotEnabled()
            .performClick()
        assertEquals(listOf(-1L), moves)
        compose.onNodeWithTag("album_month_title").assertTextEquals("2026년 10월")
    }

    @Test fun `ALBUM_KIND cell shows only the picture and date chip, today and two runs`() {
        val cells =
            listOf(cell(23, AlbumCardKind.PHOTO, today = true), cell(22, AlbumCardKind.AUTO, runs = 2), cell(21, AlbumCardKind.NONE))
        compose.setContent { LearnRunTheme { AlbumScreen(AlbumState(AlbumSelection(month), AlbumMonth(month, cells)), {}, {}, {}, {}) } }

        // 사진 파일이 없으면 섬, 자동·카드 없음도 섬. 칸에 기록 글자(거리·카드 종류)는 없다.
        listOf(23, 22, 21).forEach { compose.onNodeWithTag("album_island_2026-10-$it", useUnmergedTree = true).assertIsDisplayed() }
        compose.onAllNodesWithText("자동 카드").assertCountEquals(0)
        compose.onAllNodesWithText("카드 없음").assertCountEquals(0)
        compose.onAllNodesWithText("2회").assertCountEquals(0)
        compose.onNodeWithContentDescription("10월 23일 금요일, 사진 카드, 오늘").assertIsDisplayed()
        compose.onNodeWithContentDescription("10월 22일 목요일, 2회").assertIsDisplayed()
        compose.onAllNodesWithTag("album_stack_2026-10-22", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("album_stack_2026-10-23", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun `칸 사진은 photoPath가 바뀌거나 사라지면 이전 사진을 남기지 않는다`() {
        val context =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>()
        val path = "cards/${java.util.UUID.randomUUID()}-photo.webp"
        java.io.File(context.filesDir, path).apply {
            parentFile!!.mkdirs()
            val bitmap = android.graphics.Bitmap.createBitmap(8, 10, android.graphics.Bitmap.Config.ARGB_8888)
            outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        var current by mutableStateOf(cell(23, AlbumCardKind.PHOTO).copy(photoPath = path))
        compose.setContent {
            LearnRunTheme {
                AlbumScreen(
                    AlbumState(AlbumSelection(month), AlbumMonth(month, listOf(current))),
                    {},
                    {},
                    {},
                    {},
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("album_photo_2026-10-23", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        // 사진 카드가 다른 카드로 바뀌었는데 새 파일이 없으면 이전 사진 대신 섬을 그린다.
        compose.runOnIdle { current = current.copy(photoPath = "cards/${java.util.UUID.randomUUID()}-photo.webp") }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("album_island_2026-10-23", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithTag("album_photo_2026-10-23", useUnmergedTree = true).assertCountEquals(0)

        // 다시 원래 사진으로 돌아오면 캐시에서 바로 그리고, 사진 카드가 지워지면(null) 섬으로 돌아간다.
        compose.runOnIdle { current = current.copy(photoPath = path) }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("album_photo_2026-10-23", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { current = current.copy(photoPath = null, cardKind = AlbumCardKind.AUTO) }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("album_island_2026-10-23", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithTag("album_photo_2026-10-23", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun `T263 tapping the month title opens a month wheel dialog limited to 2026-01 through this month`() {
        var picked: YearMonth? = null
        val state =
            AlbumState(
                AlbumSelection(month),
                AlbumMonth(month, listOf(cell(23))),
                canGoNext = false,
                minMonth = YearMonth.of(2026, 1),
                maxMonth = month,
            )
        compose.setContent { LearnRunTheme { AlbumScreen(state, {}, {}, {}, {}, onSelectMonth = { picked = it }) } }
        compose.onNodeWithTag("album_month_title").performClick()
        compose.waitForIdle()
        // 이번 달(10월) 뒤 달은 띠에 없다. 앞의 달은 띠를 넘겨 고른다.
        compose.onNodeWithTag("album_pick_2026-11", useUnmergedTree = true).assertDoesNotExist()
        // 월 휠을 굴려 3월을 가운데로 가져온 뒤 "확인"으로 고른다.
        compose.onNodeWithTag("album_month_wheel").performScrollToNode(hasTestTag("album_pick_2026-03"))
        compose.onNodeWithTag("album_pick_2026-03", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("album_pick_confirm").performClick()
        compose.runOnIdle { assertEquals(YearMonth.of(2026, 3), picked) }
    }

    @Test fun `T263 changing the year rebuilds the month wheel and snaps the month into that year's range`() {
        var picked: YearMonth? = null
        val viewing = YearMonth.of(2027, 2)
        val state =
            AlbumState(
                AlbumSelection(viewing),
                AlbumMonth(viewing, listOf(cell(23))),
                canGoNext = false,
                minMonth = YearMonth.of(2026, 11),
                maxMonth = viewing,
            )
        compose.setContent { LearnRunTheme { AlbumScreen(state, {}, {}, {}, {}, onSelectMonth = { picked = it }) } }
        compose.onNodeWithTag("album_month_title").performClick()
        compose.waitForIdle()
        // 2027년 휠: 1~2월만 있고, 보고 있는 2월에 보라 점이 붙는다.
        compose.onNodeWithTag("album_pick_2027-03", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithTag("album_pick_mark", useUnmergedTree = true).assertCountEquals(1)

        // 연도를 2026년으로 바꾸면 월 휠이 11~12월로 다시 만들어지고, 2월은 그 해 범위 끝(11월)으로 붙는다.
        compose.onNodeWithTag("album_pick_year_2026", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("album_pick_2026-10", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("album_pick_2026-12", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithTag("album_pick_mark", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("album_pick_confirm").performClick()
        compose.runOnIdle { assertEquals(YearMonth.of(2026, 11), picked) }
    }
}
