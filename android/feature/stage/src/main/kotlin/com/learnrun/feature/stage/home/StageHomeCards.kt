package com.learnrun.feature.stage.home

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunNoticeBanner
import com.learnrun.core.designsystem.component.LearnRunSmallRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTextKeyRow
import com.learnrun.core.designsystem.component.diorama.WeekFlags
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.stageGoalText
import kotlin.math.min
import kotlin.math.roundToInt
import com.learnrun.core.designsystem.R as DesignR

/** 홈 아래 안내 카드 종류. 한 번에 하나만, 이 순서로 앞선 것을 띄운다. */
internal enum class HomeCardKind {
    /** 첫 측정을 마치고 처음 들어온 홈. */
    FIRST,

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
        current == 1 && completed == 0 && plan.lowerStageTargets.isEmpty() -> HomeCardKind.FIRST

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
            HomeCardKind.FIRST -> {
                stringResource(R.string.stage_home_card_first_cap) to LearnRunStatusPillTone.BLUE
            }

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
            HomeCardKind.FIRST -> stringResource(R.string.stage_home_card_first_title)
            HomeCardKind.WEEK_DONE -> stringResource(R.string.stage_home_card_week_done_title)
            HomeCardKind.NEXT_GOAL -> stringResource(R.string.stage_home_card_top_title)
            HomeCardKind.NEW_ZONE -> stringResource(R.string.stage_home_card_zone_title, zoneName)
            HomeCardKind.SUMMIT -> stringResource(R.string.stage_home_card_summit_title, zoneName, zoneLastStage(zone) - current)
        }
    val body =
        when (kind) {
            HomeCardKind.FIRST -> {
                stringResource(R.string.stage_home_card_first_body, zoneName, current, goal)
            }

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
                    nextZone + if (hasFinalConsonant(nextZone)) "이에요" else "예요",
                    stageGoalText(step.amount),
                    stringResource(if (step.shrinks) R.string.stage_home_card_zone_shrink else R.string.stage_home_card_zone_grow),
                )
            }

            HomeCardKind.SUMMIT -> {
                val top = zoneLastStage(zone)
                val topGoal = plan.goalText(plan.goalFor(top))
                stringResource(R.string.stage_home_card_summit_body, top, topGoal + if (hasFinalConsonant(topGoal)) "이" else "가")
            }
        }
    LearnRunCard(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = false) {},
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.section),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                LearnRunStatusPill(cap, tone = tone)
                if (kind == HomeCardKind.FIRST) {
                    LearnRunStatusPill(
                        stringResource(R.string.stage_home_card_xp, HomeDemo.FIRST_MEASUREMENT_XP),
                        tone = LearnRunStatusPillTone.AMBER,
                    )
                }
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
            HomeCardKind.FIRST, HomeCardKind.WEEK_DONE -> {
                val done = min(completed, frequency)
                val note =
                    if (kind == HomeCardKind.FIRST) {
                        stringResource(R.string.stage_home_card_first_week, frequency, progress.streakWeeks + 1)
                    } else {
                        stringResource(R.string.stage_home_card_week_done_flags, done)
                    }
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

/** 지난 지형 · 지금 지형 · 다음 지형 엠블럼. */
@Composable
private fun ZoneSteps(
    zone: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val zones = LearnRunTheme.zones.all
    val items =
        listOfNotNull(
            (zone - 1).takeIf { it >= 0 }?.let { Triple(it, stringResource(R.string.stage_home_card_zone_passed, zones[it].name), false) },
            Triple(zone, stringResource(R.string.stage_home_card_zone_now, zones[zone].name), true),
            (zone + 1).takeIf { it <= zones.lastIndex }?.let {
                Triple(
                    it,
                    stringResource(R.string.stage_home_card_zone_next, zones[it].name),
                    false,
                )
            },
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
        badge = stringResource(R.string.stage_home_offline_pending, pending).takeIf { pending > 0 },
        body = stringResource(R.string.stage_home_offline_body),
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
