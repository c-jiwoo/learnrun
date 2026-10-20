package com.learnrun.feature.assessment.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.R

object InvalidResultTestTags {
    const val RETRY = "assessment_invalid_retry"
}

/** 무효 측정 결과. 체감 강도를 묻지 않고 "다시 재기"만 준다(FR-017). 사유별 안내는 US3에서 더한다. */
@Composable
fun InvalidResultScreen(
    state: AssessmentResultUiState.Invalid,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(AssessmentDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap),
    ) {
        Text(text = stringResource(R.string.assessment_invalid_title), style = MaterialTheme.typography.headlineSmall)
        LearnRunPrimaryButton(
            text = stringResource(R.string.assessment_invalid_retry),
            onClick = onRetry,
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(InvalidResultTestTags.RETRY),
        )
    }
}
