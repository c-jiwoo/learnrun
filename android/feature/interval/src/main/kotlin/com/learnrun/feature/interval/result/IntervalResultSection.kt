package com.learnrun.feature.interval.result

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.feature.interval.R
import kotlin.math.roundToInt

object IntervalResultSectionTestTags {
    const val SECTION = "interval_result_section"

    /** 빠른·회복 구간 한 줄. [index]는 001 `Interval.index`다. */
    fun bar(index: Int): String = "interval_result_bar_$index"
}

/**
 * 009 결과 화면 인터벌 섹션(FR-020~022, contracts/interval-result.md "009 인터벌 섹션").
 * 위치는 009가 정하고 내용은 여기서 정한다. 평균·통과는 [summary]에 저장된 값을 그대로 보이고 다시 계산하지 않는다.
 * [heartRateFilling]은 013이 끊긴 심박을 보충하는 중인지다. 그동안 심박 비율이 null인 구간은 "심박 채우는 중"을 보인다.
 */
@Composable
fun IntervalResultSection(
    intervals: List<Interval>,
    summary: IntervalSummary,
    modifier: Modifier = Modifier,
    heartRateFilling: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val walkRun = summary.variant == IntervalVariant.WALK_RUN
    // 휴대폰+워치 기록만 최대 심박이 있다(data-model 4절).
    val watch = summary.maxHeartRate != null
    val work = intervals.filter { it.kind == SegmentKind.FAST || it.kind == SegmentKind.RECOVERY }.sortedBy { it.index }
    LearnRunCard(modifier = modifier.fillMaxWidth().testTag(IntervalResultSectionTestTags.SECTION)) {
        Text(text = stringResource(R.string.interval_result_title), color = colors.textPrimary, style = LearnRunTheme.typography.title)
        HorizontalDivider(modifier = Modifier.padding(top = spacing.md), color = colors.line)
        Column(modifier = Modifier.padding(top = spacing.sm)) {
            work.forEach { interval ->
                val repetition = work.count { it.kind == interval.kind && it.index <= interval.index }
                SegmentBar(
                    interval = interval,
                    label = stringResource(barLabelOf(interval.kind, walkRun), repetition),
                    watch = watch,
                    heartRateFilling = heartRateFilling,
                )
            }
        }
        Column(
            modifier =
                Modifier
                    .padding(top = spacing.md)
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.field)
                    .padding(horizontal = spacing.section, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            SummaryRow(
                stringResource(if (walkRun) R.string.interval_result_run_average else R.string.interval_result_fast_average),
                percentText(summary.fastAverageRatio),
            )
            SummaryRow(
                stringResource(if (walkRun) R.string.interval_result_walk_average else R.string.interval_result_recovery_average),
                percentText(summary.recoveryAverageRatio),
            )
            SummaryRow(stringResource(R.string.interval_result_pass_label), passText(summary.passed), passColor(summary.passed))
            notJudgedNotice(summary)?.let { notice ->
                Text(text = stringResource(notice), color = colors.textSecondary, style = LearnRunTheme.typography.caption)
            }
        }
    }
}

@Composable
private fun SegmentBar(
    interval: Interval,
    label: String,
    watch: Boolean,
    heartRateFilling: Boolean,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val ratio = interval.inRangeTimeRatio
    val time = LocalTimeFormatter.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = spacing.sm).testTag(IntervalResultSectionTestTags.bar(interval.index)),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 구간 이름은 빠른 구간이면 주요 색 알약, 회복 구간이면 옅은 알약에 쓴다.
            val fast = interval.kind == SegmentKind.FAST
            Text(
                text = label,
                color = if (fast) colors.primaryText else colors.textStrong,
                style = typography.labelSmall,
                maxLines = 1,
                modifier =
                    Modifier
                        .widthIn(min = LearnRunTheme.sizes.choiceTile)
                        .clip(LearnRunTheme.shapes.badge)
                        .background(if (fast) colors.surfaceTint else colors.surfaceSunken)
                        .padding(horizontal = spacing.sm, vertical = spacing.xxs),
            )
            Text(
                text = interval.averagePaceSecPerKm?.let(time::pace) ?: stringResource(R.string.interval_result_no_value),
                color = colors.textPrimary,
                style = typography.numberSmall,
                maxLines = 1,
                modifier = Modifier.widthIn(min = LearnRunTheme.sizes.iconTile),
            )
            Box(Modifier.weight(1f)) {
                if (!interval.excluded && ratio != null) RatioBar(ratio, barColorOf(interval.kind))
            }
            // 판정 제외 구간에도 심박 비율을 보인다. 제외는 GPS·멈춤 때문이고 심박 분모는 구간 이동 시간이라 무관하다(data-model 3절).
            if (watch && interval.startedAt != null) {
                heartRateText(interval.inHeartRateRangeRatio, heartRateFilling)?.let { text ->
                    Text(text = text, color = colors.textSecondary, style = typography.caption)
                }
            }
            when {
                // FR-022: 제외 구간은 막대 대신 "판정 제외"를 보인다.
                interval.excluded -> {
                    Text(
                        text = stringResource(R.string.interval_result_excluded),
                        color = colors.textSecondary,
                        style = typography.labelSmall,
                    )
                }

                ratio != null -> {
                    Text(text = percentText(ratio), color = colors.textPrimary, style = typography.numberSmall)
                }

                // 달리지 않은 구간(PLANNED)은 막대 없이 빈 값으로 둔다.
                else -> {
                    Text(
                        text = stringResource(R.string.interval_result_no_value),
                        color = colors.textDisabled,
                        style = typography.numberSmall,
                    )
                }
            }
        }
        if (interval.adjusted) AdjustedRow(interval)
    }
}

/** 목표 범위 안에 있던 비율 막대. 오목한 홈 위에 구간 색을 채운다. */
@Composable
private fun RatioBar(
    ratio: Double,
    color: Color,
) {
    val shape = LearnRunTheme.shapes.pill
    Box(
        Modifier
            .fillMaxWidth()
            .height(LearnRunTheme.sizes.runProgressBar)
            .clip(shape)
            .background(LearnRunTheme.colors.surfaceSunken),
    ) {
        Box(
            Modifier
                .fillMaxWidth(ratio.toFloat().coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(shape)
                .background(color),
        )
    }
}

@Composable
private fun AdjustedRow(interval: Interval) {
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        LearnRunTag(text = stringResource(R.string.interval_result_adjusted), tone = LearnRunTagTone.WARNING)
        // 피로 조정은 목표가 바뀌고, 과강도로 끊은 구간은 목표가 그대로라 목표를 따로 보이지 않는다.
        val pace = interval.targetPace
        if (pace != null && pace != interval.originalTargetPace) {
            val time = LocalTimeFormatter.current
            Text(
                text = stringResource(R.string.interval_result_adjusted_target, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                color = LearnRunTheme.colors.textSecondary,
                style = LearnRunTheme.typography.caption,
            )
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    valueColor: Color = LearnRunTheme.colors.textPrimary,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = LearnRunTheme.colors.textStrong,
            style = LearnRunTheme.typography.labelSmall,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, color = valueColor, style = LearnRunTheme.typography.label)
    }
}

@Composable
private fun passColor(passed: Boolean?): Color =
    when (passed) {
        true -> LearnRunTheme.colors.successText
        false -> LearnRunTheme.colors.cautionText
        null -> LearnRunTheme.colors.textSecondary
    }

// 빠른 구간은 인터벌 빠른 색, 회복 구간은 쉬운 구간 색으로 채운다.
@Composable
private fun barColorOf(kind: SegmentKind): Color =
    if (kind == SegmentKind.FAST) LearnRunTheme.colors.intervalFast else LearnRunTheme.colors.intervalEasy

// 심박 비율이 있으면 비율, 없고 013 보충 중이면 "심박 채우는 중", 끝내 못 채웠으면 빈칸(null).
@Composable
private fun heartRateText(
    ratio: Double?,
    filling: Boolean,
): String? =
    when {
        ratio != null -> stringResource(R.string.interval_result_heart_rate, ratio.percent())
        filling -> stringResource(R.string.interval_result_heart_rate_filling)
        else -> null
    }

@Composable
private fun percentText(ratio: Double?): String =
    if (ratio == null) {
        stringResource(R.string.interval_result_no_value)
    } else {
        stringResource(R.string.interval_result_percent, ratio.percent())
    }

@Composable
private fun passText(passed: Boolean?): String =
    stringResource(
        when (passed) {
            true -> R.string.interval_result_passed
            false -> R.string.interval_result_failed
            null -> R.string.interval_result_not_judged
        },
    )

// passed=null 사유. 미완료가 먼저고, 완료인데 판정 불가면 제외 구간 안내다.
private fun notJudgedNotice(summary: IntervalSummary): Int? =
    when {
        summary.passed != null -> null
        summary.completed != true -> R.string.interval_result_unfinished_notice
        else -> R.string.interval_result_excluded_notice
    }

private fun barLabelOf(
    kind: SegmentKind,
    walkRun: Boolean,
): Int =
    when {
        kind == SegmentKind.FAST && walkRun -> R.string.interval_result_run_bar
        kind == SegmentKind.FAST -> R.string.interval_result_fast_bar
        walkRun -> R.string.interval_result_walk_bar
        else -> R.string.interval_result_recovery_bar
    }

private fun Double.percent(): Int = (this * PERCENT).roundToInt()

private const val PERCENT = 100
