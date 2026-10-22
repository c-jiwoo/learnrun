package com.learnrun.feature.interval.run

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.feature.interval.R

object IntervalRunPanelTestTags {
    const val PANEL = "interval_run_panel"
    const val REMAINING = "interval_run_remaining"
    const val COUNT = "interval_run_count"
    const val ADJUSTED = "interval_run_adjusted"
    const val FINISH_CARD = "interval_run_finish_card"
}

/**
 * 006 달리기 화면이 `policyView`가 [IntervalView]일 때 꽂는 구간 카드(FR-009).
 * 구간 종류·라벨·구간 남은 시간·빠른 구간 기준 n/N·빠른 구간 목표 페이스·목표 심박(있으면)·전체 남은 시간을 보인다.
 * 피로 조정으로 늦춘 빠른 구간이면 조정 표시를, 정책이 종료를 제안했으면 종료 제안 카드를 보인다(FR-024·026).
 * 값은 IntervalPolicy가 낸 [view]를 그대로 쓰고 여기서 계산하지 않는다.
 *
 * 종료 제안 카드의 "계속"은 카드만 닫는다. 기록은 원래 이어지고 있으며, 끝내기는 006 종료 버튼으로 한다.
 * 정책은 종료 제안을 한 번만 하므로 닫은 카드를 다시 띄우지 않는다. 닫힘 여부는 패널 밖 [finishCards]에 두어
 * 006 화면이 패널을 뺐다가 다시 꽂아도 유지된다. 기본값은 앱 전체에서 쓰는 [IntervalFinishCards.Shared]다.
 */
@Composable
fun IntervalRunPanel(
    view: IntervalView,
    modifier: Modifier = Modifier,
    onContinue: () -> Unit = {},
    finishCards: IntervalFinishCards = IntervalFinishCards.Shared,
) {
    val time = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val work = view.kind == SegmentKind.FAST || view.kind == SegmentKind.RECOVERY
    LearnRunCard(modifier = modifier.fillMaxWidth().testTag(IntervalRunPanelTestTags.PANEL)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = stringResource(kindText(view.kind)), color = kindColor(view.kind), style = typography.labelSmall)
                    Text(
                        text = stringResource(R.string.interval_run_remaining),
                        color = colors.textSecondary,
                        style = typography.labelSmall,
                    )
                }
                Text(
                    text = time.elapsed(ceilToSecond(view.remainingMs)),
                    color = colors.textPrimary,
                    style = typography.numberHero,
                    maxLines = 1,
                    modifier = Modifier.padding(top = spacing.xs).testTag(IntervalRunPanelTestTags.REMAINING),
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                // 빠른·회복 구간만 "1/6"처럼 빠른 구간 기준 순번을 보인다.
                if (work && view.index > 0) {
                    Text(
                        text = stringResource(R.string.interval_run_count, view.index, view.total),
                        color = colors.accentText,
                        style = typography.numberMedium,
                        modifier = Modifier.testTag(IntervalRunPanelTestTags.COUNT),
                    )
                }
                Text(text = view.label, color = colors.textStrong, style = typography.labelSmall)
            }
        }
        SegmentTargets(view)
        Box(
            Modifier
                .padding(vertical = spacing.md)
                .fillMaxWidth()
                .height(Dp.Hairline)
                .background(colors.line),
        )
        Text(
            text = stringResource(R.string.interval_run_total_remaining, time.elapsed(ceilToSecond(view.totalRemainingMs))),
            color = colors.textSecondary,
            style = typography.caption,
        )
        if (view.finishSuggested && !finishCards.isClosed(view.finishSuggestedAt)) {
            FinishSuggestionCard(
                onContinue = {
                    finishCards.close(view.finishSuggestedAt)
                    onContinue()
                },
            )
        }
    }
}

/** 빠른 구간 목표 페이스·조정 표시·목표 심박. 하나도 없으면 비운다. */
@Composable
private fun SegmentTargets(view: IntervalView) {
    val time = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    if (view.targetPace == null && !view.adjusted && view.targetHeartRate == null) return
    Column(modifier = Modifier.padding(top = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        view.targetPace?.let { pace ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.interval_run_target_pace, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                    color = colors.accentText,
                    style = typography.label,
                )
                if (view.adjusted) AdjustedTag()
            }
        }
        if (view.targetPace == null && view.adjusted) AdjustedTag()
        view.targetHeartRate?.let { heartRate ->
            Text(
                text = stringResource(R.string.interval_run_target_heart_rate, heartRate.first, heartRate.last),
                color = colors.textStrong,
                style = typography.bodySmall,
            )
        }
    }
}

@Composable
private fun AdjustedTag() {
    LearnRunTag(
        text = stringResource(R.string.interval_run_adjusted),
        tone = LearnRunTagTone.WARNING,
        modifier = Modifier.testTag(IntervalRunPanelTestTags.ADJUSTED),
    )
}

@Composable
private fun FinishSuggestionCard(onContinue: () -> Unit) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            Modifier
                .padding(top = spacing.md)
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.warningBackground)
                .padding(horizontal = spacing.section, vertical = spacing.md)
                .testTag(IntervalRunPanelTestTags.FINISH_CARD),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(text = stringResource(R.string.interval_run_finish_title), color = colors.warningText, style = LearnRunTheme.typography.title)
        Text(
            text = stringResource(R.string.interval_run_finish_body),
            color = colors.warningText,
            style = LearnRunTheme.typography.bodySmall,
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.interval_run_finish_continue),
            onClick = onContinue,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.padding(top = spacing.xxs),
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

// 구간 색은 밝아서 글자에는 같은 계열의 읽히는 글자색을 쓴다.
@Composable
private fun kindColor(kind: SegmentKind): Color =
    when (kind) {
        SegmentKind.FAST -> LearnRunTheme.colors.accentText
        SegmentKind.RECOVERY -> LearnRunTheme.colors.successText
        SegmentKind.WARMUP, SegmentKind.COOLDOWN -> LearnRunTheme.colors.textSecondary
    }

// 남은 시간은 올림해 구간이 끝나기 전에 0:00이 보이지 않게 한다.
private fun ceilToSecond(ms: Long): Long = (ms.coerceAtLeast(0) + SECOND_MS - 1) / SECOND_MS * SECOND_MS

private const val SECOND_MS = 1_000L
