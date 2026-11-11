package com.learnrun.app.debug

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.learnrun.app.R
import com.learnrun.app.navigation.TopLevelDestination
import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.RecommendSample
import com.learnrun.feature.assessment.level.ReassessmentLevelScreen
import com.learnrun.feature.assessment.level.ReassessmentLevelUiState
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.assessment.result.AssessmentResultScreen
import com.learnrun.feature.assessment.result.AssessmentResultUiState
import com.learnrun.feature.stage.home.HomeProgress
import com.learnrun.feature.stage.home.StageHomeScreen
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import java.time.LocalDate
import java.util.UUID

// 003 측정과 004 홈.

internal fun assessmentGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_assessment,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_assessment_result,
                    figmaNodes = listOf("214:2"),
                    states =
                        listOf(
                            result("체감 고르기 전", AssessmentFixtures.JOURNEY_EXTEND_30MIN, exertion = null),
                            result("체감 3 고름", AssessmentFixtures.JOURNEY_EXTEND_30MIN, exertion = 3),
                            result("느리게 달림 · 10분", AssessmentFixtures.JOURNEY_HOLD_SLOW, exertion = null),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_ladder_recommend,
                    figmaNodes = listOf("215:2"),
                    states =
                        listOf(
                            recommend("첫 여정 · 늘리기", AssessmentFixtures.JOURNEY_EXTEND_30MIN, reassessment = false),
                            recommend("새 여정 · 줄이기", AssessmentFixtures.JOURNEY_REDUCE_10KM, reassessment = true),
                            recommend("첫 여정 · 버티기 중간 목표", AssessmentFixtures.JOURNEY_HOLD_INTERMEDIATE, reassessment = false),
                            // 002 목표 하나로 합치기(T179). 실제 004 규칙으로 푼 후보·직접 입력 범위·닿지 않음 경고.
                            journeyRecommend("줄이기 · 최종 목표 닿음", AssessmentFixtures.JOURNEY_REDUCE_10KM, FinalGoalCase.REACHABLE),
                            journeyRecommend(
                                "줄이기 · 최종 목표 못 닿음 (경고)",
                                AssessmentFixtures.JOURNEY_REDUCE_10KM,
                                FinalGoalCase.UNREACHABLE,
                            ),
                            journeyRecommend("줄이기 · 최종 목표 비움", AssessmentFixtures.JOURNEY_REDUCE_10KM, FinalGoalCase.EMPTY),
                            journeyRecommend("늘리기 · 최종 목표 닿음", AssessmentFixtures.JOURNEY_EXTEND_30MIN, FinalGoalCase.REACHABLE),
                            // +/− 조절기(T192). 가장 먼 거리는 0.5km 단위로 내려 시작한다.
                            journeyRecommend(
                                "늘리기 · 최종 목표 못 닿음 (경고)",
                                AssessmentFixtures.JOURNEY_EXTEND_30MIN,
                                FinalGoalCase.UNREACHABLE,
                            ),
                            journeyRecommend("늘리기 · 최종 목표 비움", AssessmentFixtures.JOURNEY_EXTEND_30MIN, FinalGoalCase.EMPTY),
                        ),
                ),
                // 시안 없음. 재측정이 지금 여정 1단계 이상일 때(003 T115).
                PrototypeScreen(
                    title = R.string.debug_screens_reassessment_level,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            screenState("7단계 수준") { modifier ->
                                ReassessmentLevelScreen(state = ReassessmentLevelUiState.Ready(7), onConfirm = {}, modifier = modifier)
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_assessment_invalid,
                    figmaNodes = listOf("217:2"),
                    states =
                        listOf(
                            invalid("달린 시간 부족", InvalidReason.SHORT_MOVING_TIME, InvalidTip.RUN_LONGER),
                            invalid("거리 부족", InvalidReason.SHORT_DISTANCE, InvalidTip.RUN_FARTHER),
                            invalid("GPS 약함", InvalidReason.POOR_GPS, InvalidTip.OPEN_SKY),
                            invalid("위치 권한 꺼짐", InvalidReason.PERMISSION_REVOKED, InvalidTip.ENABLE_PERMISSION),
                            invalid("3회 연속 · 강조", InvalidReason.SHORT_DISTANCE, InvalidTip.WALKING_IS_NOT_STOP, streak = 3),
                            invalid("첫 측정 아님", InvalidReason.POOR_GPS, InvalidTip.OPEN_SKY, firstMeasurement = false),
                        ),
                ),
            ),
    )

private fun result(
    name: String,
    sample: RecommendSample,
    exertion: Int?,
) = screenState(name) { modifier ->
    var state by remember {
        mutableStateOf(
            AssessmentResultUiState.Valid(
                sustainedMs = sample.sustainedMs,
                distanceMeters = sample.distanceMeters,
                comfortablePaceSecPerKm = sample.paceSecPerKm,
                selectedExertion = exertion,
                saving = false,
            ),
        )
    }
    AssessmentResultScreen(
        state = state,
        onExertionSelected = { state = state.copy(selectedExertion = it) },
        onNext = {},
        onRetry = {},
        onRetrySave = {},
        modifier = modifier,
    )
}

private fun recommend(
    name: String,
    sample: RecommendSample,
    reassessment: Boolean,
) = screenState(name) { modifier ->
    LadderRecommendScreen(
        state =
            LadderRecommendUiState.Ready(
                kind = sample.expected.kind,
                firstGoal = sample.expected.firstGoal,
                reason = sample.expected.reason,
                pace = sample.expected.pace,
                intermediateOptions = sample.expected.intermediateOptions,
                selectedIntermediate = sample.expected.defaultIntermediate,
                finalGoal = sample.expected.finalTarget ?: sample.expected.fixedValue,
                reassessment = reassessment,
                applyAxis = sample.expected.fixedValue.axis,
                applyGoal = sample.expected.finalTarget ?: sample.expected.fixedValue,
                choosing = false,
            ),
        onStart = {},
        modifier = modifier,
    )
}

private fun invalid(
    name: String,
    reason: InvalidReason,
    tip: InvalidTip,
    streak: Int = 1,
    firstMeasurement: Boolean = true,
) = screenState(name) { modifier ->
    AssessmentResultScreen(
        state =
            AssessmentResultUiState.Invalid(
                reason = reason,
                advice = InvalidAdvice(streak = streak, dominantReason = reason, emphasis = streak >= 3, tip = tip),
                firstMeasurement = firstMeasurement,
            ),
        onExertionSelected = {},
        onNext = {},
        onRetry = {},
        onRetrySave = {},
        modifier = modifier,
    )
}

internal fun homeGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_home,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_stage_home,
                    figmaNodes =
                        listOf(
                            "190:2",
                            "191:2",
                            "192:2",
                            "194:2",
                            "195:2",
                            "196:2",
                            "197:2",
                            "198:2",
                            "199:2",
                            "200:2",
                            "201:2",
                            "202:2",
                        ),
                    states =
                        listOf(
                            home("5단계 첫 화면 (190:2)", homePlan(stage = 5, completedRuns = 2), HomeProgress(1_240, 4), engagement = true),
                            home("전체 여정 (191:2)", homePlan(stage = 5, completedRuns = 2), HomeProgress(1_240, 4), clicks = listOf(BANNER)),
                            home("1단계 가입 직후 (192:2)", homePlan(stage = 1, completedRuns = 0), HomeProgress(10, 0)),
                            home(
                                "이번 주 목표 달성 (194:2)",
                                homePlan(stage = 6, completedRuns = 3),
                                // 012는 목표를 채운 순간 연속을 늘린다(FR-007). 위 줄과 카드 모두 5주다.
                                HomeProgress(1_260, 5),
                                flags = mapOf(5 to 2, 6 to 1),
                                engagement = true,
                            ),
                            home(
                                "새 지형 숲 7단계 (195:2)",
                                homePlan(stage = 7, completedRuns = 2),
                                HomeProgress(1_340, 5),
                                flags =
                                    mapOf(
                                        6 to 1,
                                        7 to 1,
                                    ),
                            ),
                            home(
                                "설산 23단계 (196:2)",
                                homePlan(stage = 23, completedRuns = 1),
                                HomeProgress(1_960, 22),
                                flags = mapOf(23 to 1),
                            ),
                            home(
                                "우주 30단계 최고 단계 (197:2)",
                                homePlan(stage = 30, completedRuns = 1, maxStage = true),
                                HomeProgress(2_240, 29),
                                flags = mapOf(30 to 1),
                            ),
                            home(
                                "단계 시트 현재 (198:2)",
                                homePlan(stage = 5, completedRuns = 2),
                                HomeProgress(1_240, 4),
                                clicks = listOf("stage_node_current"),
                            ),
                            home(
                                "단계 시트 기록 도전 (199:2)",
                                homePlan(stage = 5, completedRuns = 2),
                                HomeProgress(1_240, 4),
                                clicks = listOf("stage_node_next"),
                            ),
                            home(
                                "단계 시트 지난 단계 (200:2)",
                                homePlan(stage = 5, completedRuns = 2),
                                HomeProgress(1_240, 4),
                                clicks = listOf("stage_node_previous"),
                            ),
                            home(
                                "잠긴 7단계 안내 (201:2)",
                                homePlan(stage = 5, completedRuns = 2),
                                HomeProgress(1_240, 4),
                                clicks = listOf(BANNER, "stage_journey_node_7"),
                            ),
                            home("오프라인 배너 (202:2)", homePlan(stage = 5, completedRuns = 2), HomeProgress(1_240, 4), offline = 1),
                            home(
                                "판정 중",
                                homePlan(stage = 5, completedRuns = 2).copy(judgementPendingRunIds = listOf(previewId(PENDING_RUN))),
                                HomeProgress(1_240, 4),
                                clicks = listOf("stage_node_current"),
                            ),
                            home(
                                "낮은 단계 제안",
                                homePlan(stage = 8, completedRuns = 1).copy(lowerStageSuggestion = true),
                                HomeProgress(1_400, 6),
                            ),
                        ),
                ),
                // 시안 없음. 여정 마지막 단계를 깬 뒤 다음 목표 정하기(004 FR-039, 002 T180).
                PrototypeScreen(
                    title = R.string.debug_screens_next_goal,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            nextGoal("줄이기 끝 · 목표를 이뤘어요", JourneyKind.REDUCE, CLEARED_REDUCE_10KM, FinalGoalCase.EMPTY),
                            nextGoal("늘리기 끝 · 목표를 이뤘어요", JourneyKind.EXTEND, CLEARED_EXTEND_30MIN, FinalGoalCase.EMPTY),
                            nextGoal("줄이기 끝 · 넣은 최종 목표 못 닿음 (경고)", JourneyKind.REDUCE, CLEARED_REDUCE_10KM, FinalGoalCase.UNREACHABLE),
                        ),
                ),
            ),
    )

private const val BANNER = "stage_home_banner"

/**
 * 홈 상태 하나. [clicks]가 있으면 그 testTag를 차례로 눌러 시트·지도·안내를 연 모습을 보인다.
 * 열린 시트·지도·안내는 앱처럼 하단 메뉴를 가리므로 그 상태에서는 메뉴를 붙이지 않는다.
 * [engagement]면 앱처럼 위 줄과 이번 주 목표 달성 카드를 012 화면으로 그린다.
 */
private fun home(
    name: String,
    plan: TodayRunPlan,
    progress: HomeProgress,
    flags: Map<Int, Int> = emptyMap(),
    offline: Int? = null,
    clicks: List<String> = emptyList(),
    engagement: Boolean = false,
) = screenState(name, tab = TopLevelDestination.STAGE.takeIf { clicks.isEmpty() }) { modifier ->
    val completed = plan.completedRuns ?: 0
    val frequency = plan.weeklyFrequency ?: 0
    StageHomeScreen(
        plan = plan,
        lockedContent = {},
        onStartRun = {},
        modifier = modifier,
        progress = progress,
        weekFlags = flags,
        offlinePendingUploads = offline,
        topBarContent = if (engagement) ({ HomeEngagementTop(progress.xp, progress.streakWeeks) }) else null,
        bottomCardContent =
            if (engagement && frequency > 0 && completed >= frequency) {
                { WeeklyGoalCardSample(progress.streakWeeks, completed, frequency) }
            } else {
                null
            },
    )
    if (clicks.isNotEmpty()) ClickTagsInOrder(clicks)
}

/** 화면이 뜬 뒤 [tags] 노드의 클릭 동작을 차례로 부른다. 앞 클릭으로 새로 생긴 화면이 자리 잡도록 사이에 몇 프레임 쉰다. */
@Composable
private fun ClickTagsInOrder(tags: List<String>) {
    val view = LocalView.current
    LaunchedEffect(tags) {
        tags.forEach { tag ->
            repeat(FRAMES_BETWEEN_CLICKS) { withFrameNanos { } }
            val owner = (view as? ViewRootForTest)?.semanticsOwner ?: return@LaunchedEffect
            owner
                .getAllSemanticsNodes(mergingEnabled = false)
                .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
                ?.config
                ?.getOrNull(SemanticsActions.OnClick)
                ?.action
                ?.invoke()
        }
    }
}

private const val FRAMES_BETWEEN_CLICKS = 3

private const val LADDER = 1
private const val PENDING_RUN = 2

private fun previewId(n: Int) = Id(UUID.fromString("00400000-0000-4000-8000-%012d".format(n)))

/**
 * 시간 축 홈 계획. 단계 n의 유지 목표는 10 + 2n분이다. 이번 주 2회를 마쳤고 최고 단계가 아니면 기록 도전을 추천한다.
 * 004 StageHomeScreen 미리보기와 같은 규칙이다.
 */
private fun homePlan(
    stage: Int,
    completedRuns: Int,
    maxStage: Boolean = false,
): TodayRunPlan {
    val kind = if (completedRuns == 2 && !maxStage) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
    // 7'35"~8'05": 시안 요약 줄의 페이스 7'50"이 가운데 값이다.
    val pace = PaceRange(fastSecPerKm = 455.0, slowSecPerKm = 485.0)
    val goal = { minutes: Long -> Goal(axis = Axis.DURATION, durationMs = minutes * 60_000) }
    val target = { number: Int ->
        ResolvedRunTarget(
            kind = RunSlotKind.MAINTENANCE,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = previewId(LADDER),
            currentStageNumber = stage,
            selectedStageNumber = number,
            challengeStageNumber = null,
            challengeGoal = null,
            goal = goal(10L + 2 * number),
            paceRange = pace,
        )
    }
    return TodayRunPlan(
        version = 1L,
        readiness = StageReadiness.READY,
        axis = Axis.DURATION,
        currentStageNumber = stage,
        ladderId = previewId(LADDER),
        weekStart = LocalDate.of(2026, 10, 19),
        weeklyFrequency = 3,
        completedRuns = completedRuns,
        nextSlotIndex = completedRuns + 1,
        defaultKind = kind,
        defaultSelection = RunSelection(kind = kind),
        selectableStages = 1..stage,
        maintenance = target(stage),
        lowerStageTargets = (1 until stage).associateWith(target),
        challenge =
            if (maxStage) {
                ChallengeAvailability.AwaitingNextGoal(longBreak = false)
            } else {
                ChallengeAvailability.Available(targetStage = stage + 1, goal = goal(12L + 2 * stage), paceRange = pace)
            },
        // 홈에서 고를 수 있는 위 단계 기록 도전(004 FR-019). 최고 단계면 없다.
        challengeTargets =
            if (maxStage) {
                emptyMap()
            } else {
                (stage + 1..LAST_HOME_STAGE).associateWith { number ->
                    target(number).copy(
                        kind = RunSlotKind.CHALLENGE,
                        selectedStageNumber = stage,
                        challengeStageNumber = number,
                        challengeGoal = goal(10L + 2 * number),
                    )
                }
            },
    )
}

private const val LAST_HOME_STAGE = 30
