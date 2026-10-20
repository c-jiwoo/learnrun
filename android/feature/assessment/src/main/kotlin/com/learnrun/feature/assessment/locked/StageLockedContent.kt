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
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.R

object StageLockedTestTags {
    const val LOCKED = "assessment_stage_locked"
    const val START = "assessment_stage_locked_start"
}

/**
 * 첫 유효 측정 전 004 스테이지 홈에 넣는 잠금 내용(FR-016, US1 AS8). 이동은 app 모듈 route 콜백으로 한다.
 * [onStart]는 005 측정 모드 시작 화면으로 보낸다. 자유 달리기 진입점은 두지 않는다.
 */
@Composable
fun StageLockedContent(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(AssessmentDimens.screenPadding).testTag(StageLockedTestTags.LOCKED),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap, alignment = Alignment.CenterVertically),
    ) {
        Text(text = stringResource(R.string.assessment_locked_message), style = MaterialTheme.typography.titleLarge)
        LearnRunPrimaryButton(
            text = stringResource(R.string.assessment_locked_start),
            onClick = onStart,
            modifier = Modifier.testTag(StageLockedTestTags.START),
        )
    }
}
