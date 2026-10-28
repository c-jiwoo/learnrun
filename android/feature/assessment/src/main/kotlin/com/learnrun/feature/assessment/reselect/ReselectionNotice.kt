package com.learnrun.feature.assessment.reselect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.R
import com.learnrun.core.designsystem.R as DesignR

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
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier = modifier.fillMaxWidth().testTag(ReselectionTestTags.NOTICE)) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.Top) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_info),
                contentDescription = null,
                tint = colors.primaryText,
                modifier = Modifier.padding(top = spacing.xxs).size(LearnRunTheme.sizes.icon),
            )
            Text(
                text = stringResource(R.string.assessment_reselect_message),
                modifier = Modifier.weight(1f),
                style = LearnRunTheme.typography.body,
                color = colors.textPrimary,
            )
        }
        if (failed) {
            Spacer(Modifier.height(spacing.sm))
            Text(
                text = stringResource(R.string.assessment_reselect_failed),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.cautionText,
            )
        }
        Spacer(Modifier.height(spacing.lg))
        LearnRunKeycapButton(
            text = stringResource(R.string.assessment_reselect_action),
            onClick = onReselect,
            modifier = Modifier.testTag(ReselectionTestTags.RESELECT),
        )
    }
}
