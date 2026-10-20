package com.learnrun.feature.interval.run

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.feature.interval.R

object IntervalRunPanelTestTags {
    const val PANEL = "interval_run_panel"
    const val REMAINING = "interval_run_remaining"
    const val COUNT = "interval_run_count"
}

/**
 * 006 달리기 화면이 `policyView`가 [IntervalView]일 때 큰 숫자 영역 대신 꽂는 조각(FR-009).
 * 구간 종류·라벨·구간 남은 시간·빠른 구간 기준 n/N·빠른 구간 목표 페이스·목표 심박(있으면)·전체 남은 시간을 보인다.
 * 값은 IntervalPolicy가 낸 [view]를 그대로 쓰고 여기서 계산하지 않는다.
 */
@Composable
fun IntervalRunPanel(
    view: IntervalView,
    modifier: Modifier = Modifier,
) {
    val time = LocalTimeFormatter.current
    val work = view.kind == SegmentKind.FAST || view.kind == SegmentKind.RECOVERY
    Column(
        modifier = modifier.fillMaxWidth().padding(IntervalRunDimens.screenPadding).testTag(IntervalRunPanelTestTags.PANEL),
        verticalArrangement = Arrangement.spacedBy(IntervalRunDimens.itemGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(IntervalRunDimens.itemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(kindText(view.kind)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            // 빠른·회복 구간만 "1/6"처럼 빠른 구간 기준 순번을 보인다.
            if (work && view.index > 0) {
                Text(
                    text = stringResource(R.string.interval_run_count, view.index, view.total),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.testTag(IntervalRunPanelTestTags.COUNT),
                )
            }
        }
        Text(text = view.label, style = MaterialTheme.typography.headlineMedium)
        Text(
            text = time.elapsed(ceilToSecond(view.remainingMs)),
            style = LearnRunTextStyles.metricLarge,
            modifier = Modifier.testTag(IntervalRunPanelTestTags.REMAINING),
        )
        Text(
            text = stringResource(R.string.interval_run_remaining),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        view.targetPace?.let { pace ->
            Text(
                text = stringResource(R.string.interval_run_target_pace, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        view.targetHeartRate?.let { heartRate ->
            Text(
                text = stringResource(R.string.interval_run_target_heart_rate, heartRate.first, heartRate.last),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Text(
            text = stringResource(R.string.interval_run_total_remaining, time.elapsed(ceilToSecond(view.totalRemainingMs))),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun kindText(kind: SegmentKind): Int =
    when (kind) {
        SegmentKind.WARMUP -> R.string.interval_run_kind_warmup
        SegmentKind.FAST -> R.string.interval_run_kind_fast
        SegmentKind.RECOVERY -> R.string.interval_run_kind_recovery
        SegmentKind.COOLDOWN -> R.string.interval_run_kind_cooldown
    }

// 남은 시간은 올림해 구간이 끝나기 전에 0:00이 보이지 않게 한다.
private fun ceilToSecond(ms: Long): Long = (ms.coerceAtLeast(0) + SECOND_MS - 1) / SECOND_MS * SECOND_MS

private const val SECOND_MS = 1_000L

// DESIGN.md 간격 표의 값. core:designsystem에 간격 토큰이 생기면 그쪽으로 옮긴다.
private object IntervalRunDimens {
    // 화면 좌우 여백
    val screenPadding = 20.dp

    // 요소 사이
    val itemGap = 8.dp
}
