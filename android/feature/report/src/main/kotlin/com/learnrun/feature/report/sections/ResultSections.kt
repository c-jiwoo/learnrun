package com.learnrun.feature.report.sections

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import com.learnrun.core.designsystem.component.LearnRunAiReportPanel
import com.learnrun.core.designsystem.component.LearnRunAiReportSections
import com.learnrun.core.designsystem.component.LearnRunAiSection
import com.learnrun.core.designsystem.component.LearnRunAiSectionTone
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.feature.report.CoachRow
import com.learnrun.feature.report.CoachTone
import com.learnrun.feature.report.R
import com.learnrun.core.designsystem.R as DesignR

// 결과 화면 자리 렌더러(T043, contracts/screen-slots.md). 모델이 null이면 아무것도 그리지 않는다.
// 배치·간격은 ResultScreen이 정하고, 여기서는 자리 안 내용만 그린다.

object ResultSectionTestTags {
    const val FATIGUE = "report_section_fatigue"
    const val FATIGUE_HEART_RATE = "report_section_fatigue_heart_rate"
    const val AI_FEEDBACK = "report_section_ai_feedback"
    const val XP = "report_section_xp"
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

/**
 * 010 AI 피드백("코치 한마디"). 대기는 세 칸 최대 높이로 자리를 잡고, 완료는 그 높이 안에서 내용 높이로 줄인다(018 T116). HIDDEN·EXPIRED는 접는다.
 * 대기는 작은 대기 표시, 완료는 018 세 칸("잘한 점 → 아쉬운 점 → 다음엔")이다. 세 칸이 없는 010 문장형 결과는 칸 이름 없이 문장만 그린다(018 FR-008).
 */
@Composable
fun AiFeedbackSlotSection(
    slot: AiFeedbackSlot?,
    modifier: Modifier = Modifier,
    onHelpful: (() -> Unit)? = null,
) {
    // 이 화면에서 대기 자리를 본 뒤 완료되면 대기 높이에서 내용 높이로 줄인다. 처음부터 완료면 바로 내용 높이로 그린다.
    val waited = remember { mutableStateOf(false) }
    when (slot?.state) {
        null, AiFeedbackState.HIDDEN, AiFeedbackState.EXPIRED, AiFeedbackState.CONSENT_OFF -> {
            return
        }

        AiFeedbackState.WAITING -> {
            LearnRunAiReportPanel(
                modifier = modifier.testTag(ResultSectionTestTags.AI_FEEDBACK),
                title = stringResource(R.string.report_coach_ai),
                icon = DesignR.drawable.ic_lucide_clock,
            ) {
                LaunchedEffect(Unit) { waited.value = true }
                FixedAiFeedbackContent {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(LearnRunTheme.shapes.badge)
                            .background(LearnRunTheme.colors.surface)
                            .padding(LearnRunTheme.spacing.md),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = stringResource(R.string.report_ai_waiting),
                            style = LearnRunTheme.typography.bodySmall,
                            color = LearnRunTheme.colors.textSecondary,
                        )
                    }
                }
            }
        }

        AiFeedbackState.READY -> {
            LearnRunAiReportPanel(
                modifier = modifier.testTag(ResultSectionTestTags.AI_FEEDBACK),
                title = stringResource(R.string.report_coach_ai),
                icon = DesignR.drawable.ic_lucide_activity,
            ) {
                FixedAiFeedbackContent(fitContent = true, shrinkFromReserved = waited.value) {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
                    ) {
                        val sections = slot.sections
                        if (sections != null) {
                            AiReportSections(sections)
                        } else {
                            LearnRunAiReportSections(slot.sentences.map { LearnRunAiSection(label = null, text = it) })
                        }
                        LearnRunTextButton(
                            text = stringResource(R.string.report_ai_helpful),
                            onClick = { onHelpful?.invoke() },
                            modifier = Modifier.align(Alignment.End),
                            enabled = !slot.helpful && slot.feedbackId != null && onHelpful != null,
                        )
                    }
                }
            }
        }
    }
}

/** 018 세 칸. 칸 이름과 순서는 고정이다(FR-006). 이름 알약은 잘한 점 초록, 아쉬운 점 노랑, 다음엔 파랑이고 "다음엔" 본문을 굵게 쓴다. */
@Composable
private fun AiReportSections(sections: ReportSections) {
    LearnRunAiReportSections(
        listOf(
            LearnRunAiSection(stringResource(R.string.report_ai_section_good), sections.good, LearnRunAiSectionTone.GOOD),
            LearnRunAiSection(stringResource(R.string.report_ai_section_shortfall), sections.shortfall, LearnRunAiSectionTone.SHORTFALL),
            LearnRunAiSection(
                label = stringResource(R.string.report_ai_section_next),
                text = sections.next,
                tone = LearnRunAiSectionTone.NEXT,
                emphasized = true,
            ),
        ),
    )
}

/**
 * 018 세 칸(칸 이름 3개 + 칸당 90자 본문 3개)과 반응 버튼을 먼저 측정해 최대 높이를 정한다(018 research R3). 예약용 내용은 배치하지 않는다.
 * 대기([fitContent]=false)는 이 높이를 그대로 쓰고, 완료([fitContent]=true)는 이 높이 안에서 내용 높이만 쓴다(018 T116). 그래서 완료로 바뀔 때
 * 카드는 커지지 않고, 아래 항목은 위로만 움직인다. [shrinkFromReserved]면 최대 높이에서 내용 높이로 애니메이션으로 줄인다.
 * 기준 본문은 공백 없는 90자다. 한국어는 음절 사이에서도 줄을 바꾸므로 띄어 쓴 90자는 이보다 줄이 늘지 않는다
 * (`ResultSectionsTest`가 좁은 화면·큰 글씨에서 띄어 쓴 세 칸이 카드 안에 다 들어가는지 확인한다). 010 문장형(최대 2문장·각 60자)도 이 높이 안에 들어간다.
 * 화면 폭·글꼴 배율이 같으면 실제 문장 길이와 무관하게 높이가 같고, 폭·배율이 바뀌면 다시 잰다. 그래도 넘치는 내용은 높이를 바꾸지 않고 안에서 스크롤한다.
 * SubcomposeLayout은 intrinsic 측정을 지원하지 않으므로 `IntrinsicSize`를 쓰는 부모 안에 넣지 않는다.
 */
@Composable
private fun FixedAiFeedbackContent(
    fitContent: Boolean = false,
    shrinkFromReserved: Boolean = false,
    content: @Composable () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val shrink = LearnRunTheme.motion.medium
    // 0이면 최대 높이, 1이면 내용 높이.
    val progress = remember { Animatable(if (fitContent && shrinkFromReserved) 0f else 1f) }
    if (fitContent) {
        LaunchedEffect(Unit) { progress.animateTo(1f, shrink.tween()) }
    }
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val reserved =
            subcompose("reservation") {
                Column(Modifier.fillMaxWidth().clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    AiReportSections(AI_REFERENCE_SECTIONS)
                    LearnRunTextButton(
                        text = stringResource(R.string.report_ai_helpful),
                        onClick = {},
                        modifier = Modifier.align(Alignment.End),
                        enabled = false,
                    )
                }
            }.single().measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val height = constraints.constrainHeight(reserved.height)
        if (!fitContent) {
            val visible = subcompose("content", content).single().measure(constraints.copy(minHeight = height, maxHeight = height))
            return@SubcomposeLayout layout(visible.width, height) { visible.placeRelative(0, 0) }
        }
        val visible = subcompose("content", content).single().measure(constraints.copy(minHeight = 0, maxHeight = height))
        val shown = (height + (visible.height - height) * progress.value).toInt()
        layout(visible.width, shown) { visible.placeRelative(0, 0) }
    }
}

// 서버 검사 상한(learnrun.feedback.report.max-section-length 기본값)과 같다.
private const val AI_MAX_SECTION_LENGTH = 90
private val AI_REFERENCE_SECTION = "가".repeat(AI_MAX_SECTION_LENGTH)
private val AI_REFERENCE_SECTIONS = ReportSections(AI_REFERENCE_SECTION, AI_REFERENCE_SECTION, AI_REFERENCE_SECTION)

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

/** 결과 화면·기록 상세 카드 제목. i 버튼 있는 카드 제목([com.learnrun.core.designsystem.component.LearnRunInfoCardTitle])과 같은 크기다. */
@Composable
internal fun CardTitle(text: String) {
    Text(text = text, style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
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
