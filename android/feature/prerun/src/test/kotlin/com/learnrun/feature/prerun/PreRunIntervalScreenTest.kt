package com.learnrun.feature.prerun

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** 외부 선택 패널은 slot fake로 두고 005 ViewModel이 007 구성을 표시·제거하는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreRunIntervalScreenTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun `인터벌 구성 slot은 선택 중에만 보이고 도전 전환 후 사라진다`() {
        val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
        val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, SeededIdGenerator(50251).newId())
        val plan = PreRunPlans.ready(bundle).copy(defaultSelection = RunSelection(RunSlotKind.INTERVAL))
        val observe =
            ObservePreRunState(
                FakeTodayRunPlanReader(plan),
                resolve = { today, selection ->
                    if (selection.kind == RunSlotKind.INTERVAL) {
                        DomainResult.Success(requireNotNull(today.maintenance).copy(kind = RunSlotKind.INTERVAL))
                    } else {
                        ResolveRunSelection()(today, selection)
                    }
                },
                profiles = flowOf(bundle.profile),
            )
        val vm = PreRunViewModel(PreRunRoute.stage(), observe)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunDestination(
                    vm,
                    PreRunSlots(
                        selectionPanel = { _, _, select ->
                            LearnRunTextButton("기록 도전", { select(RunSelection(RunSlotKind.CHALLENGE)) })
                        },
                        intervalSection = { Text("인터벌 구성 ${it.repetitions}회") },
                        assessmentGuide = { Text("측정 안내") },
                    ),
                    {},
                )
            }
        }
        composeRule.onNodeWithText("인터벌 구성", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("기록 도전").performScrollTo().performClick()
        composeRule.onNodeWithText("인터벌 구성", substring = true).assertDoesNotExist()
    }
}
