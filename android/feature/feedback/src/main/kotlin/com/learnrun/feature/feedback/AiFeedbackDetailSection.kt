package com.learnrun.feature.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunLabeledText
import com.learnrun.core.designsystem.component.LearnRunLabeledTexts
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.designsystem.R as DesignR

object AiFeedbackDetailTestTags {
    const val SECTION = "feedback_detail_section"
}

/**
 * 011 기록 상세 AI 자리(T035). `Ready`면 결과 화면 15초와 상관없이 문장만 보여 주고, 버튼은 없다. 그 밖의 상태는 자리를 그리지 않는다.
 * 018 세 칸 결과는 "잘한 점 → 아쉬운 점 → 다음엔" 칸 이름과 함께, 018 전에 만든 문장형 결과는 칸 이름 없이 문장만 그린다(018 FR-007·FR-008).
 * 011 화면은 `FeedbackRepository.observe(runId)`를 모아 [view]로 넘긴다. 이 화면은 요청·polling·반응 기록을 하지 않는다(FR-003).
 */
@Composable
fun AiFeedbackDetailSection(
    view: FeedbackView?,
    modifier: Modifier = Modifier,
) {
    if (view !is FeedbackView.Ready) return
    val sections = view.sections
    if (sections == null && view.sentences.isEmpty()) return
    val colors = LearnRunTheme.colors
    LearnRunCard(modifier = modifier.fillMaxWidth().testTag(AiFeedbackDetailTestTags.SECTION)) {
        // 결과 화면 코치 카드의 "코치 한마디" 줄과 같은 모양이다.
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            LearnRunSoftIconTile(
                icon = DesignR.drawable.ic_lucide_activity,
                background = colors.surfaceTint,
                lip = colors.cardLip,
                tint = colors.accentText,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                Text(
                    text = stringResource(R.string.feedback_coach_label),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.accentText,
                )
                if (sections != null) {
                    LearnRunLabeledTexts(
                        listOf(
                            LearnRunLabeledText(stringResource(R.string.feedback_section_good), sections.good),
                            LearnRunLabeledText(stringResource(R.string.feedback_section_shortfall), sections.shortfall),
                            LearnRunLabeledText(stringResource(R.string.feedback_section_next), sections.next),
                        ),
                    )
                } else {
                    view.sentences.forEach {
                        Text(text = it, style = LearnRunTheme.typography.body, color = colors.textStrong)
                    }
                }
            }
        }
    }
}
