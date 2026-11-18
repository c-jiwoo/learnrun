package com.learnrun.feature.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme

object AiFeedbackConsentTestTags {
    const val NOTICE = "feedback_consent_notice"
}

/**
 * 동의하지 않은 run의 AI 자리(T050, spec FR-016·FR-018). 문장 대신 안내 한 줄과 설정 > 개인정보·동의로 가는 링크를 둔다. 오류 문구는 없다.
 * 009 결과 화면이 `FeedbackView.ConsentOff`일 때 AI 자리에 이 컴포넌트를 그리고, 이동은 [onOpenConsentSettings]로 화면 쪽 navigation에 맡긴다.
 */
@Composable
fun AiFeedbackConsentNotice(
    onOpenConsentSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .testTag(AiFeedbackConsentTestTags.NOTICE)
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.surfaceTint)
                .padding(start = LearnRunTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.feedback_consent_off),
            modifier = Modifier.weight(1f),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
        )
        LearnRunTextButton(
            text = stringResource(R.string.feedback_consent_open_settings),
            onClick = onOpenConsentSettings,
        )
    }
}
