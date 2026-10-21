package com.learnrun.feature.interval.run

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.feature.interval.IntervalDimens
import com.learnrun.feature.interval.R

object IntervalRunPanelTestTags {
    const val PANEL = "interval_run_panel"
    const val REMAINING = "interval_run_remaining"
    const val COUNT = "interval_run_count"
    const val ADJUSTED = "interval_run_adjusted"
    const val FINISH_CARD = "interval_run_finish_card"
}

/**
 * 006 달리기 화면이 `policyView`가 [IntervalView]일 때 큰 숫자 영역 대신 꽂는 조각(FR-009).
 * 구간 종류·라벨·구간 남은 시간·빠른 구간 기준 n/N·빠른 구간 목표 페이스·목표 심박(있으면)·전체 남은 시간을 보인다.
 * 피로 조정으로 늦춘 빠른 구간이면 조정 표시를, 정책이 종료를 제안했으면 종료 제안 카드를 보인다(FR-024·026).
 * 값은 IntervalPolicy가 낸 [view]를 그대로 쓰고 여기서 계산하지 않는다.
 *
 * 종료 제안 카드의 "계속"은 카드만 닫는다. 기록은 원래 이어지고 있으며, 끝내기는 006 종료 버튼으로 한다.
 * 정책은 종료 제안을 한 번만 하므로 닫은 카드를 다시 띄우지 않는다.
 */
@Composable
fun IntervalRunPanel(
    view: IntervalView,
    modifier: Modifier = Modifier,
    onContinue: () -> Unit = {},
) {
    val time = LocalTimeFormatter.current
    var finishCardClosed by rememberSaveable { mutableStateOf(false) }
    val work = view.kind == SegmentKind.FAST || view.kind == SegmentKind.RECOVERY
    Column(
        modifier = modifier.fillMaxWidth().padding(IntervalDimens.screenPadding).testTag(IntervalRunPanelTestTags.PANEL),
        verticalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap),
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
        if (view.adjusted) {
            Text(
                text = stringResource(R.string.interval_run_adjusted),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.testTag(IntervalRunPanelTestTags.ADJUSTED),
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
        if (view.finishSuggested && !finishCardClosed) {
            FinishSuggestionCard(
                onContinue = {
                    finishCardClosed = true
                    onContinue()
                },
            )
        }
    }
}

@Composable
private fun FinishSuggestionCard(onContinue: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(IntervalRunPanelTestTags.FINISH_CARD),
        shape = RoundedCornerShape(IntervalDimens.smallCardRadius),
    ) {
        Column(
            modifier = Modifier.padding(IntervalDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap),
        ) {
            Text(text = stringResource(R.string.interval_run_finish_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.interval_run_finish_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LearnRunSecondaryButton(text = stringResource(R.string.interval_run_finish_continue), onClick = onContinue)
        }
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
