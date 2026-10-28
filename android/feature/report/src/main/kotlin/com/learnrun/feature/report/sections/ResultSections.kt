package com.learnrun.feature.report.sections

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.core.domain.report.slot.IntervalSectionModel
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.feature.report.CoachRow
import com.learnrun.feature.report.CoachTone
import com.learnrun.feature.report.R
import kotlin.math.floor
import com.learnrun.core.designsystem.R as DesignR

// 결과 화면 자리 렌더러(T043, contracts/screen-slots.md). 모델이 null이면 아무것도 그리지 않는다.
// 배치·간격은 ResultScreen이 정하고, 여기서는 자리 안 내용만 그린다.

object ResultSectionTestTags {
    const val INTERVAL = "report_section_interval"
    const val FATIGUE = "report_section_fatigue"
    const val FATIGUE_HEART_RATE = "report_section_fatigue_heart_rate"
    const val AI_FEEDBACK = "report_section_ai_feedback"
    const val XP = "report_section_xp"
}

/**
 * 007 인터벌 결과 기본 렌더러. 앱은 007 `IntervalResultSection`을 `ResultScreenSlots.intervalSection`으로 넘겨 이 기본값을 대신한다.
 * 문구는 "달성률"이고 "목표 페이스로 달린 시간"을 쓰지 않는다.
 */
@Composable
fun IntervalSlotSection(
    model: IntervalSectionModel?,
    modifier: Modifier = Modifier,
) {
    if (model == null) return
    LearnRunCard(modifier = modifier.testTag(ResultSectionTestTags.INTERVAL)) {
        SectionTitle(stringResource(R.string.report_interval_title))
        model.segments.forEachIndexed { order, bar ->
            val achievement = bar.achievement
            val value =
                when {
                    bar.excluded -> stringResource(R.string.report_interval_excluded)
                    achievement == null -> stringResource(R.string.report_interval_no_value)
                    else -> "${floorPercent(achievement)}%"
                }
            SectionBody(stringResource(R.string.report_interval_bar, order + 1, value))
        }
    }
}

/** 008 피로 구간. `state`별 문구를 그대로 보이고 심박 줄은 `heartRate`가 있을 때만 그린다. */
@Composable
fun FatigueSlotSection(
    model: FatigueSectionModel?,
    modifier: Modifier = Modifier,
) {
    if (model == null) return
    LearnRunCard(modifier = modifier.fillMaxWidth().testTag(ResultSectionTestTags.FATIGUE)) {
        CoachRow(icon = DesignR.drawable.ic_lucide_flame, label = stringResource(R.string.report_fatigue_title), tone = CoachTone.WARM) {
            val text =
                when (model.state) {
                    FatigueSectionState.NOT_EVALUATED -> model.notEvaluatedText
                    FatigueSectionState.NO_SIGNAL -> model.noSignalText
                    FatigueSectionState.HAS_SIGNAL -> model.firstSignal?.text
                    FatigueSectionState.PENDING -> stringResource(R.string.report_fatigue_pending)
                }
            text?.let { Text(text = it, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary) }
            model.heartRate?.let { line ->
                Text(
                    text = line.text,
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                    modifier = Modifier.testTag(ResultSectionTestTags.FATIGUE_HEART_RATE),
                )
            }
        }
    }
}

/** 010 AI 한 줄 피드백("코치 한마디"). HIDDEN·EXPIRED는 접고, WAITING은 작은 대기 표시만, READY는 1~2문장. */
@Composable
fun AiFeedbackSlotSection(
    slot: AiFeedbackSlot?,
    modifier: Modifier = Modifier,
) {
    when (slot?.state) {
        null, AiFeedbackState.HIDDEN, AiFeedbackState.EXPIRED, AiFeedbackState.CONSENT_OFF -> {
            return
        }

        AiFeedbackState.WAITING -> {
            CoachRow(
                icon = DesignR.drawable.ic_lucide_clock,
                label = stringResource(R.string.report_coach_ai),
                tone = CoachTone.VIOLET,
                modifier = modifier,
            ) {
                Text(
                    text = stringResource(R.string.report_ai_waiting),
                    modifier = Modifier.testTag(ResultSectionTestTags.AI_FEEDBACK),
                    style = LearnRunTheme.typography.bodySmall,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
        }

        AiFeedbackState.READY -> {
            CoachRow(
                icon = DesignR.drawable.ic_lucide_activity,
                label = stringResource(R.string.report_coach_ai),
                tone = CoachTone.VIOLET,
                modifier = modifier.testTag(ResultSectionTestTags.AI_FEEDBACK),
            ) {
                slot.sentences.forEach { SectionBody(it) }
            }
        }
    }
}

/** 012 XP 적립. 결과 머리 섬 노드 옆 보라 알약 "+N XP". 없으면 그리지 않는다. */
@Composable
fun XpBadgeLabel(
    badge: XpBadge?,
    modifier: Modifier = Modifier,
) {
    if (badge == null || badge.amount <= 0) return
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    Text(
        text = stringResource(R.string.report_xp, badge.amount),
        modifier =
            modifier
                .testTag(ResultSectionTestTags.XP)
                .keycap(shape, colors.primaryLip, LearnRunTheme.elevation.optionPrimary)
                .clip(shape)
                .background(colors.primary.brush())
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.sm),
        style = LearnRunTheme.typography.numberSmall,
        color = colors.onAccent,
    )
}

@Composable
internal fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text = text, modifier = modifier, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
}

@Composable
internal fun SectionBody(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text = text, modifier = modifier, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textStrong)
}

@Composable
internal fun LabelValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(text = label, style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textSecondary)
        Text(text = value, style = LearnRunTheme.typography.numberSmall, color = LearnRunTheme.colors.textPrimary)
    }
}

private fun floorPercent(ratio: Double): Int = floor(ratio * 100 + 1e-9).toInt()
