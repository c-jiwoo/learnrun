package com.learnrun.feature.interval.run

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.feature.interval.R
import java.util.Locale
import kotlin.math.roundToInt

object IntervalRunPanelTestTags {
    const val PANEL = "interval_run_panel"
    const val REMAINING = "interval_run_remaining"
    const val COUNT = "interval_run_count"
    const val ADJUSTED = "interval_run_adjusted"
    const val FINISH_CARD = "interval_run_finish_card"
}

/**
 * 006 달리기 화면이 `policyView`가 [IntervalView]일 때 꽂는 구간 카드(FR-009). 달리기 화면은 이 카드가 있으면 남은 시간 카드를 숨긴다.
 * 구간 이름·구간 남은 시간·빠른 구간 기준 n/N·오늘 구간 띠·전체 남은 시간·목표 심박(있으면)을 보인다.
 * 빠른 구간 목표 페이스는 달리기 화면 페이스 카드가 보인다.
 * 피로 조정으로 늦춘 빠른 구간이면 조정 표시를, 정책이 종료를 제안했으면 종료 제안 카드를 보인다(FR-024·026).
 * 구간 값은 IntervalPolicy가 낸 [view]를 그대로 쓰고, 오늘 구간 목록은 [segments](null이면 [IntervalDemo])로 받는다.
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
    segments: List<IntervalStripSegment>? = null,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val plan = segments ?: IntervalDemo.segments
    val work = view.kind == SegmentKind.FAST || view.kind == SegmentKind.RECOVERY
    val minutes = plan.getOrNull(view.segmentIndex)?.minutes
    LearnRunCard(
        modifier = modifier.fillMaxWidth().testTag(IntervalRunPanelTestTags.PANEL),
        // 시안 카드 여백(위 15·아래 14)에 맞춘다. 숫자 상자가 시안 줄 높이보다 커서 위아래를 조금 줄인다.
        contentPadding = PaddingValues(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.md, bottom = spacing.md),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.interval_run_header, view.label),
                    color = kindColor(view.kind),
                    style = typography.labelSmall,
                )
                NumberText(
                    text = clock(view.remainingMs),
                    color = colors.textPrimary,
                    style = typography.numberHero,
                    modifier = Modifier.padding(top = spacing.xxs).testTag(IntervalRunPanelTestTags.REMAINING),
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                // 빠른·회복 구간만 "1 / 6"처럼 빠른 구간 기준 순번을 보인다.
                if (work && view.index > 0) {
                    NumberText(
                        text =
                            buildAnnotatedString {
                                append(view.index.toString())
                                withStyle(SpanStyle(color = colors.textDisabled, fontSize = typography.numberSmall.fontSize)) {
                                    append(stringResource(R.string.interval_run_count_total, view.total))
                                }
                            },
                        color = colors.accentText,
                        style = typography.numberTitle,
                        modifier = Modifier.testTag(IntervalRunPanelTestTags.COUNT),
                    )
                }
                Text(
                    text =
                        when {
                            !work -> stringResource(kindText(view.kind))
                            minutes != null -> stringResource(R.string.interval_run_segment_length, view.label, minutes)
                            else -> view.label
                        },
                    color = colors.textSecondary,
                    style = typography.micro,
                )
                if (view.adjusted) AdjustedTag()
            }
        }
        SegmentStrip(plan, view, Modifier.padding(top = spacing.xxs + spacing.xs))
        Row(modifier = Modifier.fillMaxWidth().padding(top = spacing.xxs)) {
            Text(
                text = stringResource(R.string.interval_run_total_remaining, clock(view.totalRemainingMs)),
                color = colors.textSecondary,
                style = typography.caption,
                modifier = Modifier.weight(1f),
            )
            Text(text = clock(plan.sumOf { it.minutes } * MINUTE_MS), color = colors.textSecondary, style = typography.caption)
        }
        view.targetHeartRate?.let { heartRate ->
            Text(
                text = stringResource(R.string.interval_run_target_heart_rate, heartRate.first, heartRate.last),
                color = colors.textStrong,
                style = typography.bodySmall,
                modifier = Modifier.padding(top = spacing.sm),
            )
        }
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

/**
 * 오늘 구간 띠. 칸 폭은 구간 길이에 비례한다. 지난 구간은 진하게, 지금 구간은 지난 만큼 파랗게 채우고, 남은 구간은 옅게 그린다.
 * 지금 구간은 [IntervalView.segmentIndex]다.
 */
@Composable
private fun SegmentStrip(
    plan: List<IntervalStripSegment>,
    view: IntervalView,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val current = view.segmentIndex
    val currentMs = plan.getOrNull(current)?.minutes?.times(MINUTE_MS)
    val done = if (currentMs == null || currentMs <= 0) 0f else (1f - view.remainingMs.toFloat() / currentMs).coerceIn(0f, 1f)
    Row(
        modifier = modifier.fillMaxWidth().height(LearnRunTheme.sizes.runProgressBar),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
    ) {
        plan.forEachIndexed { index, segment ->
            val (past, todo) =
                when (segment.kind) {
                    SegmentKind.FAST -> colors.intervalFastDone to colors.intervalFastTodo
                    SegmentKind.RECOVERY -> colors.intervalEasyDone to colors.intervalEasyTodo
                    SegmentKind.WARMUP, SegmentKind.COOLDOWN -> colors.intervalWarmupDone to colors.intervalWarmupTodo
                }
            Box(
                Modifier
                    .weight(segment.minutes.toFloat())
                    .fillMaxHeight()
                    .clip(LearnRunTheme.shapes.swatch)
                    .background(
                        when {
                            index < current -> past
                            index == current -> colors.intervalCurrentTodo
                            else -> todo
                        },
                    ),
            ) {
                if (index == current && done > 0f) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(colors.paceInRange.line))
                }
            }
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

// 남은 시간은 올림해 구간이 끝나기 전에 00:00이 보이지 않게 한다. 01:00, 26:00.
private fun clock(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) + SECOND_MS - 1) / SECOND_MS
    return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
}

private const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60_000L

// 큰 숫자 한 줄이 차지하는 높이(글자 크기 대비). 디오라마 시안 `.big`의 line-height다.
private const val NUMBER_LINE_RATIO = 0.92f

/** 큰 숫자 한 줄. 글자 상자를 토큰 줄 높이(글자 크기의 0.92배까지)로 맞춘다(006 달리기 화면 NumberText와 같은 규칙). */
@Composable
private fun NumberText(
    text: AnnotatedString,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = color,
        style = style,
        modifier =
            modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val token = if (style.lineHeight.isSp) style.lineHeight.toPx() else placeable.height.toFloat()
                val line = minOf(token, style.fontSize.toPx() * NUMBER_LINE_RATIO).roundToInt()
                val height = minOf(placeable.height, line)
                layout(placeable.width, height) { placeable.place(0, -(placeable.height - height) / 2) }
            },
    )
}

@Composable
private fun NumberText(
    text: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
) = NumberText(AnnotatedString(text), color, style, modifier)
