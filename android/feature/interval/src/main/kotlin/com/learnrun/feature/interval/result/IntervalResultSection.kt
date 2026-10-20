package com.learnrun.feature.interval.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.feature.interval.IntervalDimens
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
    val walkRun = summary.variant == IntervalVariant.WALK_RUN
    // 휴대폰+워치 기록만 최대 심박이 있다(data-model 4절).
    val watch = summary.maxHeartRate != null
    val work = intervals.filter { it.kind == SegmentKind.FAST || it.kind == SegmentKind.RECOVERY }.sortedBy { it.index }
    Card(
        modifier = modifier.fillMaxWidth().testTag(IntervalResultSectionTestTags.SECTION),
        shape = RoundedCornerShape(IntervalDimens.largeCardRadius),
    ) {
        Column(
            modifier = Modifier.padding(IntervalDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap),
        ) {
            Text(text = stringResource(R.string.interval_result_title), style = MaterialTheme.typography.titleMedium)
            work.forEach { interval ->
                val repetition = work.count { it.kind == interval.kind && it.index <= interval.index }
                SegmentBar(
                    interval = interval,
                    label = stringResource(barLabelOf(interval.kind, walkRun), repetition),
                    watch = watch,
                    heartRateFilling = heartRateFilling,
                )
            }
            HorizontalDivider()
            SummaryRow(
                stringResource(if (walkRun) R.string.interval_result_run_average else R.string.interval_result_fast_average),
                percentText(summary.fastAverageRatio),
            )
            SummaryRow(
                stringResource(if (walkRun) R.string.interval_result_walk_average else R.string.interval_result_recovery_average),
                percentText(summary.recoveryAverageRatio),
            )
            SummaryRow(stringResource(R.string.interval_result_pass_label), passText(summary.passed))
            notJudgedNotice(summary)?.let { notice ->
                Text(
                    text = stringResource(notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
    Column(modifier = Modifier.testTag(IntervalResultSectionTestTags.bar(interval.index))) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            val ratio = interval.inRangeTimeRatio
            when {
                // FR-022: 제외 구간은 막대 대신 "판정 제외"를 보인다.
                interval.excluded -> {
                    Text(
                        text = stringResource(R.string.interval_result_excluded),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ratio != null -> {
                    LinearProgressIndicator(progress = { ratio.toFloat() }, modifier = Modifier.weight(1f))
                    Text(text = percentText(ratio), style = MaterialTheme.typography.bodyMedium)
                }

                // 달리지 않은 구간(PLANNED)은 막대 없이 빈 값으로 둔다.
                else -> {
                    Text(
                        text = stringResource(R.string.interval_result_no_value),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 판정 제외 구간에도 심박 비율을 보인다. 제외는 GPS·멈춤 때문이고 심박 분모는 구간 이동 시간이라 무관하다(data-model 3절).
            if (watch && interval.startedAt != null) {
                heartRateText(interval.inHeartRateRangeRatio, heartRateFilling)?.let { text ->
                    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (interval.adjusted) AdjustedRow(interval)
    }
}

@Composable
private fun AdjustedRow(interval: Interval) {
    Row(horizontalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap)) {
        Text(
            text = stringResource(R.string.interval_result_adjusted),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
        // 피로 조정은 목표가 바뀌고, 과강도로 끊은 구간은 목표가 그대로라 목표를 따로 보이지 않는다.
        val pace = interval.targetPace
        if (pace != null && pace != interval.originalTargetPace) {
            val time = LocalTimeFormatter.current
            Text(
                text = stringResource(R.string.interval_result_adjusted_target, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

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
