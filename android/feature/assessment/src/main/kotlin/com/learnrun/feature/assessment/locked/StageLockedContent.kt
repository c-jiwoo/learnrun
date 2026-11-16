package com.learnrun.feature.assessment.locked

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.R

object StageLockedTestTags {
    const val LOCKED = "assessment_stage_locked"
    const val START = "assessment_stage_locked_start"
    const val CONTINUE = "assessment_stage_locked_continue"
}

/**
 * 첫 유효 측정 전 004 스테이지 홈에 넣는 잠금 내용(FR-016, US1 AS8). 이동은 app 모듈 route 콜백으로 한다.
 * [onStart]는 005 측정 모드 시작 화면으로 보낸다. 자유 달리기 진입점은 두지 않는다.
 * 측정은 끝났는데 체감 강도를 아직 고르지 않았거나 첫 여정을 시작하지 않았으면 [onContinueSelection]으로 이어서 하게 한다.
 */
@Composable
fun StageLockedContent(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    onContinueSelection: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(AssessmentDimens.screenPadding).testTag(StageLockedTestTags.LOCKED),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap, alignment = Alignment.CenterVertically),
    ) {
        // 측정을 마쳤으면 굵은 줄 자리에 "첫 여정을 정하면 열려요"를 두고, 따로 있던 아래 줄은 두지 않는다(2026-11-16).
        Text(
            text =
                stringResource(
                    if (onContinueSelection != null) R.string.assessment_locked_pending else R.string.assessment_locked_message,
                ),
            style = MaterialTheme.typography.titleLarge,
        )
        if (onContinueSelection != null) {
            LearnRunPrimaryButton(
                text = stringResource(R.string.assessment_locked_continue),
                onClick = onContinueSelection,
                modifier = Modifier.testTag(StageLockedTestTags.CONTINUE),
            )
            LearnRunSecondaryButton(
                text = stringResource(R.string.assessment_locked_restart),
                onClick = onStart,
                modifier = Modifier.testTag(StageLockedTestTags.START),
            )
        } else {
            LearnRunPrimaryButton(
                text = stringResource(R.string.assessment_locked_start),
                onClick = onStart,
                modifier = Modifier.testTag(StageLockedTestTags.START),
            )
        }
    }
}
