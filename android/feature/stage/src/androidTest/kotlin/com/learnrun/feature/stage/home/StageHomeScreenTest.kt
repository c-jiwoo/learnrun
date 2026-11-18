package com.learnrun.feature.stage.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.JourneySummary
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

// T026: SC-001, US1-4·6. 홈에서 현재 단계와 섬을 보고, 섬을 눌러 연 단계 시트에서 회차·목표·출발을 본다. 잠금 내용은 주입한 slot만 쓴다.
@RunWith(AndroidJUnit4::class)
class StageHomeScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val ladderId = Id(UUID.fromString("00400000-0000-4000-8000-000000000001"))
    private val paceRange = PaceRange(fastSecPerKm = 345.0, slowSecPerKm = 375.0)
    private val maintenanceGoal = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(20).toMillis())
    private val challengeGoal = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(22).toMillis())

    @Test
    fun firstJourneyHasNoWelcomeCardOrRestoreIconAndCanStartRunning() {
        val starts = mutableListOf<Int?>()
        show(firstStagePlan(), onStartRun = { starts += it })

        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("여정이 시작됐어요").assertDoesNotExist()
        composeRule.onNodeWithText("오늘 추천").assertIsDisplayed()
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        composeRule.onNodeWithTag("stage_start_run").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(listOf<Int?>(null), starts) }
    }

    @Test
    fun weeklyGoalCardStillMinimizesAndRestoresWithoutLeavingIconOnFirstJourney() {
        val plan = mutableStateOf(readyPlan(completedRuns = 3))
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(plan = plan.value, lockedContent = {}, onStartRun = {})
            }
        }

        composeRule.onNodeWithTag("stage_home_card").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("안내 접기").performClick()
        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("stage_home_card").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("안내 접기").performClick()

        composeRule.runOnIdle { plan.value = firstStagePlan() }

        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("오늘 추천").assertIsDisplayed()
    }

    @Test
    fun firstStageAwaitingNextGoalKeepsItsActionCard() {
        show(firstStagePlan().copy(challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false)))

        composeRule.onNodeWithTag("stage_home_card").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_home_next_goal").assertIsDisplayed()
        composeRule.onNodeWithText("여정이 시작됐어요").assertDoesNotExist()
    }

    @Test
    fun fourCompletionsShowReadableSuggestionAndMarkDisplayedPlanOnce() {
        val displayed = readyPlan(completedRuns = 4).copy(lowerStageSuggestion = true)
        val plan = mutableStateOf(displayed)
        val shown = mutableListOf<TodayRunPlan>()
        composeRule.setContent {
            StageHomeScreen(
                plan.value,
                lockedContent = {},
                onStartRun = {},
                onLowerStageSuggestionShown = { shown += it },
            )
        }

        composeRule.onNodeWithTag("stage_lower_suggestion").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(listOf(displayed), shown)
            plan.value = displayed.copy(version = 2L, lowerStageSuggestion = false)
        }
        composeRule.onNodeWithText("오늘은 낮은 스테이지로 달려 볼까요?").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("5", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 유지", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20", substring = true)
        composeRule.runOnIdle { assertEquals(listOf(displayed), shown) }
    }

    // 018 T137: 단계 시트 slot은 연 단계 번호를 받아 설명 아래, 출발 버튼 위에 그린다. 홈 아래 안내에는 그리지 않는다.
    @Test
    fun stageSheetSlotDrawsBetweenGoalAndStartButton() {
        val opened = mutableListOf<Int>()
        composeRule.setContent {
            StageHomeScreen(
                readyPlan(completedRuns = 0),
                lockedContent = {},
                onStartRun = {},
                stageSheetContent = { stage ->
                    opened += stage
                    Text("단계 $stage 요약", modifier = Modifier.testTag("stage_sheet_extra"))
                },
            )
        }
        composeRule.onNodeWithTag("stage_sheet_extra").assertDoesNotExist()
        openSheet("stage_node_current")
        val goal = composeRule.onNodeWithTag("stage_selection_goal").getUnclippedBoundsInRoot().top
        val extra = composeRule.onNodeWithTag("stage_sheet_extra").getUnclippedBoundsInRoot().top
        val button = composeRule.onNodeWithTag("stage_start_run").getUnclippedBoundsInRoot().top
        assertTrue("목표 줄 $goal < slot $extra", goal < extra)
        assertTrue("slot $extra < 버튼 $button", extra < button)
        composeRule.runOnIdle { assertTrue(opened.isNotEmpty() && opened.all { it == 5 }) }
    }

    // 004 T174·T176: 단계 시트에는 시작 화면과 같은 목표 줄이 알약 줄 아래, 출발 버튼 위에 있고 큰 목표 숫자는 없다.
    @Test
    fun stageSheetShowsGoalRowsAboveStartButtonWithoutBigGoal() {
        composeRule.setContent { StageHomeScreen(readyPlan(completedRuns = 0), lockedContent = {}, onStartRun = {}) }
        openSheet("stage_node_current")
        val kind = composeRule.onNodeWithTag("stage_next_kind").getUnclippedBoundsInRoot().top
        val rows = composeRule.onNodeWithTag("stage_sheet_goal_rows").getUnclippedBoundsInRoot().top
        val button = composeRule.onNodeWithTag("stage_start_run").getUnclippedBoundsInRoot().top
        assertTrue("알약 줄 $kind < 목표 줄 $rows", kind < rows)
        assertTrue("목표 줄 $rows < 버튼 $button", rows < button)
        // T176: 큰 목표 숫자·"이어 달리기"·페이스 줄은 없다. 목표 값은 아래 목표 줄에만 있다.
        composeRule.onNodeWithTag("stage_next_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_next_goal_suffix").assertDoesNotExist()
    }

    // 012 T028·T045: 상단 보상·하단 카드 slot은 READY 홈에만 그리고 잠금 화면에는 그리지 않는다.
    @Test
    fun topBarSlotShowsOnReadyHomeOnly() {
        val plan = mutableStateOf(readyPlan())
        composeRule.setContent {
            StageHomeScreen(
                plan.value,
                lockedContent = { Text("잠금 slot") },
                onStartRun = {},
                topBarContent = { Text("상단 보상", modifier = Modifier.testTag("engagement_top_bar")) },
                bottomCardContent = { Text("목표 달성", modifier = Modifier.testTag("engagement_bottom_card")) },
            )
        }
        composeRule.onNodeWithTag("engagement_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("engagement_bottom_card").performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle { plan.value = plan.value.copy(readiness = StageReadiness.NEEDS_FIRST_ASSESSMENT) }
        composeRule.onNodeWithTag("engagement_top_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("engagement_bottom_card").assertDoesNotExist()
        composeRule.onNodeWithText("잠금 slot").assertIsDisplayed()
    }

    @Test
    fun hiddenOrLockedHomeDoesNotShowOrMarkSuggestionAndNewVisitUsesStoredFlag() {
        val plan = mutableStateOf(readyPlan().copy(lowerStageSuggestion = true))
        val visible = mutableStateOf(false)
        var marks = 0
        composeRule.setContent {
            StageHomeScreen(
                plan.value,
                lockedContent = { Text("잠금 slot") },
                onStartRun = {},
                isHomeVisible = visible.value,
                onLowerStageSuggestionShown = { marks++ },
            )
        }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(0, marks)
            visible.value = true
        }
        composeRule.onNodeWithTag("stage_lower_suggestion").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(1, marks)
            visible.value = false
            plan.value = plan.value.copy(lowerStageSuggestion = false)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { visible.value = true }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle {
            plan.value = plan.value.copy(readiness = StageReadiness.NEEDS_FIRST_ASSESSMENT, lowerStageSuggestion = true)
        }
        composeRule.onNodeWithText("잠금 slot").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, marks) }
    }

    @Test
    fun offscreenGuidanceIsNotMarkedUntilItsTextIsVisible() {
        var marks = 0
        composeRule.setContent {
            BelowWindow {
                StageHomeScreen(
                    readyPlan().copy(lowerStageSuggestion = true),
                    lockedContent = {},
                    onStartRun = {},
                    onLowerStageSuggestionShown = { marks++ },
                )
            }
        }
        composeRule.runOnIdle { assertEquals(0, marks) }
        bringHomeIntoWindow()
        composeRule.onNodeWithTag("stage_lower_suggestion").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(1, marks) }
    }

    @Test
    fun visibleGuidanceUsesLatestCallbackAndCancelsItWhenHomeIsHidden() {
        val visible = mutableStateOf(true)
        var oldCalls = 0
        var latestCalls = 0
        var cancelled = 0
        val callback = mutableStateOf<suspend (TodayRunPlan) -> Unit>({ oldCalls++ })
        composeRule.setContent {
            BelowWindow {
                StageHomeScreen(
                    readyPlan().copy(lowerStageSuggestion = true),
                    lockedContent = {},
                    onStartRun = {},
                    isHomeVisible = visible.value,
                    onLowerStageSuggestionShown = callback.value,
                )
            }
        }
        composeRule.runOnIdle {
            callback.value = {
                latestCalls++
                try {
                    awaitCancellation()
                } finally {
                    cancelled++
                }
            }
        }
        bringHomeIntoWindow()
        composeRule.onNodeWithTag("stage_lower_suggestion").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(0, oldCalls)
            assertEquals(1, latestCalls)
            visible.value = false
        }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, cancelled) }
    }

    // stage_axis·stage_current_goal은 누를 수 있는 요약 카드 안 글이라 카드 semantics에 합쳐진다. unmerged tree에서 찾는다.
    @Test
    fun readyShowsCurrentStageAxisProgressAndNextMaintenanceGoalOnOneScreen() {
        show(readyPlan())

        composeRule.onNodeWithTag("stage_current_stage").assertIsDisplayed().assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_axis", useUnmergedTree = true).assertIsDisplayed().assertTextContains("시간", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_next_kind").assertIsDisplayed().assertTextContains("기록 유지", substring = true)
        composeRule
            .onNodeWithTag("stage_selection_goal")
            .assertIsDisplayed()
            .assertTextContains("20", substring = true)
            .assertTextContains("분", substring = true)
        composeRule.onNodeWithTag("stage_start_run").assertIsDisplayed()
        composeRule.onNodeWithText("테스트 잠금 내용").assertDoesNotExist()
        assertNoUnitText()
    }

    @Test
    fun twoCompletionsUpdateNextRunToChallengeAndItsGoal() {
        val plan = mutableStateOf(readyPlan())
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(
                    plan = plan.value,
                    lockedContent = { Text("테스트 잠금 내용") },
                    onStartRun = {},
                )
            }
        }
        composeRule.onNodeWithTag("stage_current_goal", useUnmergedTree = true).assertTextContains("20", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 유지", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20", substring = true)
        // 시트에는 닫기 링크가 없어 시트의 닫기 동작(바깥 누르기·뒤로 키와 같다)으로 닫는다.
        composeRule.onNodeWithTag("stage_sheet").performSemanticsAction(SemanticsActions.Dismiss)

        composeRule.runOnIdle { plan.value = readyPlan(completedRuns = 2).copy(version = 2L) }

        composeRule.onNodeWithTag("stage_current_stage").assertIsDisplayed().assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_axis", useUnmergedTree = true).assertIsDisplayed().assertTextContains("시간", substring = true)
        // 이번 주 세 번째 러닝은 기록 도전을 권하므로 스테이지 6 섬에서 시트를 연다.
        openSheet("stage_node_next")
        composeRule.onNodeWithTag("stage_next_kind").assertIsDisplayed().assertTextContains("기록 도전", substring = true)
        composeRule
            .onNodeWithTag("stage_selection_goal")
            .assertIsDisplayed()
            .assertTextContains("22", substring = true)
            .assertTextContains("분", substring = true)
        composeRule.onNodeWithText("테스트 잠금 내용").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_current_goal", useUnmergedTree = true).assertTextContains("20", substring = true)
        assertNoUnitText()
    }

    @Test
    fun maxStageUsesMaintenanceGoalWithoutInventingANextStage() {
        val plan = readyPlan(completedRuns = 2)
        val maximumGoal = maintenanceGoal.copy(durationMs = Duration.ofMinutes(120).toMillis())
        show(
            plan.copy(
                currentStageNumber = 30,
                maintenance = requireNotNull(plan.maintenance).copy(currentStageNumber = 30, selectedStageNumber = 30, goal = maximumGoal),
                challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false),
            ),
        )

        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("30", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 유지", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("120", substring = true)
        composeRule.onNodeWithTag("stage_sheet_next_goal").assertIsDisplayed()
        composeRule.onAllNodesWithText("31", substring = true).assertCountEquals(0)
    }

    // T124: FR-039·FR-044. 여정 마지막 단계를 깼으면 홈 안내 카드와 지금 단계 시트에 "다음 목표 정하기"를 두고,
    // 도전 차례여도 기록 유지로 달린다고 안내한다.
    @Test
    fun awaitingNextGoalOffersNextGoalOnCardAndSheetAndKeepsMaintenanceOnChallengeTurn() {
        val plan = readyPlan(completedRuns = 2)
        var nextGoals = 0
        val lowerStarts = mutableListOf<Int?>()
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(
                    plan =
                        plan.copy(
                            defaultKind = RunSlotKind.MAINTENANCE,
                            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
                            challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false),
                        ),
                    lockedContent = {},
                    onStartRun = { lowerStarts += it },
                    onSetNextGoal = { nextGoals++ },
                )
            }
        }

        composeRule.onNodeWithTag("stage_home_card").performScrollTo().assertIsDisplayed()
        composeRule
            .onAllNodesWithText("기록 도전 차례지만 다음 목표를 정하기 전이라 기록 유지로 달려요")
            .assertCountEquals(1)
        composeRule.onNodeWithTag("stage_home_next_goal").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(1, nextGoals) }

        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 유지", substring = true)
        composeRule.onNodeWithTag("stage_sheet_next_goal").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.runOnIdle {
            assertEquals(2, nextGoals)
            assertEquals(listOf<Int?>(null), lowerStarts)
        }
        composeRule.onNodeWithTag("stage_node_next").assertDoesNotExist()
    }

    @Test
    fun distanceGoalKeepsTheFractionalKilometers() {
        val plan = readyPlan(completedRuns = 2)
        val currentGoal = Goal(axis = Axis.DISTANCE, distanceMeters = 3_000.0)
        show(
            plan.copy(
                axis = Axis.DISTANCE,
                maintenance = requireNotNull(plan.maintenance).copy(axis = Axis.DISTANCE, goal = currentGoal),
                challenge =
                    ChallengeAvailability.Available(
                        targetStage = 6,
                        goal = currentGoal.copy(distanceMeters = 3_300.0),
                        paceRange = paceRange,
                    ),
            ),
        )

        composeRule.onNodeWithTag("stage_axis", useUnmergedTree = true).assertTextContains("거리", substring = true)
        openSheet("stage_node_next")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("3.3km", substring = true)
    }

    @Test
    fun recordGoalShowsBothDistanceAndTargetTimeIncludingSeconds() {
        val plan = readyPlan(completedRuns = 2)
        val currentGoal = Goal(axis = Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = Duration.ofMinutes(32).toMillis())
        show(
            plan.copy(
                axis = Axis.RECORD,
                maintenance = requireNotNull(plan.maintenance).copy(axis = Axis.RECORD, goal = currentGoal),
                challenge =
                    ChallengeAvailability.Available(
                        targetStage = 6,
                        goal = currentGoal.copy(targetTimeMs = Duration.ofMinutes(31).plusSeconds(20).toMillis()),
                        paceRange = paceRange,
                    ),
            ),
        )

        // 요약 줄은 거리와 시간을 나눠 보여 주고, 시트는 두 값을 함께 쓴다.
        composeRule.onNodeWithTag("stage_current_goal", useUnmergedTree = true).assertTextContains("32분", substring = true)
        openSheet("stage_node_next")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 31분 20초", substring = true)
    }

    // T172(T114 변경): FR-004. 홈 요약 카드에는 여정 번호·종류·여정 목표 줄을 두지 않고, 단계 목표는 여정 종류에 맞춘 문구로 보인다.
    @Test
    fun homeHidesJourneyLineAndShowsKindSpecificStageGoal() {
        show(
            journeyPlan(
                kind = JourneyKind.EXTEND,
                fixedGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES),
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 3_970.0),
            ),
        )

        composeRule.onNodeWithTag("stage_home_journey", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("stage_home_journey_goal", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onAllNodesWithText("2번째 여정", substring = true, useUnmergedTree = true).assertCountEquals(0)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextEquals("30분")
        composeRule.onNodeWithTag("stage_selection_target").assertTextEquals("3.97km")
    }

    // FR-004(2026-11-17): 홈 아래 안내 자리에 여정 목표·진행·남은 양을 보이는 내 목표 카드를 늘 둔다.
    @Test
    fun homeShowsJourneyGoalCard() {
        show(
            journeyPlan(
                kind = JourneyKind.EXTEND,
                fixedGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES),
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 3_970.0),
            ),
        )

        composeRule.onNodeWithTag("stage_home_goal_card").assertExists()
        composeRule.onNodeWithTag("stage_home_goal_text", useUnmergedTree = true).assertTextEquals("30분 동안 5km")
        composeRule.onNodeWithTag("stage_home_goal_remaining", useUnmergedTree = true).assertTextContains("1.03km", substring = true)
        composeRule.onNodeWithTag("stage_home_goal_stages", useUnmergedTree = true).assertTextContains("14단계", substring = true)
    }

    @Test
    fun homeHidesJourneyGoalCardWithoutJourney() {
        show(readyPlan())

        composeRule.onNodeWithTag("stage_home_goal_card").assertDoesNotExist()
    }

    @Test
    fun reduceJourneyGoalShowsDistanceAndTargetTime() {
        val fixed = Goal(axis = Axis.DISTANCE, distanceMeters = 10_000.0)
        show(
            journeyPlan(
                kind = JourneyKind.REDUCE,
                fixedGoal = fixed,
                journeyGoal = fixed.copy(targetTimeMs = Duration.ofMinutes(60).toMillis()),
                currentGoal = fixed.copy(targetTimeMs = Duration.ofMinutes(75).plusSeconds(59).toMillis()),
            ),
        )

        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextEquals("10km")
        composeRule.onNodeWithTag("stage_selection_target").assertTextEquals("75분 59초")
    }

    @Test
    fun holdJourneyGoalSaysWithoutStopping() {
        val fixed = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES)
        show(
            journeyPlan(
                kind = JourneyKind.HOLD,
                fixedGoal = fixed,
                journeyGoal = fixed,
                currentGoal = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(9).toMillis()),
            ),
        )

        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("쉬지 않고 9분", substring = true)
    }

    // T112: 전체 여정 지도의 섬은 30개가 아니라 이번 여정 단계 수만큼이다.
    @Test
    fun journeyMapDrawsOneIslandPerJourneyStage() {
        show(
            journeyPlan(
                kind = JourneyKind.EXTEND,
                fixedGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES),
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 3_970.0),
            ),
        )

        composeRule.onNodeWithTag("stage_home_banner").performClick()
        composeRule.onNodeWithTag("stage_journey").assertIsDisplayed()
        (1..JOURNEY_STAGES).forEach { composeRule.onNodeWithTag("stage_journey_node_$it").assertExists() }
        composeRule.onNodeWithTag("stage_journey_node_${JOURNEY_STAGES + 1}").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_journey_node_30").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_journey_count", useUnmergedTree = true).assertTextContains("3", substring = true)
        composeRule.onNodeWithTag("stage_journey_count_total", useUnmergedTree = true).assertTextContains("17", substring = true)
    }

    @Test
    fun lockedSlotReplacesReadyHomeWhenPlanIsNotReady() {
        val plan = mutableStateOf(readyPlan())
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(
                    plan = plan.value,
                    lockedContent = { Text("잠금 slot") },
                    onStartRun = {},
                )
            }
        }
        composeRule.onNodeWithText("잠금 slot").assertDoesNotExist()
        composeRule.runOnIdle { plan.value = TodayRunPlan(version = 2L, readiness = StageReadiness.NEEDS_LADDER_SELECTION) }
        composeRule.onNodeWithText("잠금 slot").assertIsDisplayed()
    }

    @Test
    fun smallScreenWithLargeTextCanScrollToStartButton() {
        var starts = 0
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                LearnRunTheme(darkTheme = false) {
                    Box(Modifier.height(320.dp)) {
                        StageHomeScreen(readyPlan(), lockedContent = {}, onStartRun = { starts++ })
                    }
                }
            }
        }

        openSheet("stage_node_current")
        composeRule
            .onNodeWithTag("stage_start_run")
            .assertIsDisplayed()
            .performClick()
        composeRule.runOnIdle { assertEquals(1, starts) }
    }

    @Test
    fun readyStartInvokesSuppliedCallbackOnce() {
        var starts = 0
        show(readyPlan(), onStartRun = { starts++ })
        composeRule.runOnIdle { assertEquals(0, starts) }

        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").assertIsDisplayed().performClick()

        composeRule.runOnIdle { assertEquals(1, starts) }
    }

    @Test
    fun pendingJudgementAppearsUntilLastPendingRunIsFinalizedAndStillAllowsStarting() {
        val plan = mutableStateOf(readyPlan())
        val pendingIds = listOf(Id(UUID(0, 2)), Id(UUID(0, 3)))
        var starts = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(plan.value, lockedContent = {}, onStartRun = { starts++ })
            }
        }
        composeRule.onNodeWithText("판정 중").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("5", substring = true)
        openSheet("stage_node_current")

        composeRule.runOnIdle { plan.value = plan.value.copy(judgementPendingRunIds = pendingIds) }

        composeRule.onNodeWithTag("stage_judgement_pending").assertIsDisplayed().assertTextContains("판정 중")
        composeRule.onAllNodesWithText("판정 중").assertCountEquals(1)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        composeRule
            .onNodeWithTag("stage_start_run")
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(1, starts)
            plan.value = plan.value.copy(judgementPendingRunIds = pendingIds.takeLast(1))
        }
        composeRule.onNodeWithTag("stage_judgement_pending").performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle { plan.value = plan.value.copy(judgementPendingRunIds = emptyList()) }

        composeRule.onNodeWithText("판정 중").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_judgement_pending").assertDoesNotExist()
        composeRule
            .onNodeWithTag("stage_start_run")
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(2, starts) }
    }

    @Test
    fun needsOnboardingShowsOnlySuppliedLockedContent() {
        assertLocked(StageReadiness.NEEDS_ONBOARDING)
    }

    @Test
    fun needsFirstAssessmentShowsOnlySuppliedLockedContent() {
        assertLocked(StageReadiness.NEEDS_FIRST_ASSESSMENT)
    }

    @Test
    fun needsLadderSelectionShowsOnlySuppliedLockedContent() {
        assertLocked(StageReadiness.NEEDS_LADDER_SELECTION)
    }

    private fun assertLocked(readiness: StageReadiness) {
        var starts = 0
        val lockedText = "주입한 잠금 내용: ${readiness.name}"
        show(
            plan = TodayRunPlan(version = 1L, readiness = readiness, judgementPendingRunIds = listOf(Id(UUID(0, 2)))),
            lockedContent = { Text(lockedText) },
            onStartRun = { starts++ },
        )

        composeRule.onNodeWithText(lockedText).assertIsDisplayed()
        composeRule.onAllNodesWithText(lockedText, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodes(hasText("", substring = true), useUnmergedTree = true).assertCountEquals(1)
        listOf(
            "stage_current_stage",
            "stage_axis",
            "stage_weekly_progress",
            "stage_next_kind",
            "stage_selection_goal",
            "stage_start_run",
            "stage_judgement_pending",
        ).forEach { composeRule.onNodeWithTag(it, useUnmergedTree = true).assertDoesNotExist() }
        listOf("이어 달리는 시간", "기록 유지", "기록 도전", "러닝 시작", "측정 시작", "0/3").forEach {
            composeRule.onAllNodesWithText(it, substring = true, useUnmergedTree = true).assertCountEquals(0)
        }
        composeRule.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(0)
        composeRule.runOnIdle { assertEquals(0, starts) }
        assertNoUnitText()
    }

    // 새 홈은 아래 안내를 화면 바닥에 붙여 두어 작은 높이에서도 바로 보인다. 홈을 창 밖에 두었다가 bringHomeIntoWindow로 들여와 안내 글이 처음에는 보이지 않게 한다.
    private val homeInWindow = mutableStateOf(false)

    @Composable
    private fun BelowWindow(content: @Composable () -> Unit) {
        Box(Modifier.height(HOME_HEIGHT).offset { IntOffset(0, if (homeInWindow.value) 0 else BELOW_WINDOW.roundToPx()) }) {
            content()
        }
    }

    private fun bringHomeIntoWindow() {
        composeRule.runOnIdle { homeInWindow.value = true }
    }

    // 홈 출발·회차 안내는 섬 노드를 눌러 연 단계 시트 안에 있다.
    private fun openSheet(nodeTag: String) {
        composeRule.onNodeWithTag(nodeTag).performClick()
        composeRule.waitForIdle()
    }

    private fun assertNoUnitText() {
        listOf("유닛", "unit").forEach {
            composeRule.onAllNodesWithText(it, substring = true, ignoreCase = true, useUnmergedTree = true).assertCountEquals(0)
        }
    }

    private fun show(
        plan: TodayRunPlan,
        lockedContent: @Composable () -> Unit = { Text("테스트 잠금 내용") },
        onStartRun: (Int?) -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(plan = plan, lockedContent = lockedContent, onStartRun = onStartRun)
            }
        }
    }

    private fun firstStagePlan(): TodayRunPlan {
        val plan = readyPlan()
        return plan.copy(
            currentStageNumber = 1,
            selectableStages = 1..1,
            maintenance = requireNotNull(plan.maintenance).copy(currentStageNumber = 1, selectedStageNumber = 1),
            challenge = ChallengeAvailability.Available(targetStage = 2, goal = challengeGoal, paceRange = paceRange),
        )
    }

    private fun readyPlan(completedRuns: Int = 0): TodayRunPlan {
        val kind = if (completedRuns == 2) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
        return TodayRunPlan(
            version = 1L,
            readiness = StageReadiness.READY,
            axis = Axis.DURATION,
            currentStageNumber = 5,
            ladderId = ladderId,
            weekStart = LocalDate.of(2026, 10, 19),
            weeklyFrequency = 3,
            completedRuns = completedRuns,
            nextSlotIndex = completedRuns + 1,
            defaultKind = kind,
            defaultSelection = RunSelection(kind = kind),
            selectableStages = 1..5,
            maintenance =
                ResolvedRunTarget(
                    kind = RunSlotKind.MAINTENANCE,
                    axis = Axis.DURATION,
                    targetDistanceMeters = null,
                    ladderId = ladderId,
                    currentStageNumber = 5,
                    selectedStageNumber = 5,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    goal = maintenanceGoal,
                    paceRange = paceRange,
                ),
            challenge = ChallengeAvailability.Available(targetStage = 6, goal = challengeGoal, paceRange = paceRange),
        )
    }

    private fun journeyPlan(
        kind: JourneyKind,
        fixedGoal: Goal,
        journeyGoal: Goal,
        currentGoal: Goal,
    ): TodayRunPlan {
        val plan = readyPlan()
        val axis = fixedGoal.axis
        val target = requireNotNull(plan.maintenance)
        return plan.copy(
            axis = axis,
            currentStageNumber = JOURNEY_CURRENT,
            selectableStages = 1..JOURNEY_CURRENT,
            journey =
                JourneySummary(
                    journeyId = Id(UUID(0, 9)),
                    journeyIndex = 2,
                    kind = kind,
                    fixedGoal = fixedGoal,
                    journeyGoal = journeyGoal,
                    intermediateGoal = false,
                    stageCount = JOURNEY_STAGES,
                ),
            maintenance =
                target.copy(
                    axis = axis,
                    currentStageNumber = JOURNEY_CURRENT,
                    selectedStageNumber = JOURNEY_CURRENT,
                    goal = currentGoal,
                ),
            lowerStageTargets = emptyMap(),
            challenge = ChallengeAvailability.Available(targetStage = JOURNEY_CURRENT + 1, goal = currentGoal, paceRange = paceRange),
            challengeTargets = emptyMap(),
        )
    }

    private companion object {
        const val JOURNEY_CURRENT = 3
        const val JOURNEY_STAGES = 17
        val THIRTY_MINUTES = Duration.ofMinutes(30).toMillis()

        // 어떤 기기 창보다 긴 여백
        val BELOW_WINDOW = 3_000.dp
        val HOME_HEIGHT = 480.dp
    }
}
