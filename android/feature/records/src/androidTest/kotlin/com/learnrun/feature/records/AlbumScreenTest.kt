package com.learnrun.feature.records

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.CardPhotoFiles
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
            // 사진 카드 칸은 사진만 담은 이미지(T257)를 그린다.
            val photoPath = CardPhotoFiles.pathFor(cards[0].id)
            val photoFile = File(context.filesDir, photoPath)
            Bitmap.createBitmap(8, 10, Bitmap.Config.ARGB_8888).also { bitmap ->
                photoFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) }
                bitmap.recycle()
            }
            val cell =
                AlbumDayCell(
                    month,
                    month.atDay(23),
                    listOf(first, second),
                    AlbumCardKind.PHOTO,
                    true,
                    photoPath = photoPath,
                    stageNumber = 4,
                )
            val older = AlbumDayCell(month, month.atDay(7), listOf(second), AlbumCardKind.AUTO, false, stageNumber = 3)
            compose.setContent {
                var open by remember { mutableStateOf(false) }
                var original by remember { mutableStateOf<RecordCard?>(null) }
                var displayedMonth by remember { mutableStateOf(month) }
                LearnRunTheme {
                    val cells =
                        if (displayedMonth ==
                            month
                        ) {
                            listOf(cell) + List(14) { older.copy(localDate = month.atDay(22 - it)) } + older
                        } else {
                            emptyList()
                        }
                    AlbumScreen(
                        AlbumState(AlbumSelection(displayedMonth), AlbumMonth(displayedMonth, cells, photoCards = 1)),
                        {},
                        { displayedMonth = displayedMonth.plusMonths(it) },
                        { open = true },
                        {},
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
                    original?.let { OriginalCardViewer(it, onDismiss = { original = null }) }
                }
            }
            compose.onNodeWithContentDescription("10월 23일 금요일, 사진 카드, 2회, 오늘").assertIsDisplayed()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("album_photo_2026-10-23", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodesWithText("사진 카드 크게 보기").assertCountEquals(0)
            compose.onNodeWithTag("album_day_2026-10-23").performClick()
            // 하루 시트 A안(T260): 가운데 카드 한 장씩 좌우로 넘기고, 아래 러닝 줄이 지금 카드의 기록 상세로 간다.
            compose.onNodeWithTag("album_run_row").assertIsDisplayed()
            compose.onNodeWithTag("album_run_row").performClick()
            compose.onNodeWithContentDescription("다음 러닝").performClick()
            compose.onAllNodesWithContentDescription("다음 러닝").assertCountEquals(0)
            compose.onNodeWithTag("album_run_row").performClick()
            assertEquals(listOf(first, second), selected)
            // 카드를 누르면 어두운 크게 보기(T261)가 열린다.
            compose.onNodeWithContentDescription("자동 카드 크게 보기").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("저장된 카드 원본").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("저장된 카드 원본").assertIsDisplayed()
            compose.onNodeWithContentDescription("닫기").performClick()
            compose.onNodeWithTag("album_run_row").assertIsDisplayed()
            compose.onNodeWithContentDescription("사진 카드 크게 보기").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("저장된 카드 원본").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("닫기").performClick()
            compose.onNodeWithContentDescription("닫기").performClick()
            // 페이지 없이 스크롤로 그 달 마지막 칸까지 간다(DEC-011-16).
            compose.onNodeWithTag("album_list").performScrollToNode(hasTestTag("album_day_2026-10-07"))
            compose.onNodeWithTag("album_day_2026-10-07").assertIsDisplayed()
            compose.onNodeWithContentDescription("다음 달").performClick()
            compose.onNodeWithText("달린 기록이 없어요").assertIsDisplayed()
        } finally {
            files.forEach { it.delete() }
            File(context.filesDir, CardPhotoFiles.pathFor(cards[0].id)).delete()
        }
    }
}
