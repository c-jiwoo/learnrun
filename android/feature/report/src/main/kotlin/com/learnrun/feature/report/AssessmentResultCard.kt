package com.learnrun.feature.report

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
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
        // 유효·무효 태그는 측정 전체 결과라 판정 카드처럼 제목 줄 i 버튼 왼쪽에 둔다(2026-11-17, S15P31E104-661).
        val title = stringResource(R.string.report_assessment_title)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            LearnRunInfoCardTitle(title = title, modifier = Modifier.weight(1f))
            LearnRunTag(
                text = stringResource(if (result.valid) R.string.report_assessment_valid else R.string.report_assessment_invalid),
                tone = if (result.valid) LearnRunTagTone.SUCCESS else LearnRunTagTone.NEUTRAL,
                modifier = Modifier.testTag(AssessmentResultTestTags.VALIDITY),
            )
            LearnRunInfoButton(subject = title, onClick = onInfo)
        }
        // "쉬지 않고 달린 시간" 이름표는 뺐다(2026-11-17). 무엇인지는 i 설명 창이 말하고, 화면 읽기는 이름과 함께 읽는다.
        val sustained = time.elapsed(result.sustainedMs)
        val sustainedLabel = stringResource(R.string.report_assessment_sustained)
        Text(
            sustained,
            style = LearnRunTheme.typography.numberBig,
            color = colors.textPrimary,
            modifier = Modifier.clearAndSetSemantics { contentDescription = "$sustainedLabel $sustained" },
        )
        HorizontalDivider(color = colors.line)
        result.checks.forEach { AssessmentCheckLine(it) }
        result.outcome?.let { OutcomeBox(it) }
    }
}

@Composable
private fun AssessmentCheckLine(check: AssessmentCheck) {
    val colors = LearnRunTheme.colors
    val time = LocalTimeFormatter.current
    val (label, value) =
        when (check.kind) {
            AssessmentCheck.Kind.MOVING_TIME -> {
                val minutes = (check.threshold / ASSESSMENT_MS_PER_MINUTE).toInt()
                val measured = time.elapsed(check.value.toLong())
                R.string.report_assessment_moving to
                    if (check.met) {
                        stringResource(R.string.report_assessment_moving_met, measured, minutes)
                    } else {
                        stringResource(R.string.report_assessment_moving_short, measured, minutes)
                    }
            }

            AssessmentCheck.Kind.DISTANCE -> {
                val meters = check.threshold.toInt()
                val measured = String.format(Locale.KOREA, "%.2f", check.value / ASSESSMENT_METERS_PER_KM)
                R.string.report_assessment_distance to
                    if (check.met) {
                        stringResource(R.string.report_assessment_distance_met, measured, meters)
                    } else {
                        stringResource(R.string.report_assessment_distance_short, measured, meters)
                    }
            }
        }
    CheckRow(good = check.met, modifier = Modifier.testTag(AssessmentResultTestTags.check(check.kind))) {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            Text(stringResource(label), style = LearnRunTheme.typography.label, color = colors.textPrimary)
            Text(value, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
        }
    }
}

/** 카드 아래 상자. 첫 여정·새 여정은 옅은 파랑, 무효일 때 다음에 해 볼 것은 옅은 주황이다. */
@Composable
private fun OutcomeBox(outcome: AssessmentOutcomeLine) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val texts: Triple<String, String, String?> =
        when (outcome) {
            is AssessmentOutcomeLine.FirstJourney -> {
                Triple(
                    stringResource(R.string.report_assessment_first_journey),
                    journeyLine(outcome.journey, outcome.goal),
                    paceLine(outcome.pace),
                )
            }

            is AssessmentOutcomeLine.NewJourney -> {
                Triple(
                    stringResource(R.string.report_assessment_new_journey),
                    stringResource(R.string.report_assessment_new_journey_started),
                    journeyLine(outcome.journey, outcome.goal),
                )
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

/** "늘리기 여정 1단계 · 30분 동안 3.97km". 여정 종류를 모르는 이전 기록은 "1단계 · …"만 쓴다. */
@Composable
private fun journeyLine(
    journey: JourneyKind?,
    goal: Goal,
): String {
    val goalText = goalText(journey, goal)
    val kind =
        when (journey) {
            JourneyKind.EXTEND -> R.string.report_assessment_journey_extend
            JourneyKind.REDUCE -> R.string.report_assessment_journey_reduce
            JourneyKind.HOLD -> R.string.report_assessment_journey_hold
            null -> null
        }
    return if (kind == null) {
        stringResource(R.string.report_assessment_stage_one, goalText)
    } else {
        stringResource(R.string.report_assessment_journey_stage_one, stringResource(kind), goalText)
    }
}

@Composable
private fun goalText(
    journey: JourneyKind?,
    goal: Goal,
): String {
    val duration = goal.durationMs
    val distance = goal.distanceMeters
    val record = goal.targetTimeMs
    val time = LocalTimeFormatter.current
    return when {
        journey == JourneyKind.HOLD -> {
            stringResource(R.string.report_assessment_goal_hold, duration?.let { minutesText(it) } ?: goalKm(distance))
        }

        duration != null && distance != null -> {
            stringResource(R.string.report_assessment_goal_extend, minutesText(duration), goalKm(distance))
        }

        distance != null && record != null -> {
            stringResource(R.string.report_assessment_goal_reduce, goalKm(distance), time.elapsed(record))
        }

        goal.axis == Axis.DURATION && duration != null -> {
            minutesText(duration)
        }

        else -> {
            goalKm(distance)
        }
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

@Composable
private fun paceLine(pace: PaceRange?): String? {
    val range = pace ?: return null
    val time = LocalTimeFormatter.current
    return stringResource(R.string.report_assessment_pace, time.pace(range.fastSecPerKm), time.pace(range.slowSecPerKm))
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
