package com.learnrun.feature.report

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInfoButton
import com.learnrun.core.designsystem.component.LearnRunInfoCardTitle
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

object AssessmentResultTestTags {
    const val CARD = "report_assessment_result"
    const val VALIDITY = "report_assessment_validity"
    const val OUTCOME = "report_assessment_outcome"

    fun check(kind: AssessmentCheck.Kind): String = "report_assessment_check_${kind.name}"
}

/**
 * 실력 측정 결과 카드(009 US7). 판정 카드 자리에 둔다. 쉬지 않고 달린 시간을 크게 보이고 유효·무효를 태그로 단다.
 * 아래에 이동 시간·거리 기준 두 줄과, 이 측정으로 정해진 첫 여정·새 여정 또는 무효일 때 다음에 해 볼 것을 둔다.
 */
@Composable
internal fun AssessmentResultCard(
    result: AssessmentResult,
    onInfo: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val time = LocalTimeFormatter.current
    LearnRunCard(
        modifier = Modifier.fillMaxWidth().testTag(AssessmentResultTestTags.CARD),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        // 유효·무효 태그는 측정 전체 결과라 판정 카드처럼 제목 줄 i 버튼 왼쪽에 둔다. 제목도 판정 카드와 같은 "판정"이다(2026-11-17, S15P31E104-661).
        val title = stringResource(R.string.report_verdict_title)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            LearnRunInfoCardTitle(title = title, modifier = Modifier.weight(1f))
            LearnRunTag(
                text = stringResource(if (result.valid) R.string.report_assessment_valid else R.string.report_assessment_invalid),
                tone = if (result.valid) LearnRunTagTone.SUCCESS else LearnRunTagTone.NEUTRAL,
                modifier = Modifier.testTag(AssessmentResultTestTags.VALIDITY),
            )
            LearnRunInfoButton(subject = title, onClick = onInfo)
        }
        // 큰 숫자 오른쪽에 "러닝 시간"을 붙인다(2026-11-17). 화면 읽기는 "러닝 시간 8:40" 한 덩어리로 읽는다.
        val sustained = time.elapsed(result.sustainedMs)
        val sustainedLabel = stringResource(R.string.report_assessment_sustained)
        Row(
            modifier = Modifier.clearAndSetSemantics { contentDescription = "$sustainedLabel $sustained" },
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                sustained,
                style = LearnRunTheme.typography.numberBig,
                color = colors.textPrimary,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                sustainedLabel,
                style = LearnRunTheme.typography.label,
                color = colors.textSecondary,
                modifier = Modifier.alignByBaseline(),
            )
        }
        HorizontalDivider(color = colors.line)
        result.checks.forEach { AssessmentCheckLine(it) }
        result.outcome?.let { OutcomeBox(it) }
    }
}

@Composable
private fun AssessmentCheckLine(check: AssessmentCheck) {
    val colors = LearnRunTheme.colors
    val time = LocalTimeFormatter.current
    // 기준을 채운 줄은 기준 없이 이름 옆에 내 값만 둔다(2026-11-17). 못 채운 줄은 무엇이 모자랐는지 기준과 함께 아래 줄에 쓴다.
    val (label, measured, short) =
        when (check.kind) {
            AssessmentCheck.Kind.MOVING_TIME -> {
                val minutes = (check.threshold / ASSESSMENT_MS_PER_MINUTE).toInt()
                val elapsed = time.elapsed(check.value.toLong())
                Triple(
                    R.string.report_assessment_moving,
                    elapsed,
                    stringResource(R.string.report_assessment_moving_short, elapsed, minutes),
                )
            }

            AssessmentCheck.Kind.DISTANCE -> {
                val meters = check.threshold.toInt()
                val km = String.format(Locale.KOREA, "%.2f", check.value / ASSESSMENT_METERS_PER_KM)
                Triple(
                    R.string.report_assessment_distance,
                    stringResource(R.string.report_assessment_distance_value, km),
                    stringResource(R.string.report_assessment_distance_short, km, meters),
                )
            }
        }
    CheckRow(good = check.met, modifier = Modifier.testTag(AssessmentResultTestTags.check(check.kind))) {
        if (check.met) {
            Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(label), style = LearnRunTheme.typography.label, color = colors.textPrimary)
                Text(measured, style = LearnRunTheme.typography.numberSmall, color = colors.textPrimary)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                Text(stringResource(label), style = LearnRunTheme.typography.label, color = colors.textPrimary)
                Text(short, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
            }
        }
    }
}

/**
 * 이 측정으로 정해진 다음 러닝 목표(2026-11-17). 옅은 파랑 상자에 "다음 러닝 목표" 머리와 흰 칸 두 개(목표, 목표 페이스)를 둔다.
 * "첫 여정"·"늘리기 여정 1단계"처럼 모호한 말과 작은 설명 글자는 두지 않는다. 목표 페이스가 없으면 목표 칸 하나만 둔다.
 */
@Composable
private fun NextGoalBox(
    journey: JourneyKind?,
    goal: Goal,
    pace: PaceRange?,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val time = LocalTimeFormatter.current
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.surfaceTint)
                .padding(spacing.md)
                .testTag(AssessmentResultTestTags.OUTCOME),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_target),
                contentDescription = null,
                tint = colors.primaryText,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
            Text(stringResource(R.string.report_assessment_next_goal), style = LearnRunTheme.typography.label, color = colors.primaryText)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            NextGoalTile(DesignR.drawable.ic_lucide_timer, compactGoal(journey, goal), Modifier.weight(1f))
            pace?.let {
                val range = stringResource(R.string.report_assessment_pace_range, time.pace(it.fastSecPerKm), time.pace(it.slowSecPerKm))
                NextGoalTile(DesignR.drawable.ic_lucide_activity, range, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NextGoalTile(
    @DrawableRes icon: Int,
    text: String,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier =
            modifier
                .clip(LearnRunTheme.shapes.badge)
                .background(colors.surface)
                .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
        Text(text, style = LearnRunTheme.typography.numberSmall, color = colors.textPrimary, maxLines = 1)
    }
}

/** 칸 안 목표. 늘리기 "10분 · 1.64km", 줄이기 "3km · 23:00", 버티기 "10분"처럼 숫자만 쓴다. */
@Composable
private fun compactGoal(
    journey: JourneyKind?,
    goal: Goal,
): String {
    val duration = goal.durationMs
    val distance = goal.distanceMeters
    val record = goal.targetTimeMs
    val time = LocalTimeFormatter.current
    return when {
        journey == JourneyKind.HOLD -> {
            duration?.let { minutesText(it) } ?: goalKm(distance)
        }

        duration != null && distance != null -> {
            stringResource(R.string.report_assessment_goal_pair, minutesText(duration), goalKm(distance))
        }

        distance != null && record != null -> {
            stringResource(R.string.report_assessment_goal_pair, goalKm(distance), time.elapsed(record))
        }

        goal.axis == Axis.DURATION && duration != null -> {
            minutesText(duration)
        }

        else -> {
            goalKm(distance)
        }
    }
}

/** 카드 아래 상자. 첫 여정·새 여정은 다음 러닝 목표 상자, 무효일 때 다음에 해 볼 것은 옅은 주황이다. */
@Composable
private fun OutcomeBox(outcome: AssessmentOutcomeLine) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val texts: Triple<String, String, String?> =
        when (outcome) {
            is AssessmentOutcomeLine.FirstJourney -> {
                NextGoalBox(outcome.journey, outcome.goal, outcome.pace)
                return
            }

            is AssessmentOutcomeLine.NewJourney -> {
                NextGoalBox(outcome.journey, outcome.goal, outcome.pace)
                return
            }

            AssessmentOutcomeLine.KeptJourney -> {
                Triple(
                    stringResource(R.string.report_assessment_remeasured),
                    stringResource(R.string.report_assessment_kept_journey),
                    null,
                )
            }

            is AssessmentOutcomeLine.Invalid -> {
                Triple(
                    stringResource(R.string.report_assessment_next_try),
                    stringResource(invalidTip(outcome.reason)),
                    // 이동 시간이 모자란 이유는 위 기준 줄(이동 시간 10분)에 이미 보이므로 상자에는 다음에 해 볼 것만 둔다.
                    invalidReason(outcome.reason)?.let { stringResource(it) },
                )
            }
        }
    val warm = outcome is AssessmentOutcomeLine.Invalid
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(if (warm) colors.cautionBackground else colors.surfaceTint)
                .padding(spacing.md)
                .testTag(AssessmentResultTestTags.OUTCOME),
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        Text(texts.first, style = LearnRunTheme.typography.labelSmall, color = if (warm) colors.cautionText else colors.primaryText)
        Text(texts.second, style = LearnRunTheme.typography.label, color = colors.textPrimary)
        texts.third?.let { Text(it, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong) }
    }
}

@Composable
private fun minutesText(ms: Long): String {
    val totalSeconds = ms / ASSESSMENT_MS_PER_SECOND
    val minutes = (totalSeconds / ASSESSMENT_SECONDS_PER_MINUTE).toInt()
    val seconds = (totalSeconds % ASSESSMENT_SECONDS_PER_MINUTE).toInt()
    return if (seconds == 0) {
        stringResource(R.string.report_assessment_minutes, minutes)
    } else {
        stringResource(R.string.report_assessment_minutes_seconds, minutes, seconds)
    }
}

// "3km", "3.97km"처럼 쓸데없는 0을 붙이지 않는다.
private fun goalKm(meters: Double?): String {
    val km = (meters ?: 0.0) / ASSESSMENT_METERS_PER_KM
    val text = String.format(Locale.KOREA, "%.2f", km).trimEnd('0').trimEnd('.')
    return "${text}km"
}

private fun invalidReason(reason: InvalidReason?): Int? =
    when (reason) {
        InvalidReason.SHORT_MOVING_TIME -> null
        InvalidReason.SHORT_DISTANCE -> R.string.report_assessment_reason_short_distance
        InvalidReason.POOR_GPS -> R.string.report_assessment_reason_poor_gps
        InvalidReason.PERMISSION_REVOKED -> R.string.report_assessment_reason_permission
        null -> R.string.report_assessment_reason_unknown
    }

private fun invalidTip(reason: InvalidReason?): Int =
    when (reason) {
        InvalidReason.SHORT_MOVING_TIME -> R.string.report_assessment_tip_short_time
        InvalidReason.SHORT_DISTANCE -> R.string.report_assessment_tip_short_distance
        InvalidReason.POOR_GPS -> R.string.report_assessment_tip_poor_gps
        InvalidReason.PERMISSION_REVOKED -> R.string.report_assessment_tip_permission
        null -> R.string.report_assessment_tip_unknown
    }

private const val ASSESSMENT_MS_PER_MINUTE = 60_000.0
private const val ASSESSMENT_MS_PER_SECOND = 1_000L
private const val ASSESSMENT_SECONDS_PER_MINUTE = 60L
private const val ASSESSMENT_METERS_PER_KM = 1_000.0
