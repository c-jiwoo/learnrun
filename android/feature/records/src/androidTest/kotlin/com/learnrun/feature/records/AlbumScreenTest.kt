package com.learnrun.feature.records

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.feature.records.album.AlbumDaySheet
import com.learnrun.feature.records.album.AlbumDayState
import com.learnrun.feature.records.album.AlbumRun
import com.learnrun.feature.records.album.AlbumScreen
import com.learnrun.feature.records.album.AlbumSelection
import com.learnrun.feature.records.album.AlbumState
import com.learnrun.feature.records.album.OriginalCardViewer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AlbumScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dayTapShowsBothRunsOriginalSavedPngAndDetailActions() {
        val owner = Id(UUID.randomUUID())
        val first = Id(UUID.randomUUID())
        val second = Id(UUID.randomUUID())
        val month = YearMonth.of(2026, 10)
        val cards =
            listOf(first to CardKind.PHOTO, second to CardKind.AUTO).map { (runId, kind) ->
                val id = Id(UUID.randomUUID())
                RecordCard(
                    id,
                    runId,
                    owner,
                    kind,
                    CardContent(null, 600_000, null, null),
                    "cards/$id.png",
                    Instant.parse("2026-10-23T12:00:00Z"),
                    null,
                )
            }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val files = cards.map { File(context.filesDir, it.imagePath) }
        try {
            files.forEach { file ->
                file.parentFile!!.mkdirs()
                val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
            val selected = mutableListOf<Id>()
            val cell = AlbumDayCell(month, 0, month.atDay(23), listOf(first, second), AlbumCardKind.PHOTO, true)
            compose.setContent {
                var open by remember { mutableStateOf(false) }
                var original by remember { mutableStateOf<RecordCard?>(null) }
                var displayedMonth by remember { mutableStateOf(month) }
                var page by remember { mutableStateOf(0) }
                LearnRunTheme {
                    val cells =
                        if (displayedMonth !=
                            month
                        ) {
                            emptyList()
                        } else if (page ==
                            0
                        ) {
                            listOf(cell)
                        } else {
                            listOf(cell.copy(localDate = month.atDay(7), page = 1, isToday = false))
                        }
                    AlbumScreen(
                        AlbumState(
                            AlbumSelection(displayedMonth, page),
                            AlbumPage(
                                displayedMonth,
                                page,
                                cells,
                                if (displayedMonth ==
                                    month
                                ) {
                                    17
                                } else {
                                    0
                                },
                                2,
                            ),
                        ),
                        {},
                        {
                            displayedMonth = displayedMonth.plusMonths(it)
                            page = 0
                        },
                        { page += it },
                        { open = true },
                    )
                    if (open && original == null) {
                        AlbumDaySheet(
                            AlbumDayState(
                                cell.localDate,
                                listOf(AlbumRun(first, null, listOf(cards[0])), AlbumRun(second, null, listOf(cards[1]))),
                            ),
                            { open = false },
                            { selected += it },
                            { original = it },
                        )
                    }
                    original?.let { OriginalCardViewer(it) { original = null } }
                }
            }
            compose
                .onNodeWithTag("album_day_2026-10-23")
                .performScrollTo()
                .assertIsDisplayed()
                .assert(hasText("사진 카드"))
                .assert(hasText("오늘"))
                .assert(hasText("2회"))
            compose.onNodeWithTag("album_day_2026-10-23").performClick()
            compose.onNodeWithText("러닝 1").assertIsDisplayed()
            compose.onAllNodesWithText("기록 상세")[0].performClick()
            compose.onAllNodesWithText("기록 상세")[1].performScrollTo().performClick()
            assertEquals(listOf(first, second), selected)
            compose.onNodeWithText("자동 카드 원본 보기").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("저장된 카드 원본").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("저장된 카드 원본").assertIsDisplayed()
            compose.onNodeWithText("닫기").performClick()
            compose.onNodeWithText("사진 카드 원본 보기").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("저장된 카드 원본").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("닫기").performClick()
            compose.onNodeWithText("닫기").performScrollTo().performClick()
            compose.onNodeWithText("다음 페이지").performScrollTo().performClick()
            compose.onNodeWithTag("album_day_2026-10-07").performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("다음 달").performScrollTo().performClick()
            compose.onNodeWithText("이번 달에는 달린 기록이 없어요").assertIsDisplayed()
        } finally {
            files.forEach { it.delete() }
        }
    }
}
