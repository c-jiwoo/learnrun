package com.learnrun.feature.stage.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.diorama.StageIslandRole
import com.learnrun.core.designsystem.component.diorama.StageIslands
import com.learnrun.core.designsystem.component.diorama.StageIslandsDefaults
import com.learnrun.core.designsystem.component.diorama.WeekFlags
import com.learnrun.core.designsystem.component.diorama.ZoneSky
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.runKindText
import com.learnrun.feature.stage.stageAxisText
import com.learnrun.feature.stage.stageGoalText
import java.time.LocalDate
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.learnrun.core.designsystem.R as DesignR

@Composable
fun StageHomeRoute(
    viewModel: StageHomeViewModel,
    lockedContent: @Composable () -> Unit,
    onStartRun: () -> Unit,
    modifier: Modifier = Modifier,
    reselectionContent: @Composable (() -> Unit)? = null,
    isHomeVisible: Boolean = true,
) {
    val plan by viewModel.plan.collectAsStateWithLifecycle()
    val current = plan
    if (current == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val description = stringResource(R.string.stage_loading)
            CircularProgressIndicator(
                modifier = Modifier.testTag("stage_loading").semantics { contentDescription = description },
                color = LearnRunTheme.colors.primaryText,
            )
        }
    } else {
        StageHomeScreen(
            current,
            lockedContent,
            onStartRun,
            modifier,
            reselectionContent,
            isHomeVisible = isHomeVisible,
            onLowerStageSuggestionShown = { viewModel.onLowerStageSuggestionShown(it) },
        )
    }
}

/**
 * 디오라마 홈. 위에 현재 단계 배너, 가운데 지금 단계 섬과 이웃 섬, 아래에 다음 달리기 카드와 시작 버튼을 둔다.
 * 섬은 남는 높이를 채우고, 화면이 작으면 최소 높이만 남긴 채 전체를 스크롤한다.
 */
@Composable
fun StageHomeScreen(
    plan: TodayRunPlan,
    lockedContent: @Composable () -> Unit,
    onStartRun: () -> Unit,
    modifier: Modifier = Modifier,
    reselectionContent: @Composable (() -> Unit)? = null,
    isHomeVisible: Boolean = true,
    onLowerStageSuggestionShown: suspend (TodayRunPlan) -> Unit = {},
) {
    if (plan.readiness != StageReadiness.READY) {
        lockedContent()
        return
    }

    val spacing = LearnRunTheme.spacing
    ZoneSky(stage = requireNotNull(plan.currentStageNumber), modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val viewport = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity
            HomeLayout(
                viewportHeight = viewport,
                verticalPadding = spacing.section,
                gap = spacing.section,
                minIslandsHeight = StageIslandsDefaults.MinHeight,
                modifier =
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.screenHorizontal, vertical = spacing.section),
                top = { CurrentStageBanner(plan) },
                islands = { HomeIslands(plan) },
                bottom = {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.section)) {
                        if (isHomeVisible) {
                            LowerStageSuggestion(plan, onLowerStageSuggestionShown)
                        }
                        NextRunCard(plan)
                        if (plan.reselectionRequired) reselectionContent?.invoke()
                        LearnRunKeycapButton(
                            text = stringResource(R.string.stage_start_run),
                            onClick = onStartRun,
                            modifier = Modifier.testTag("stage_start_run"),
                            leadingIcon = DesignR.drawable.ic_lucide_play,
                        )
                    }
                },
            )
        }
    }
}

/**
 * 배너 · 섬 · 아래 내용을 세로로 쌓는다. 섬은 화면 높이에서 배너와 아래 내용을 뺀 만큼을 차지하되
 * [minIslandsHeight]보다 작아지지 않는다. 그만큼 넘치면 바깥 스크롤로 내려 본다.
 */
@Composable
private fun HomeLayout(
    viewportHeight: Int,
    verticalPadding: Dp,
    gap: Dp,
    minIslandsHeight: Dp,
    modifier: Modifier,
    top: @Composable () -> Unit,
    islands: @Composable () -> Unit,
    bottom: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(top, islands, bottom),
        modifier = modifier,
    ) { (topMeasurables, islandMeasurables, bottomMeasurables), constraints ->
        val width = constraints.maxWidth
        val child = Constraints(maxWidth = width)
        val topPlaceables = topMeasurables.map { it.measure(child) }
        val bottomPlaceables = bottomMeasurables.map { it.measure(child) }
        val gapPx = gap.roundToPx()
        val topHeight = topPlaceables.sumOf { it.height }
        val bottomHeight = bottomPlaceables.sumOf { it.height }
        val minIslands = minIslandsHeight.roundToPx()
        val islandsHeight =
            if (viewportHeight == Constraints.Infinity) {
                minIslands
            } else {
                val available = viewportHeight - verticalPadding.roundToPx() * 2
                max(minIslands, available - topHeight - bottomHeight - gapPx * 2)
            }
        val islandPlaceables = islandMeasurables.map { it.measure(Constraints.fixed(width, islandsHeight)) }
        val height = topHeight + gapPx + islandsHeight + gapPx + bottomHeight
        layout(width, height) {
            var y = 0
            topPlaceables.forEach {
                it.place(0, y)
                y += it.height
            }
            y += gapPx
            islandPlaceables.forEach { it.place(0, y) }
            y += islandsHeight + gapPx
            bottomPlaceables.forEach {
                it.place(0, y)
                y += it.height
            }
        }
    }
}

/** 현재 단계 배너: 단계 · 축별 목표 · 페이스, 그 아래 이번 주 깃발과 진행 횟수. */
@Composable
private fun CurrentStageBanner(plan: TodayRunPlan) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val target = requireNotNull(plan.maintenance)
    val time = LocalTimeFormatter.current
    LearnRunCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = spacing.xl, vertical = spacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            BannerStat(
                label = stringResource(R.string.stage_home_banner_stage),
                value = stringResource(R.string.stage_home_stage_number, requireNotNull(plan.currentStageNumber)),
            )
            BannerStat(
                label = stageAxisText(requireNotNull(plan.axis)),
                value = stageGoalText(target.goal),
                labelModifier = Modifier.testTag("stage_axis"),
                valueModifier = Modifier.testTag("stage_current_goal"),
            )
            BannerStat(
                label = stringResource(R.string.stage_home_banner_pace),
                value =
                    stringResource(
                        R.string.stage_home_pace_range,
                        time.pace(target.paceRange.fastSecPerKm),
                        time.pace(target.paceRange.slowSecPerKm),
                    ),
                valueColor = colors.primaryText,
            )
        }
        val completed = requireNotNull(plan.completedRuns)
        val frequency = requireNotNull(plan.weeklyFrequency)
        val progressDescription = stringResource(R.string.stage_weekly_progress_description, completed, frequency)
        Row(
            modifier = Modifier.padding(top = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WeekFlags(total = frequency, done = min(completed, frequency))
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(
                    text = stringResource(R.string.stage_weekly_progress, completed, frequency),
                    color = colors.textPrimary,
                    style = LearnRunTheme.typography.label,
                    modifier = Modifier.testTag("stage_weekly_progress").semantics { contentDescription = progressDescription },
                )
                if (plan.judgementPendingRunIds.isNotEmpty()) {
                    LearnRunTag(
                        text = stringResource(R.string.stage_judgement_pending),
                        tone = LearnRunTagTone.WARNING,
                        modifier = Modifier.testTag("stage_judgement_pending").semantics(mergeDescendants = true) {},
                    )
                }
            }
        }
    }
}

@Composable
private fun BannerStat(
    label: String,
    value: String,
    labelModifier: Modifier = Modifier,
    valueModifier: Modifier = Modifier,
    valueColor: Color = LearnRunTheme.colors.textPrimary,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        Text(text = label, color = LearnRunTheme.colors.textSecondary, style = LearnRunTheme.typography.caption, modifier = labelModifier)
        Text(text = value, color = valueColor, style = LearnRunTheme.typography.numberMedium, modifier = valueModifier)
    }
}

/** 지난 단계 · 지금 단계 · 다음 도전 단계 섬. 최고 단계면 다음 섬을 만들지 않는다. */
@Composable
private fun HomeIslands(plan: TodayRunPlan) {
    val stage = requireNotNull(plan.currentStageNumber)
    val challenge = plan.challenge as? ChallengeAvailability.Available
    val recommended =
        if (nextRunKind(plan) == RunSlotKind.CHALLENGE && challenge != null) StageIslandRole.NEXT else StageIslandRole.CURRENT
    val zones = LearnRunTheme.zones
    val zone = zones.forStage(stage)
    StageIslands(
        currentStage = stage,
        modifier = Modifier.fillMaxSize(),
        showNext = challenge != null,
        recommended = recommended,
        recommendedLabel = stringResource(R.string.stage_home_island_pick),
        contentDescription = stringResource(R.string.stage_home_islands_description, zone.name, stage),
    ) { role, number ->
        val title =
            when {
                role == StageIslandRole.CURRENT -> stringResource(R.string.stage_current_stage, number)
                zones.forStage(number) != zone -> stringResource(R.string.stage_home_island_zone_stage, zones.forStage(number).name, number)
                else -> stringResource(R.string.stage_home_stage_number, number)
            }
        val detail =
            when (role) {
                StageIslandRole.CURRENT -> stageGoalText(requireNotNull(plan.maintenance).goal)
                StageIslandRole.NEXT -> challenge?.let { stringResource(R.string.stage_home_island_challenge, stageGoalText(it.goal)) }
                StageIslandRole.PREVIOUS -> plan.lowerStageTargets[number]?.let { stageGoalText(it.goal) }
            }
        Text(
            text = title,
            style = LearnRunTheme.typography.labelSmall,
            modifier =
                if (role == StageIslandRole.CURRENT) {
                    Modifier.testTag("stage_current_stage").semantics { heading() }
                } else {
                    Modifier
                },
        )
        if (detail != null) Text(text = detail, style = LearnRunTheme.typography.micro)
    }
}

@Composable
private fun LowerStageSuggestion(
    plan: TodayRunPlan,
    onShown: suspend (TodayRunPlan) -> Unit,
) {
    // 저장 후 Room의 제안 플래그가 꺼져도 이번 방문에서는 읽을 수 있게 남긴다.
    // 사다리 id는 계정별이며, 주·현재 단계가 바뀌면 이전 안내를 버린다.
    key(plan.ladderId, plan.currentStageNumber, plan.weekStart) {
        var displayedPlan by remember { mutableStateOf(plan.takeIf { it.lowerStageSuggestion }) }
        LaunchedEffect(plan.lowerStageSuggestion) {
            if (displayedPlan == null && plan.lowerStageSuggestion) displayedPlan = plan
        }
        val displayed = displayedPlan
        if (displayed != null) {
            var textVisible by remember { mutableStateOf(false) }
            var attempted by remember { mutableStateOf(false) }
            val latestOnShown by rememberUpdatedState(onShown)
            val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow
                .collectAsStateWithLifecycle()
            LearnRunCard(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.stage_lower_suggestion),
                    color = LearnRunTheme.colors.textPrimary,
                    style = LearnRunTheme.typography.body,
                    modifier =
                        Modifier.testTag("stage_lower_suggestion").onGloballyPositioned { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            textVisible =
                                bounds.width.roundToInt() >= coordinates.size.width && bounds.height.roundToInt() >= coordinates.size.height
                        },
                )
            }
            LaunchedEffect(textVisible, lifecycleState) {
                if (textVisible && lifecycleState == Lifecycle.State.RESUMED && !attempted) {
                    // 배치만 된 화면이나 화면 전환 중인 홈을 표시 완료로 기록하지 않는다.
                    withFrameNanos { }
                    attempted = true
                    latestOnShown(displayed)
                }
            }
        }
    }
}

/** 최고 단계에서 기본 회차가 도전이면 가상의 다음 목표 대신 기록 유지로 보여 준다. */
private fun nextRunKind(plan: TodayRunPlan): RunSlotKind =
    if (plan.defaultKind == RunSlotKind.CHALLENGE && plan.challenge == ChallengeAvailability.MaxStageReached) {
        RunSlotKind.MAINTENANCE
    } else {
        requireNotNull(plan.defaultKind)
    }

/** 다음 달리기 카드: 회차 종류 태그, 목표, 최고 단계 안내. */
@Composable
private fun NextRunCard(plan: TodayRunPlan) {
    val challenge = plan.challenge
    val kind = nextRunKind(plan)
    val goal =
        if (kind == RunSlotKind.CHALLENGE) {
            requireNotNull(challenge as? ChallengeAvailability.Available).goal
        } else {
            requireNotNull(plan.maintenance).goal
        }
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    LearnRunCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
            LearnRunTag(
                text = runKindText(kind),
                showDot = true,
                modifier = Modifier.testTag("stage_next_kind").semantics(mergeDescendants = true) {},
            )
            Text(
                stringResource(R.string.stage_next_run),
                color = colors.textSecondary,
                style = typography.labelSmall,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs).semantics { heading() },
            )
            Text(
                stageGoalText(goal),
                color = colors.textPrimary,
                style = typography.headline,
                modifier = Modifier.testTag("stage_next_goal"),
            )
            if (challenge == ChallengeAvailability.MaxStageReached) {
                Text(stringResource(R.string.stage_max_reached), color = colors.textStrong, style = typography.bodySmall)
            }
        }
    }
}

// ---- 미리보기 ----

private val previewLadder = Id(UUID.fromString("00400000-0000-4000-8000-000000000001"))

private fun previewPlan(
    stage: Int,
    completedRuns: Int,
    maxStage: Boolean = false,
): TodayRunPlan {
    val kind = if (completedRuns == 2 && !maxStage) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
    val pace = PaceRange(fastSecPerKm = 345.0, slowSecPerKm = 375.0)
    val goal = { minutes: Long -> Goal(axis = Axis.DURATION, durationMs = minutes * 60_000) }
    val target = { number: Int ->
        ResolvedRunTarget(
            kind = RunSlotKind.MAINTENANCE,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = previewLadder,
            currentStageNumber = stage,
            selectedStageNumber = number,
            challengeStageNumber = null,
            challengeGoal = null,
            goal = goal(10L + 2 * number),
            paceRange = pace,
            intervalStyle = null,
        )
    }
    return TodayRunPlan(
        version = 1L,
        readiness = StageReadiness.READY,
        axis = Axis.DURATION,
        currentStageNumber = stage,
        ladderId = previewLadder,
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
                ChallengeAvailability.MaxStageReached
            } else {
                ChallengeAvailability.Available(targetStage = stage + 1, goal = goal(12L + 2 * stage), paceRange = pace)
            },
    )
}

@Preview(name = "강변 5단계 · 기록 유지", widthDp = 390, heightDp = 780)
@Composable
private fun StageHomeMaintenancePreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 5, completedRuns = 0), lockedContent = {}, onStartRun = {})
    }
}

@Preview(name = "숲 7단계 · 기록 도전 추천", widthDp = 390, heightDp = 780)
@Composable
private fun StageHomeChallengePreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 7, completedRuns = 2), lockedContent = {}, onStartRun = {})
    }
}

@Preview(name = "우주 30단계 · 최고 단계", widthDp = 390, heightDp = 780)
@Composable
private fun StageHomeMaxStagePreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 30, completedRuns = 1, maxStage = true), lockedContent = {}, onStartRun = {})
    }
}
