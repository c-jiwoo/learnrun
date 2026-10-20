package com.learnrun.feature.assessment.reselect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.R

object ReselectionTestTags {
    const val NOTICE = "assessment_reselection_notice"
    const val RESELECT = "assessment_reselection_reselect"
}

/** 004 스테이지 홈 slot에 넣는 route. 새 제안을 만들면 [onProposal]로 제안 화면에 보낸다. */
@Composable
fun ReselectionRoute(
    viewModel: ReselectionViewModel,
    onProposal: (Id) -> Unit,
    modifier: Modifier = Modifier,
) {
    val proposal by viewModel.proposal.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    LaunchedEffect(proposal) { proposal?.let(onProposal) }
    ReselectionNotice(onReselect = viewModel::onReselect, modifier = modifier, failed = failed)
}

/**
 * 재측정 교체 예약이 축·목표 변경으로 취소됐을 때 004 홈에 보이는 안내(FR-020, US3 AS8).
 * 004 `TodayRunPlan.reselectionRequired`가 true면 app 모듈이 스테이지 홈에 넣는다.
 */
@Composable
fun ReselectionNotice(
    onReselect: () -> Unit,
    modifier: Modifier = Modifier,
    failed: Boolean = false,
) {
    Card(
        shape = RoundedCornerShape(AssessmentDimens.largeCardRadius),
        modifier = modifier.fillMaxWidth().testTag(ReselectionTestTags.NOTICE),
    ) {
        Column(
            modifier = Modifier.padding(AssessmentDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
        ) {
            Text(text = stringResource(R.string.assessment_reselect_message), style = MaterialTheme.typography.bodyLarge)
            if (failed) {
                Text(
                    text = stringResource(R.string.assessment_reselect_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            LearnRunPrimaryButton(
                text = stringResource(R.string.assessment_reselect_action),
                onClick = onReselect,
                modifier = Modifier.testTag(ReselectionTestTags.RESELECT),
            )
        }
    }
}
