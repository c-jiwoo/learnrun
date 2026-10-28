package com.learnrun.feature.stage.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunNoticeBanner
import com.learnrun.core.designsystem.component.LearnRunSmallRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTextKeyRow
import com.learnrun.core.designsystem.component.diorama.WeekFlags
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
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

    /** 사다리 맨 위 단계에 올랐다. */
    TOP,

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
        completed >= frequency -> HomeCardKind.WEEK_DONE
        plan.maxReached() -> HomeCardKind.TOP
        current > 1 && current == zoneFirstStage(zoneOf(current)) -> HomeCardKind.NEW_ZONE
        zoneOf(current) == SUMMIT_ZONE && current < zoneLastStage(SUMMIT_ZONE) -> HomeCardKind.SUMMIT
        else -> null
    }
}

/** 상황별 안내 카드: 위에 상태 알약과 닫기, 제목·설명, 아래에 이번 주 깃발·지형 엠블럼·이어서 할 일 중 하나. */
@Composable
internal fun HomeStatusCard(
    kind: HomeCardKind,
    plan: TodayRunPlan,
    progress: HomeProgress,
    onDismiss: () -> Unit,
    onPickStage: (Int) -> Unit,
    onStartRun: () -> Unit,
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
    val goal = stageGoalText(requireNotNull(plan.maintenance).goal)
    val (cap, tone) =
        when (kind) {
            HomeCardKind.FIRST -> {
                stringResource(R.string.stage_home_card_first_cap) to LearnRunStatusPillTone.BLUE
            }

            HomeCardKind.WEEK_DONE -> {
                stringResource(R.string.stage_home_card_week_done_cap, completed, frequency) to
                    LearnRunStatusPillTone.ORANGE
            }

            HomeCardKind.TOP -> {
                stringResource(R.string.stage_home_card_top_cap, zoneName, current, goal) to LearnRunStatusPillTone.VIOLET
            }

            HomeCardKind.NEW_ZONE -> {
                val first = zoneFirstStage(zone)
                val last = zoneLastStage(zone)
                stringResource(R.string.stage_home_card_zone_cap, first, last, goalRangeText(plan.goalFor(first), plan.goalFor(last))) to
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
            HomeCardKind.TOP -> stringResource(R.string.stage_home_card_top_title)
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

            HomeCardKind.TOP -> {
                stringResource(R.string.stage_home_card_top_body)
            }

            HomeCardKind.NEW_ZONE -> {
                val nextZone = zones.all[min(zone + 1, zones.all.lastIndex)].name
                val axis = requireNotNull(plan.axis)
                stringResource(
                    R.string.stage_home_card_zone_body,
                    zoneName,
                    STAGES_PER_ZONE,
                    nextZone + if (hasFinalConsonant(nextZone)) "이에요" else "예요",
                    stageGoalText(stepOf(axis)),
                    stringResource(if (axis == Axis.RECORD) R.string.stage_home_card_zone_shrink else R.string.stage_home_card_zone_grow),
                )
            }

            HomeCardKind.SUMMIT -> {
                val top = zoneLastStage(zone)
                val topGoal = stageGoalText(plan.goalFor(top))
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
                icon = DesignR.drawable.ic_lucide_x,
                contentDescription = stringResource(R.string.stage_home_card_close),
                onClick = onDismiss,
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

            HomeCardKind.TOP -> {
                LearnRunTextKeyRow(
                    labels =
                        listOf(
                            stringResource(R.string.stage_home_card_top_keep),
                            stringResource(R.string.stage_home_card_top_lower),
                            stringResource(R.string.stage_home_card_top_interval),
                        ),
                    primaryIndex = 0,
                    onClick = { index ->
                        when (index) {
                            0 -> onPickStage(current)
                            1 -> onPickStage(current - 1)
                            else -> onStartRun()
                        }
                    },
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
 * 잠긴 단계 안내. 그 단계 지형 엠블럼과 이름, 열리는 조건, 지금 단계에서 그 단계까지 승급 칸, 기록 도전 보기 버튼.
 * 원본 홈 4안 잠긴 지형 안내 카드다.
 */
@Composable
internal fun LockedStageGuide(
    plan: TodayRunPlan,
    stage: Int,
    onClose: () -> Unit,
    onOpenChallenge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val current = plan.current()
    val zone = zoneOf(stage)
    val zoneName = LearnRunTheme.zones.forStage(stage).name
    val goal = stageGoalText(plan.goalFor(stage))
    val left = stage - current
    LearnRunCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.lg, bottom = spacing.lg),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            ZoneEmblem(zone = zone, size = LearnRunTheme.sizes.iconTile, lip = true, dim = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(
                    stringResource(
                        if (stage == zoneFirstStage(zone)) R.string.stage_home_locked_eyebrow_first else R.string.stage_home_locked_eyebrow,
                        zoneName,
                        goal,
                    ),
                    color = colors.textSecondary,
                    style = LearnRunTheme.typography.labelSmall,
                    maxLines = 1,
                )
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
            }
            LearnRunSmallRoundIconButton(DesignR.drawable.ic_lucide_x, stringResource(R.string.stage_home_card_close), onClose)
        }
        Text(
            if (left <= 2) {
                stringResource(R.string.stage_home_locked_desc_next, current + 1, stage)
            } else {
                stringResource(R.string.stage_home_locked_desc, current + 1, stage)
            },
            color = colors.textPrimary,
            style = LearnRunTheme.typography.body,
            modifier = Modifier.padding(top = spacing.md),
        )
        val stepsDescription = stringResource(R.string.stage_home_locked_steps, current, current + 1, stage, left)
        Column(
            modifier =
                Modifier
                    .padding(top = spacing.md)
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.choice)
                    .drawBehind { drawRect(colors.field) }
                    .padding(horizontal = spacing.lg, vertical = spacing.md)
                    .clearAndSetSemantics { contentDescription = stepsDescription },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepSquare(current, StepStyle.CURRENT)
                StepLine(Brush.horizontalGradient(listOf(colors.primary.end, colors.focusLip)))
                StepSquare(current + 1, StepStyle.NEXT)
                StepLine(SolidColor(colors.cardLip))
                StepSquare(stage, StepStyle.LOCKED)
            }
            Row(Modifier.fillMaxWidth().padding(top = spacing.xs), horizontalArrangement = Arrangement.SpaceBetween) {
                val small = LearnRunTheme.typography.micro
                Text(
                    stringResource(R.string.stage_home_locked_now, stageGoalText(plan.goalFor(current))),
                    color = colors.textSecondary,
                    style = small,
                )
                Text(
                    stringResource(R.string.stage_home_locked_challenge, stageGoalText(plan.goalFor(current + 1))),
                    color = colors.textSecondary,
                    style = small,
                )
                Text(stringResource(R.string.stage_home_locked_target, zoneName, goal), color = colors.textSecondary, style = small)
            }
            Text(
                buildAnnotatedString {
                    append(stringResource(R.string.stage_home_locked_left_prefix, stage))
                    withStyle(SpanStyle(color = colors.textPrimary, fontWeight = LearnRunTheme.typography.labelSmall.fontWeight)) {
                        append(stringResource(R.string.stage_home_locked_left_count, left))
                    }
                    append(stringResource(R.string.stage_home_locked_left_suffix))
                },
                color = colors.textSecondary,
                style = LearnRunTheme.typography.caption,
                modifier = Modifier.padding(top = spacing.sm),
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.stage_home_locked_cta, current + 1),
            onClick = onOpenChallenge,
            modifier = Modifier.padding(top = spacing.section),
        )
    }
}

private enum class StepStyle { CURRENT, NEXT, LOCKED }

/** 승급 칸 하나: 단계 번호를 쓴 둥근 네모. 지금은 주요 색, 다음 도전은 보라 테두리, 잠긴 단계는 회색이다. */
@Composable
private fun StepSquare(
    stage: Int,
    style: StepStyle,
) {
    val colors = LearnRunTheme.colors
    val face: Brush
    val lip: Color
    val text: Color
    when (style) {
        StepStyle.CURRENT -> {
            face = colors.primary.brush()
            lip = colors.primaryLip
            text = colors.onAccent
        }

        StepStyle.NEXT -> {
            face = SolidColor(colors.surface)
            lip = colors.focusLip
            text = colors.accentText
        }

        StepStyle.LOCKED -> {
            face = SolidColor(colors.surfaceSunken)
            lip = colors.keyDisabledLip
            text = colors.textDisabled
        }
    }
    val border = colors.primary.end
    val borderWidth = LearnRunTheme.sizes.selectionBorder
    val depth = LearnRunTheme.elevation.option.lip
    val radius = LearnRunTheme.spacing.md
    Box(
        modifier =
            Modifier
                .size(LearnRunTheme.sizes.iconKey)
                .drawBehind {
                    val r = CornerRadius(radius.toPx())
                    drawRoundRect(lip, topLeft = Offset(0f, depth.toPx()), cornerRadius = r)
                    drawRoundRect(face, cornerRadius = r)
                    if (style == StepStyle.NEXT) {
                        drawRoundRect(border, cornerRadius = r, style = Stroke(borderWidth.toPx()))
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Text(stage.toString(), color = text, style = LearnRunTheme.typography.numberSmall)
    }
}

@Composable
private fun RowScope.StepLine(brush: Brush) {
    Spacer(
        Modifier
            .weight(1f)
            .padding(horizontal = LearnRunTheme.spacing.xs)
            .height(LearnRunTheme.spacing.xxs)
            .clip(LearnRunTheme.shapes.pill)
            .drawBehind { drawRect(brush) },
    )
}
