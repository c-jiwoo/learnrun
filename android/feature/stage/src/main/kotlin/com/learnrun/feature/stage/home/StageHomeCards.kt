package com.learnrun.feature.stage.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunInsetTile
import com.learnrun.core.designsystem.component.LearnRunNoticeBanner
import com.learnrun.core.designsystem.component.LearnRunProgressBar
import com.learnrun.core.designsystem.component.LearnRunSmallRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTextKeyRow
import com.learnrun.core.designsystem.component.diorama.WeekFlags
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.format.copulaEnding
import com.learnrun.core.designsystem.format.subjectParticle
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.distanceText
import com.learnrun.feature.stage.durationText
import com.learnrun.feature.stage.stageGoalText
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

/** 홈 아래 안내 카드 종류. 한 번에 하나만, 이 순서로 앞선 것을 띄운다. */
internal enum class HomeCardKind {
    /** 이번 주 목표 횟수를 채웠다. */
    WEEK_DONE,

    /** 여정 마지막 단계를 깨 다음 목표를 기다린다(FR-039). */
    NEXT_GOAL,

    /** 지형이 바뀐 첫 단계에 들어왔다. */
    NEW_ZONE,

    /** 설산 지형에서 꼭대기(정상) 단계를 앞두고 있다. */
    SUMMIT,
}

private const val SUMMIT_ZONE = 7

internal fun homeCardKind(plan: TodayRunPlan): HomeCardKind? {
    val current = plan.current()
    val completed = requireNotNull(plan.completedRuns)
    val frequency = requireNotNull(plan.weeklyFrequency)
    return when {
        // 다음 목표를 정해야 새 여정이 열리므로 이번 주 목표 달성보다 먼저 안내한다.
        plan.maxReached() -> HomeCardKind.NEXT_GOAL

        completed >= frequency -> HomeCardKind.WEEK_DONE

        current > 1 && current == zoneFirstStage(zoneOf(current)) && plan.nextStageStep() != null -> HomeCardKind.NEW_ZONE

        zoneOf(
            current,
        ) == SUMMIT_ZONE && current < zoneLastStage(SUMMIT_ZONE) && zoneLastStage(SUMMIT_ZONE) <= plan.stageCount() -> HomeCardKind.SUMMIT

        else -> null
    }
}

/** 상황별 안내 카드: 위에 상태 알약과 접기, 제목·설명, 아래에 이번 주 깃발·지형 엠블럼·이어서 할 일 중 하나. */
@Composable
internal fun HomeStatusCard(
    kind: HomeCardKind,
    plan: TodayRunPlan,
    progress: HomeProgress,
    onMinimize: () -> Unit,
    onPickStage: (Int) -> Unit,
    onSetNextGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val zones = LearnRunTheme.zones
    val current = plan.current()
    val zone = zoneOf(current)
    val zoneName = zones.forStage(current).name
    val completed = requireNotNull(plan.completedRuns)
    val frequency = requireNotNull(plan.weeklyFrequency)
    val goal = plan.goalText(requireNotNull(plan.maintenance).goal)
    val (cap, tone) =
        when (kind) {
            HomeCardKind.WEEK_DONE -> {
                stringResource(R.string.stage_home_card_week_done_cap, completed, frequency) to
                    LearnRunStatusPillTone.ORANGE
            }

            HomeCardKind.NEXT_GOAL -> {
                stringResource(R.string.stage_home_card_top_cap, zoneName, current, goal) to LearnRunStatusPillTone.VIOLET
            }

            HomeCardKind.NEW_ZONE -> {
                val first = zoneFirstStage(zone)
                val last = min(zoneLastStage(zone), plan.stageCount())
                stringResource(
                    R.string.stage_home_card_zone_cap,
                    first,
                    last,
                    plan.goalRangeText(plan.goalFor(first), plan.goalFor(last)),
                ) to
                    LearnRunStatusPillTone.GREEN
            }

            HomeCardKind.SUMMIT -> {
                stringResource(R.string.stage_home_card_summit_cap, zoneName, zoneFirstStage(zone), zoneLastStage(zone)) to
                    LearnRunStatusPillTone.BLUE
            }
        }
    val title =
        when (kind) {
            HomeCardKind.WEEK_DONE -> stringResource(R.string.stage_home_card_week_done_title)
            HomeCardKind.NEXT_GOAL -> stringResource(R.string.stage_home_card_top_title)
            HomeCardKind.NEW_ZONE -> stringResource(R.string.stage_home_card_zone_title, zoneName)
            HomeCardKind.SUMMIT -> stringResource(R.string.stage_home_card_summit_title, zoneName, zoneLastStage(zone) - current)
        }
    val body =
        when (kind) {
            HomeCardKind.WEEK_DONE -> {
                stringResource(R.string.stage_home_card_week_done_body, progress.streakWeeks + 1)
            }

            HomeCardKind.NEXT_GOAL -> {
                stringResource(
                    if (plan.nextGoalOnChallengeTurn()) R.string.stage_next_goal_challenge_turn else R.string.stage_home_card_top_body,
                )
            }

            HomeCardKind.NEW_ZONE -> {
                val nextZone = zones.all[min(zone + 1, zones.all.lastIndex)].name
                // homeCardKind가 다음 단계가 있을 때만 NEW_ZONE을 고른다.
                val step = requireNotNull(plan.nextStageStep())
                stringResource(
                    R.string.stage_home_card_zone_body,
                    zoneName,
                    STAGES_PER_ZONE,
                    nextZone + copulaEnding(nextZone),
                    stageGoalText(step.amount),
                    stringResource(if (step.shrinks) R.string.stage_home_card_zone_shrink else R.string.stage_home_card_zone_grow),
                )
            }

            HomeCardKind.SUMMIT -> {
                val top = zoneLastStage(zone)
                val topGoal = plan.goalText(plan.goalFor(top))
                stringResource(R.string.stage_home_card_summit_body, top, topGoal + subjectParticle(topGoal))
            }
        }
    LearnRunCard(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = false) {},
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.section),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                LearnRunStatusPill(cap, tone = tone)
            }
            LearnRunSmallRoundIconButton(
                icon = DesignR.drawable.ic_lucide_minus,
                contentDescription = stringResource(R.string.stage_home_card_minimize),
                onClick = onMinimize,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
        Text(
            title,
            color = colors.textPrimary,
            style = LearnRunTheme.typography.headline,
            modifier = Modifier.padding(top = spacing.xs).semantics { heading() },
        )
        Text(body, color = colors.textStrong, style = LearnRunTheme.typography.bodySmall, modifier = Modifier.padding(top = spacing.xs))
        when (kind) {
            HomeCardKind.WEEK_DONE -> {
                val done = min(completed, frequency)
                val note = stringResource(R.string.stage_home_card_week_done_flags, done)
                Row(
                    modifier = Modifier.padding(top = spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WeekFlags(total = frequency, done = done)
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        Text(
                            stringResource(R.string.stage_home_card_week, completed, frequency),
                            color = colors.textPrimary,
                            style = LearnRunTheme.typography.numberSmall,
                        )
                        Text(note, color = colors.textSecondary, style = LearnRunTheme.typography.caption)
                    }
                }
            }

            HomeCardKind.NEW_ZONE -> {
                ZoneSteps(zone, Modifier.padding(top = spacing.sm))
            }

            HomeCardKind.NEXT_GOAL -> {
                LearnRunTextKeyRow(
                    labels =
                        listOf(
                            stringResource(R.string.stage_set_next_goal),
                            stringResource(R.string.stage_home_card_top_keep),
                        ),
                    primaryIndex = 0,
                    onClick = { index ->
                        when (index) {
                            0 -> onSetNextGoal()
                            else -> onPickStage(current)
                        }
                    },
                    keyModifier = { index -> Modifier.testTag(if (index == 0) "stage_home_next_goal" else "stage_home_keep_current") },
                    modifier = Modifier.padding(top = spacing.md),
                )
            }

            HomeCardKind.SUMMIT -> {
                Unit
            }
        }
    }
}

/** 지난 지형 · 지금 지형 · 다음 지형 엠블럼. 이름표는 지형 이름만 두고 지금 지형은 크기와 색으로 구분한다(2026-11-16). */
@Composable
private fun ZoneSteps(
    zone: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val zones = LearnRunTheme.zones.all
    val items =
        listOfNotNull(
            (zone - 1).takeIf { it >= 0 }?.let { Triple(it, zones[it].name, false) },
            Triple(zone, zones[zone].name, true),
            (zone + 1).takeIf { it <= zones.lastIndex }?.let { Triple(it, zones[it].name, false) },
        )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, (z, label, now) ->
            Column(
                modifier = Modifier.width(LearnRunTheme.sizes.choiceTile),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
            ) {
                ZoneEmblem(
                    zone = z,
                    size = if (now) LearnRunTheme.sizes.iconTile else LearnRunTheme.sizes.iconKey,
                    lip = now,
                    dim = z > zone,
                )
                Text(
                    label,
                    color =
                        when {
                            now -> colors.primaryText
                            z > zone -> colors.textDisabled
                            else -> colors.textStrong
                        },
                    style = if (now) LearnRunTheme.typography.micro else LearnRunTheme.typography.caption,
                    maxLines = 1,
                )
            }
            if (index < items.lastIndex) {
                Icon(
                    painterResource(DesignR.drawable.ic_lucide_chevron_right),
                    contentDescription = null,
                    tint = colors.textDisabled,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
            }
        }
    }
}

/** 오프라인 배너. 연결이 끊긴 동안 요약 카드 바로 아래에 둔다(001 FR-019). */
@Composable
internal fun OfflineBanner(
    pending: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunNoticeBanner(
        icon = DesignR.drawable.ic_lucide_wifi_off,
        title = stringResource(R.string.stage_home_offline_title),
        // 올릴 기록이 있으면 개수와 올리는 때를 한 줄로 쓴다(2026-11-16).
        body =
            if (pending > 0) {
                stringResource(R.string.stage_home_offline_pending, pending)
            } else {
                stringResource(R.string.stage_home_offline_body)
            },
        dismissDescription = stringResource(R.string.stage_home_card_close),
        onDismiss = onDismiss,
        modifier = modifier,
    )
}

@Composable
internal fun LowerStageSuggestion(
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

/**
 * 계획에 목표가 없어 기록 도전을 고를 수 없는 위 단계 안내(최고 단계 너머 등). 그 단계 번호와 잠김 표시만 보인다.
 * 목표가 있는 잠긴 단계는 시트가 그 단계 기록 도전으로 보여 준다(FR-019).
 */
@Composable
internal fun ColumnScope.LockedStageBody(
    plan: TodayRunPlan,
    stage: Int,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.stage_home_stage_number, stage),
            color = colors.textPrimary,
            style = LearnRunTheme.typography.headline,
            modifier = Modifier.semantics { heading() },
        )
        LearnRunStatusPill(
            stringResource(R.string.stage_home_locked_badge),
            tone = LearnRunStatusPillTone.GRAY,
            leadingIcon = DesignR.drawable.ic_lucide_lock,
        )
    }
    Text(
        if (plan.maxReached()) stringResource(R.string.stage_max_reached) else stringResource(R.string.stage_home_locked_unavailable),
        color = colors.textPrimary,
        style = LearnRunTheme.typography.body,
        modifier = Modifier.padding(top = spacing.md),
    )
}

/**
 * 홈 아래 안내 자리의 내 목표 카드(FR-004, 2026-11-17). 여정 목표, 단계 수로 채운 진행 막대,
 * 지금 단계 목표·목표까지 남은 양·남은 단계를 보인다. 오른쪽 위 키로 접으면 머리 줄만 남고 같은 키로 다시 편다.
 * 접어도 카드가 남아 따로 복원 아이콘을 두지 않는다(S15P31E104-653).
 *
 * [onArrivalHeights]는 접었을 때와 폈을 때 다 끝난 카드 높이(px)다. 접기·펴기 애니메이션 중 높이 대신 이 값으로
 * 섬 띠를 정해 다른 안내 카드처럼 섬이 카드와 함께 움직인다(S15P31E104-663).
 */
@Composable
internal fun JourneyGoalCard(
    progress: JourneyGoalProgress,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onArrivalHeights: (collapsed: Int, expanded: Int) -> Unit = { _, _ -> },
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val goalText = stageGoalText(progress.goal, progress.kind)
    val description = stringResource(R.string.stage_home_goal_description, goalText, progress.stageCount, progress.current)
    // 카드 높이 = 테두리(바깥 - 안쪽 내용) + 머리 줄 + 펼친 내용. 펼친 내용은 애니메이션 중에도 전체 높이로 잰다.
    var outerHeight by remember { mutableIntStateOf(0) }
    var innerHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    var detailsHeight by remember { mutableIntStateOf(0) }
    val collapsedHeight = outerHeight - innerHeight + headerHeight
    val currentOnArrival by rememberUpdatedState(onArrivalHeights)
    LaunchedEffect(collapsedHeight, detailsHeight, headerHeight) {
        if (headerHeight > 0) currentOnArrival(collapsedHeight, collapsedHeight + detailsHeight)
    }
    LearnRunCard(
        modifier =
            modifier
                .fillMaxWidth()
                .onSizeChanged { outerHeight = it.height }
                .semantics { contentDescription = description },
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.section),
    ) {
        Column(Modifier.fillMaxWidth().onSizeChanged { innerHeight = it.height }) {
            Box(Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }) {
                Row(
                    modifier = Modifier.padding(end = LearnRunTheme.sizes.iconKey + spacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LearnRunIconTile(
                        icon = DesignR.drawable.ic_lucide_flag,
                        colors = IconTileColors(colors.primary, colors.primaryLip),
                        size = LearnRunTheme.sizes.iconKey,
                        shape = LearnRunTheme.shapes.iconKey,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        Text(
                            stringResource(R.string.stage_home_goal_cap),
                            color = colors.textSecondary,
                            style = LearnRunTheme.typography.labelSmall,
                        )
                        Text(
                            goalText,
                            color = colors.textPrimary,
                            style = LearnRunTheme.typography.title,
                            modifier = Modifier.testTag("stage_home_goal_text"),
                        )
                    }
                }
                LearnRunSmallRoundIconButton(
                    icon = if (expanded) DesignR.drawable.ic_lucide_minus else DesignR.drawable.ic_lucide_plus,
                    contentDescription =
                        stringResource(
                            if (expanded) R.string.stage_home_goal_collapse else R.string.stage_home_goal_expand,
                        ),
                    onClick = onToggle,
                    modifier = Modifier.align(Alignment.CenterEnd).testTag("stage_home_goal_toggle"),
                )
            }
            val motion = LearnRunTheme.motion
            val shown by animateFloatAsState(
                targetValue = if (expanded) 1f else 0f,
                animationSpec = if (expanded) motion.enter.tween() else motion.exit.tween(),
                label = "goalCardFold",
            )
            // 펼친 내용은 접혀 있어도 늘 그려 전체 높이를 잰다. 보이는 높이만 줄여 접힌 채 다시 만들어져도 펼침 높이를 안다.
            // 접힌 동안 가려진 내용은 화면 읽기에서 뺀다.
            Box(
                Modifier
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, (placeable.height * shown).roundToInt()) { placeable.place(0, 0) }
                    }.graphicsLayer { alpha = shown }
                    .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
            ) {
                Column(Modifier.onSizeChanged { detailsHeight = it.height }) {
                    LearnRunProgressBar(progress = progress.fraction, modifier = Modifier.fillMaxWidth().padding(top = spacing.md))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = spacing.md),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        val now = progress.now
                        val remaining = progress.remaining
                        val metric = progress.metric
                        if (now != null && remaining != null && metric != null) {
                            GoalTile(stringResource(R.string.stage_home_goal_now), goalAmount(metric, now), Modifier.weight(1f))
                            GoalTile(
                                stringResource(
                                    when (metric) {
                                        GoalMetric.DISTANCE -> R.string.stage_home_goal_left_distance
                                        GoalMetric.RECORD -> R.string.stage_home_goal_left_record
                                        GoalMetric.DURATION -> R.string.stage_home_goal_left_duration
                                    },
                                ),
                                goalAmount(metric, remaining),
                                Modifier.weight(1f).testTag("stage_home_goal_remaining"),
                            )
                        }
                        GoalTile(
                            stringResource(R.string.stage_home_goal_left_stages),
                            stringResource(R.string.stage_home_goal_stages, progress.remainingStages),
                            Modifier.weight(1f).testTag("stage_home_goal_stages"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun goalAmount(
    metric: GoalMetric,
    value: Double,
): String =
    when (metric) {
        GoalMetric.DISTANCE -> distanceText(value)
        GoalMetric.RECORD, GoalMetric.DURATION -> durationText(value.roundToLong())
    }

@Composable
private fun GoalTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunInsetTile(modifier = modifier, contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm)) {
        Text(label, color = LearnRunTheme.colors.textSecondary, style = LearnRunTheme.typography.labelSmall, maxLines = 1)
        Text(value, color = LearnRunTheme.colors.textPrimary, style = LearnRunTheme.typography.numberSmall, maxLines = 1)
    }
}
