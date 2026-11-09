package com.learnrun.feature.assessment.level

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.model.RunId
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.firstZoneSky
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object ReassessmentLevelTestTags {
    const val SCREEN = "assessment_level"
    const val CONFIRM = "assessment_level_confirm"
}

sealed interface ReassessmentLevelUiState {
    data object Loading : ReassessmentLevelUiState

    /** 수준 안내만 한다. 스테이지는 그대로다(FR-019, US3 AS4). */
    data class Ready(
        val stageNumber: Int,
    ) : ReassessmentLevelUiState
}

/** 재측정 수준 안내(`assessment/level/{runId}`). 004 수준 규칙 결과를 그대로 보여 주고 다시 계산하지 않는다. */
class ReassessmentLevelViewModel(
    repository: AssessmentRepository,
    runId: RunId,
) : ViewModel() {
    val state: StateFlow<ReassessmentLevelUiState> =
        repository
            .observeReassessmentOutcome(runId)
            .map { outcome ->
                (outcome as? ReassessmentOutcome.Level)?.let { ReassessmentLevelUiState.Ready(it.stageNumber) }
                    ?: ReassessmentLevelUiState.Loading
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ReassessmentLevelUiState.Loading)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@Composable
fun ReassessmentLevelRoute(
    viewModel: ReassessmentLevelViewModel,
    onConfirm: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReassessmentLevelScreen(state = state, onConfirm = onConfirm)
}

@Composable
fun ReassessmentLevelScreen(
    state: ReassessmentLevelUiState,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        ReassessmentLevelUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = LearnRunTheme.colors.primaryText)
            }
        }

        is ReassessmentLevelUiState.Ready -> {
            Level(state, onConfirm, modifier)
        }
    }
}

@Composable
private fun Level(
    state: ReassessmentLevelUiState.Ready,
    onConfirm: () -> Unit,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    AssessmentDioramaFrame(
        background = firstZoneSky(),
        modifier = modifier.testTag(ReassessmentLevelTestTags.SCREEN),
        bottom = {
            LearnRunKeycapButton(
                text = stringResource(R.string.assessment_level_confirm),
                onClick = onConfirm,
                modifier = Modifier.testTag(ReassessmentLevelTestTags.CONFIRM),
            )
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.screenHorizontal).padding(top = spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            Text(
                text = stringResource(R.string.assessment_recommend_reassess_eyebrow),
                style = LearnRunTheme.typography.labelSmall,
                color = colors.textStrong,
            )
            LearnRunCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.assessment_level_title, state.stageNumber),
                    style = LearnRunTheme.typography.headline,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.assessment_level_body),
                    modifier = Modifier.padding(top = spacing.sm),
                    style = LearnRunTheme.typography.bodySmall,
                    color = colors.textStrong,
                )
            }
        }
    }
}
