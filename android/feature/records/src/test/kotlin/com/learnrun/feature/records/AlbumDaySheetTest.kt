package com.learnrun.feature.records

import android.graphics.Bitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.album.AlbumDaySheet
import com.learnrun.feature.records.album.AlbumDayState
import com.learnrun.feature.records.album.AlbumRun
import com.learnrun.feature.records.album.OriginalCardViewer
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// T260·T261 (DEC-011-16): 하루 시트 A안(가운데 카드·좌우 넘김·러닝 줄)과 어두운 크게 보기.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// 시트 안 카드가 커서 기본 화면(320×470dp)에서는 펼침 중 일부가 밖에 걸린다. 실제 폰 크기로 그린다.
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class AlbumDaySheetTest {
    @get:Rule val compose = createComposeRule()

    // 2026-11-09는 월요일이다.
    private val date = LocalDate.of(2026, 11, 9)
    private val base = detailOf(fixture())
    private val written = mutableListOf<File>()

    @After fun cleanUp() {
        written.forEach { it.delete() }
    }

    private fun detail(
        stage: Int,
        meters: Double,
    ): RecordDetail {
        val id = Id(UUID.randomUUID())
        return base.copy(runId = id, startConditions = base.startConditions.copy(selectedStageNumber = stage), distanceMeters = meters)
    }

    private fun card(
        runId: Id,
        kind: CardKind = CardKind.PHOTO,
    ): RecordCard {
        val id = Id(UUID.randomUUID())
        return RecordCard(
            id,
            runId,
            RecordsScenarios.OWNER,
            kind,
            CardContent(null, 600_000, null, null),
            "cards/$id.png",
            Instant.parse("2026-11-09T12:00:00Z"),
            null,
        )
    }

    private fun savePng(card: RecordCard) {
        val file = File(RuntimeEnvironment.getApplication().filesDir, card.imagePath)
        file.parentFile!!.mkdirs()
        val bitmap = Bitmap.createBitmap(8, 10, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        written += file
    }

    private fun run(
        detail: RecordDetail,
        cards: List<RecordCard> = emptyList(),
    ) = AlbumRun(detail.runId, detail, cards)

    @Test fun `single run shows date title and run row without summary or pager position`() {
        val only = detail(stage = 3, meters = 3_210.0)
        compose.setContent { LearnRunTheme { AlbumDaySheet(AlbumDayState(date, listOf(run(only))), {}, {}, {}) } }
        compose.waitForIdle()

        compose.onNodeWithText("11월 9일 월요일").assertExists()
        compose.onAllNodesWithText("3.21km").assertCountEquals(1) // 러닝 줄 거리 칸만, 합계 부제는 없다
        compose.onNodeWithText("스테이지 3 · ${kindText(only.kind)}").assertExists()
        compose.onAllNodesWithText("러닝 1 / 1").assertCountEquals(0)
        compose.onAllNodesWithText("다음 러닝").assertCountEquals(0)
        // 카드가 없는 러닝은 섬을 그리고 누를 수 없다.
        compose.onNodeWithContentDescription("카드 없음").assertExists()
    }

    // S15P31E104-595: 기록 도전은 선택 스테이지에 당시 현재 스테이지가 들어 있다. 러닝 줄은 기록 상세 제목처럼 도전 대상 스테이지를 쓴다.
    @Test fun `challenge run row uses the challenge target stage like the record detail title`() {
        val challenge =
            base.copy(
                runId = Id(UUID.randomUUID()),
                kind = RunKind.CHALLENGE,
                startConditions = base.startConditions.copy(currentStageNumber = 1, selectedStageNumber = 1, challengeStageNumber = 2),
            )
        compose.setContent { LearnRunTheme { AlbumDaySheet(AlbumDayState(date, listOf(run(challenge))), {}, {}, {}) } }
        compose.waitForIdle()

        compose.onNodeWithText("스테이지 2 · ${kindText(RunKind.CHALLENGE)}").assertExists()
        compose.onAllNodesWithText("스테이지 1 · ${kindText(RunKind.CHALLENGE)}").assertCountEquals(0)
    }

    // 여정이 있는 run도 여정 종류 없이 "스테이지 5"만 쓴다.
    @Test fun `run row shows only the stage number without the journey kind`() {
        val plain = detail(stage = 5, meters = 3_000.0)
        val extend = plain.copy(startConditions = plain.startConditions.copy(journeyKind = JourneyKind.EXTEND))
        compose.setContent { LearnRunTheme { AlbumDaySheet(AlbumDayState(date, listOf(run(extend))), {}, {}, {}) } }
        compose.waitForIdle()

        compose.onNodeWithText("스테이지 5 · ${kindText(extend.kind)}").assertExists()
        compose.onAllNodesWithText("여정", substring = true).assertCountEquals(0)
    }

    @Test fun `two runs page with next and previous keys and run row follows the current card`() {
        val first = detail(stage = 3, meters = 2_000.0)
        val second = detail(stage = 4, meters = 5_500.0)
        val opened = mutableListOf<Id>()
        compose.setContent {
            LearnRunTheme { AlbumDaySheet(AlbumDayState(date, listOf(run(first), run(second))), {}, { opened += it }, {}) }
        }
        compose.waitForIdle()

        compose.onAllNodesWithText("달렸어요", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("러닝 1 / 2").assertCountEquals(0)
        compose.onNodeWithText("스테이지 3 · ${kindText(first.kind)}").assertExists()
        compose.onAllNodesWithText("이전 러닝").assertCountEquals(0)
        compose.onNodeWithTag("album_run_row").performClick()
        assertEquals(listOf(first.runId), opened)

        compose.onNodeWithContentDescription("다음 러닝").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("스테이지 4 · ${kindText(second.kind)}").assertExists()
        compose.onNodeWithText("5.50km").assertExists()
        compose.onAllNodesWithText("다음 러닝").assertCountEquals(0)
        compose.onNodeWithTag("album_run_row").performClick()
        assertEquals(listOf(first.runId, second.runId), opened)

        compose.onNodeWithContentDescription("이전 러닝").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("스테이지 3 · ${kindText(first.kind)}").assertExists()
    }

    // 기록 상세에 다녀와 시트를 다시 그려도 보던 러닝 카드에서 연다.
    @Test fun `sheet reopens on the run that was being viewed`() {
        val first = detail(stage = 3, meters = 2_000.0)
        val second = detail(stage = 4, meters = 5_500.0)
        val seen = mutableListOf<Id>()
        compose.setContent {
            LearnRunTheme {
                AlbumDaySheet(
                    AlbumDayState(date, listOf(run(first), run(second))),
                    {},
                    {},
                    {},
                    currentRun = second.runId.toString(),
                    onCurrentRunChange = { seen += it },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("스테이지 4 · ${kindText(second.kind)}").assertExists()
        assertEquals(second.runId, seen.last())
    }

    @Test fun `card with saved png opens the original viewer`() {
        val only = detail(stage = 2, meters = 4_000.0)
        val photo = card(only.runId).also(::savePng)
        val auto = card(only.runId, CardKind.AUTO)
        val originals = mutableListOf<RecordCard>()
        compose.setContent {
            LearnRunTheme { AlbumDaySheet(AlbumDayState(date, listOf(run(only, listOf(auto, photo)))), {}, {}, { originals += it }) }
        }
        compose.waitForIdle()

        // 사진 카드를 자동 카드보다 먼저 보여 준다.
        compose.onNodeWithContentDescription("사진 카드 크게 보기").performClick()
        assertEquals(listOf(photo), originals)
    }

    @Test fun `empty run list does not crash the sheet`() {
        compose.setContent { LearnRunTheme { AlbumDaySheet(AlbumDayState(date, emptyList()), {}, {}, {}) } }
        compose.waitForIdle()
        compose.onNodeWithText("11월 9일 월요일").assertExists()
    }

    @Test fun `viewer shows kind and subtitle, detail key and close`() {
        val only = detail(stage = 2, meters = 4_000.0)
        val photo = card(only.runId).also(::savePng)
        var details = 0
        var dismissed = 0
        compose.setContent {
            LearnRunTheme {
                OriginalCardViewer(
                    photo,
                    onDismiss = { dismissed++ },
                    subtitle = "11월 9일 월요일 · 러닝 2",
                    onDetail = { details++ },
                    readDispatcher = Dispatchers.Unconfined,
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("앨범을 불러오고 있어요").fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText("사진 카드").assertIsDisplayed()
        compose.onNodeWithText("11월 9일 월요일 · 러닝 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("저장된 카드 원본").assertIsDisplayed()
        compose.onNodeWithContentDescription("사진첩에 저장").assertIsDisplayed()
        compose.onNodeWithText("이 러닝 기록 상세 보기").performClick()
        assertEquals(1, details)
        compose.onNodeWithContentDescription("닫기").performClick()
        assertEquals(1, dismissed)
    }

    @Test fun `viewer without a file hides save and detail when there is no run`() {
        val only = detail(stage = 2, meters = 4_000.0)
        val missing = card(only.runId, CardKind.AUTO)
        compose.setContent { LearnRunTheme { OriginalCardViewer(missing, onDismiss = {}, readDispatcher = Dispatchers.Unconfined) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("앨범을 불러오고 있어요").fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText("자동 카드").assertIsDisplayed()
        compose.onNodeWithText("카드 이미지를 열 수 없어요").assertIsDisplayed()
        compose.onAllNodesWithText("이 러닝 기록 상세 보기").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("사진첩에 저장").assertCountEquals(0)
    }
}
