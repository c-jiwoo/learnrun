package com.learnrun.feature.records.growth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.ShapedPressIndication
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.records.GrowthJourney
import com.learnrun.core.domain.records.GrowthJourneyBest
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthSeriesBuilder
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.feature.records.R
import com.learnrun.feature.records.durationText
import java.time.Instant
import java.util.UUID
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

/**
 * 지난 목표. 끝난 여정을 받은 순서(최근에 끝난 것부터)대로 한 줄씩 두고, 줄마다 그 기간의 최고 기록과 기간을 보인다.
 * 시간 고정은 "30분 동안 4.21km", 거리 고정은 "5km를 33:40에"다. [bests]에 기록이 없는 여정은 빼고, 남은 게 없으면 카드를 그리지 않는다.
 * 줄을 누르면 [onOpenPastGoal]로 그 여정 id를 넘긴다. 줄이 [VISIBLE_ROWS]개보다 많을 때만 처음엔 [VISIBLE_ROWS]개만 보이고 나머지는 아래 버튼으로 펼친다.
 * 버튼은 줄 목록과 같은 Column에 두어 마지막 줄과 점선 사이 간격이 줄 사이 간격과 같게 한다.
 */
@Composable
internal fun GoalHistoryCard(
    journeys: List<GrowthJourney>,
    bests: Map<Id, GrowthJourneyBest>,
    onOpenPastGoal: (Id) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = journeys.mapNotNull { journey -> bests[journey.id]?.let { journey to it } }
    if (rows.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    LearnRunCard(modifier.fillMaxWidth().testTag("growth_history"), verticalArrangement = growthCardArrangement()) {
        GrowthCardHeader(stringResource(R.string.growth_history_title))
        Column {
            rows.forEachIndexed { index, (journey, best) ->
                if (index >= VISIBLE_ROWS && !expanded) return@forEachIndexed
                if (index > 0) HorizontalDivider(color = LearnRunTheme.colors.line)
                HistoryRow(
                    journey = journey,
                    best = best,
                    onOpenPastGoal = onOpenPastGoal,
                    modifier = Modifier.testTag("growth_history_row_$index"),
                )
            }
            if (rows.size > VISIBLE_ROWS) {
                HistoryToggle(expanded = expanded, onToggle = { expanded = !expanded })
            }
        }
    }
}

/** 최고 기록 문구를 앞·숫자·뒤로 나눈 것. 기록을 글로 바꿀 수 없으면 [record]가 null이다. */
private data class BestPhrase(
    val lead: String,
    val record: String?,
    val tail: String = "",
) {
    val plain: String get() = listOf(lead, record.orEmpty(), tail).filter { it.isNotEmpty() }.joinToString(" ")
}

@Composable
private fun bestPhrase(
    journey: GrowthJourney,
    best: GrowthJourneyBest,
): BestPhrase {
    val axis = GrowthSeriesBuilder.growthAxis(journey.axis, journey.kind, StageRuleConfig.RULE_VERSION)
    val goal = goalChipValue(axis, journey.fixedGoal)
    val record = recordText(best)
    return when {
        // 버티기 여정은 여정 목표와 최고로 이어 달린 값만 쓴다("30분 러닝 33:23").
        best.metric == GrowthMetric.CONTINUOUS_TIME || best.metric == GrowthMetric.CONTINUOUS_DISTANCE -> {
            BestPhrase(stringResource(R.string.growth_history_goal_lead, goal), record)
        }

        axis == Axis.DURATION -> {
            BestPhrase(stringResource(R.string.growth_history_duration_lead, goal), record)
        }

        axis == Axis.RECORD && record != null -> {
            BestPhrase(
                stringResource(R.string.growth_history_distance_lead, goal),
                record,
                stringResource(R.string.growth_history_distance_tail),
            )
        }

        else -> {
            BestPhrase(goal, record)
        }
    }
}

/** 고정 시간 안 거리·달린 거리·이어 달린 거리는 km, 완주 기록·이어 달린 시간은 시간이다. */
@Composable
private fun recordText(best: GrowthJourneyBest): String? =
    when (best.metric) {
        GrowthMetric.FIXED_TIME_DISTANCE, GrowthMetric.DISTANCE, GrowthMetric.CONTINUOUS_DISTANCE -> kmText(best.value)
        GrowthMetric.RECORD_ACTUAL, GrowthMetric.RECORD_ESTIMATE, GrowthMetric.CONTINUOUS_TIME -> durationText(best.value.roundToLong())
        else -> null
    }

@Composable
private fun HistoryRow(
    journey: GrowthJourney,
    best: GrowthJourneyBest,
    onOpenPastGoal: (Id) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography
    val phrase = bestPhrase(journey, best)
    val openLabel = stringResource(R.string.growth_history_open, phrase.plain)
    val start = dotDate(journey.startedAt.localDate())
    val period = journey.endedAt?.let { stringResource(R.string.growth_history_period, start, dotDate(it.localDate())) } ?: start
    // 눌림 물결은 둥근 칸 안에만 그린다. 글자가 줄 끝에 붙어 있어 내용 대신 겹 칸만 자른다(S15P31E104-670).
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .clickable(interaction, indication = null, onClickLabel = openLabel, role = Role.Button) { onOpenPastGoal(journey.id) },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(phrase.lead, style = typography.label, color = colors.textStrong, maxLines = 1)
                if (phrase.record != null) {
                    Text(
                        phrase.record,
                        // 앞 글자와 기록 숫자가 붙어 보이지 않게 앞쪽을 조금 더 띄운다(2026-11-17).
                        Modifier.padding(start = spacing.xs, end = spacing.xxs),
                        style = typography.numberStat,
                        color = colors.primaryText,
                        maxLines = 1,
                    )
                    if (phrase.tail.isNotEmpty()) Text(phrase.tail, style = typography.label, color = colors.textStrong, maxLines = 1)
                }
            }
            Text(period, style = typography.numberSmall, color = colors.textSecondary, maxLines = 1)
            Icon(
                painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = colors.textDisabled,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        ShapedPressIndication(interaction, LearnRunTheme.shapes.badge)
    }
}

@Composable
private fun HistoryToggle(
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(Modifier.fillMaxWidth()) {
        DashedDivider(colors.line)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .clip(LearnRunTheme.shapes.badge)
                .clickable(role = Role.Button, onClick = onToggle)
                .testTag("growth_history_toggle"),
            horizontalArrangement = Arrangement.spacedBy(spacing.xxs, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(if (expanded) R.string.growth_history_less else R.string.growth_history_more),
                style = LearnRunTheme.typography.labelSmall,
                color = colors.primaryText,
            )
            Icon(
                painterResource(DesignR.drawable.ic_lucide_chevron_down),
                contentDescription = null,
                tint = colors.primaryText,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall).rotate(if (expanded) HALF_TURN else 0f),
            )
        }
    }
}

/** 펼치기 버튼 위 점선. 굵기는 실선 구분선과 같고, 점선 길이는 [LearnRunTheme.spacing] xxs다. */
@Composable
private fun DashedDivider(color: Color) {
    val dash = LearnRunTheme.spacing.xxs
    Canvas(Modifier.fillMaxWidth().height(DividerDefaults.Thickness)) {
        val y = size.height / 2
        drawLine(
            color = color,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), dash.toPx())),
        )
    }
}

private const val VISIBLE_ROWS = 2
private const val HALF_TURN = 180f

@Preview(name = "지난 목표 · 접힘", widthDp = 390)
@Composable
private fun GoalHistoryCardPreview() {
    val (journeys, bests) = previewHistory()
    GrowthCardPreview { GoalHistoryCard(journeys, bests, onOpenPastGoal = {}) }
}

@Preview(name = "지난 목표 · 기록 없는 여정 빠짐, 펼치기 없음", widthDp = 390)
@Composable
private fun GoalHistoryCardTwoRowsPreview() {
    val (journeys, bests) = previewHistory()
    GrowthCardPreview { GoalHistoryCard(journeys, bests - journeys.first().id, onOpenPastGoal = {}) }
}

private fun previewHistory(): Pair<List<GrowthJourney>, Map<Id, GrowthJourneyBest>> {
    val thirtyMin = previewJourney(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 1_800_000L), "2026-08-23", "2026-09-20")
    val fiveKm = previewJourney(JourneyKind.REDUCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0), "2026-07-12", "2026-08-23")
    val tenKm = previewJourney(JourneyKind.REDUCE, Goal(Axis.DISTANCE, distanceMeters = 10_000.0), "2026-06-14", "2026-07-12")
    val bests =
        mapOf(
            thirtyMin.id to GrowthJourneyBest(GrowthMetric.FIXED_TIME_DISTANCE, 4_210.0),
            fiveKm.id to GrowthJourneyBest(GrowthMetric.RECORD_ACTUAL, 2_020_000.0),
            tenKm.id to GrowthJourneyBest(GrowthMetric.RECORD_ACTUAL, 4_290_000.0),
        )
    return listOf(thirtyMin, fiveKm, tenKm) to bests
}

private fun previewJourney(
    kind: JourneyKind,
    goal: Goal,
    startedAt: String,
    endedAt: String,
): GrowthJourney =
    GrowthJourney(
        Id(UUID.randomUUID()),
        kind,
        goal.axis,
        goal,
        Instant.parse("${startedAt}T00:00:00Z"),
        Instant.parse("${endedAt}T00:00:00Z"),
    )
