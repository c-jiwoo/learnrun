package com.learnrun.feature.prerun

import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** 시안의 체크인 조작을 저장 use case까지 연결해 검증한다. 기기 없이 Robolectric에서 실행한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CheckInFlowTest {
    @get:Rule val composeRule = createComposeRule()
    private val ids = SeededIdGenerator(5016)
    private val owner = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val repository = Repository()

    private fun show() {
        val reader = FakeTodayRunPlanReader(PreRunPlans.ready(bundle))
        val vm =
            PreRunViewModel(
                PreRunRoute.stage(),
                ObservePreRunState(reader),
                PreRunDraftSession(owner, PreRunRoute.stage(), repository, clock, ids),
            )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunDestination(
                    vm,
                    PreRunSlots({ _, selected, _ -> Text("선택 ${selected.kind}") }, { Text("인터벌 구역") }, { Text("측정 안내") }),
                    {},
                )
            }
        }
    }

    @Test
    fun `필수 응답을 마치고 다음을 누르면 달리기 방식 구역으로 이동한다`() {
        show()
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        composeRule.onNodeWithTag(PreRunTestTags.RUN_MODE).assertIsDisplayed()
    }

    @Test
    fun `오늘 목표와 주간 회차가 보이고 피로도 미선택은 안내한다`() {
        show()
        composeRule.onNodeWithText("이번 주 1번째", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("선택 MAINTENANCE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("목표 페이스", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("이어 달리기", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        composeRule.onNodeWithText("피로도를 골라 주세요").assertIsDisplayed()
    }

    @Test
    fun `저장된 선택과 체크인 값이 새 화면에 복원된다`() {
        runBlocking {
            val session = PreRunDraftSession(owner, PreRunRoute.stage(), repository, clock, ids)
            session.open()
            session.pain(false)
            session.fatigue(2)
            session.select(RunSelection(RunSlotKind.CHALLENGE, StageSelection.Current))
            session.confirm()
            session.leave()
        }
        show()
        composeRule.onNodeWithText("선택 CHALLENGE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().assertIsSelected()
    }

    @Test
    fun `통증 부위 복수 선택과 피로도를 저장하고 같은 준비의 안내는 한 번만 표시한다`() {
        show()
        composeRule.onNodeWithTag("checkin_pain_yes").performScrollTo().performClick()
        composeRule
            .onNodeWithTag("checkin_area_KNEE")
            .performScrollTo()
            .performClick()
            .assertIsOn()
        composeRule
            .onNodeWithTag("checkin_area_CALF")
            .performScrollTo()
            .performClick()
            .assertIsOn()
        composeRule.onNodeWithTag("checkin_fatigue_3").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        composeRule.onNodeWithText(PreRunPhrases.text(PreRunPhrases.PAIN_NOTICE)).assertIsDisplayed()
        composeRule.onNodeWithText("확인").performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        composeRule.onNodeWithText(PreRunPhrases.text(PreRunPhrases.PAIN_NOTICE)).assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `완료된 체크인 카드를 이미지로 렌더링한다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                com.learnrun.feature.prerun.section.CheckInSection(
                    com.learnrun.core.domain.prerun.model
                        .PreRunCheckIn(false, emptySet(), 2),
                    {},
                    {},
                    {},
                    {},
                )
            }
        }
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        File(System.getProperty("java.io.tmpdir"), "learnrun-checkin-preview.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private class Repository : PreRunDraftRepository {
        private var value: PreRunDraft? = null

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
