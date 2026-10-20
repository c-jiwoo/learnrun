package com.learnrun.feature.assessment.recommend

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.goalText

object LadderRecommendTestTags {
    const val DEFAULT = "assessment_recommend_default"
    const val EASIER = "assessment_recommend_easier"
}

/** 제안 화면 route. 고르면 [onDone]으로 스테이지 홈에 돌아간다. */
@Composable
fun LadderRecommendRoute(
    viewModel: LadderRecommendViewModel,
    onDone: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onDone() }
    LadderRecommendScreen(state = state, onChoose = viewModel::onChoose)
}

@Composable
fun LadderRecommendScreen(
    state: LadderRecommendUiState,
    onChoose: (LadderChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        LadderRecommendUiState.Loading -> {
            Column(
                modifier = modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
            }
        }

        LadderRecommendUiState.Unavailable -> {
            Text(
                text = stringResource(R.string.assessment_recommend_unavailable),
                modifier = modifier.padding(AssessmentDimens.screenPadding),
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        is LadderRecommendUiState.Ready -> {
            Ready(state, onChoose, modifier)
        }
    }
}

@Composable
private fun Ready(
    state: LadderRecommendUiState.Ready,
    onChoose: (LadderChoice) -> Unit,
    modifier: Modifier,
) {
    val time = LocalTimeFormatter.current
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AssessmentDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap),
    ) {
        Text(text = stringResource(R.string.assessment_recommend_title), style = MaterialTheme.typography.headlineSmall)
        Card(shape = RoundedCornerShape(AssessmentDimens.largeCardRadius), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(AssessmentDimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
            ) {
                Text(text = stringResource(R.string.assessment_recommend_first_goal), style = MaterialTheme.typography.labelLarge)
                Text(text = goalText(state.firstGoal), style = LearnRunTextStyles.metricLarge)
                Text(text = state.reason, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text =
                        stringResource(
                            R.string.assessment_recommend_pace,
                            time.pace(state.pace.fastSecPerKm),
                            time.pace(state.pace.slowSecPerKm),
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.failed) {
            Text(
                text = stringResource(R.string.assessment_recommend_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.assessment_recommend_default),
            onClick = { onChoose(LadderChoice.DEFAULT) },
            enabled = !state.choosing,
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(LadderRecommendTestTags.DEFAULT),
        )
        LearnRunSecondaryButton(
            text = stringResource(R.string.assessment_recommend_easier, goalText(state.easierGoal)),
            onClick = { onChoose(LadderChoice.EASIER) },
            enabled = !state.choosing,
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(LadderRecommendTestTags.EASIER),
        )
    }
}
