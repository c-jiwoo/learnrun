package com.learnrun.feature.feedback

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.FeedbackView

object AiFeedbackDetailTestTags {
    const val SECTION = "feedback_detail_section"
}

/**
 * 011 기록 상세 AI 자리(T035). `Ready`면 결과 화면 8초와 상관없이 문장만 보여 주고, 버튼은 없다. 그 밖의 상태는 자리를 그리지 않는다.
 * 011 화면은 `FeedbackRepository.observe(runId)`를 모아 [view]로 넘긴다. 이 화면은 요청·polling·반응 기록을 하지 않는다(FR-003).
 */
@Composable
fun AiFeedbackDetailSection(
    view: FeedbackView?,
    modifier: Modifier = Modifier,
) {
    if (view !is FeedbackView.Ready || view.sentences.isEmpty()) return
    LearnRunCard(modifier = modifier.testTag(AiFeedbackDetailTestTags.SECTION)) {
        view.sentences.forEach {
            Text(text = it, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textStrong)
        }
    }
}
