package com.learnrun.feature.assessment.result

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceKey
import com.learnrun.core.designsystem.component.LearnRunChoiceKeys
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.diorama.CityIslandScene
import com.learnrun.core.designsystem.component.diorama.CityIslandSceneKind
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.AssessmentNote
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.durationText
import com.learnrun.feature.assessment.firstZoneSky
import com.learnrun.core.designsystem.R as DesignR

object AssessmentResultTestTags {
    const val NEXT = "assessment_result_next"

    fun exertion(level: Int) = "assessment_result_exertion_$level"
}

// 원본은 844 높이 화면에서 위 300을 섬 장면에 쓴다. 상태 표시줄을 빼고 잘라 낸 하늘을 덜어 화면 높이의 30%로 둔다.
private const val SCENE_FRACTION = 0.3f

// 버틴 시간 칸은 다른 두 칸보다 넓다(원본 grid 1.2fr 1fr 1fr).
private const val SUSTAINED_WEIGHT = 1.2f

/** 결과 화면 route. 체감 강도까지 저장하면 [onProposal]로 제안 화면에 보낸다. 무효면 [onRetry]로 다시 잰다. */
@Composable
fun AssessmentResultRoute(
    viewModel: AssessmentResultViewModel,
    onProposal: (Id) -> Unit,
    onRetry: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val proposal by viewModel.proposal.collectAsStateWithLifecycle()
    LaunchedEffect(proposal) { proposal?.let(onProposal) }
    AssessmentResultScreen(
        state = state,
        onExertionSelected = viewModel::onExertionSelected,
        onNext = viewModel::onNext,
        onRetry = onRetry,
    )
}

@Composable
fun AssessmentResultScreen(
    state: AssessmentResultUiState,
    onExertionSelected: (Int) -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        AssessmentResultUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = LearnRunTheme.colors.primaryText)
            }
        }

        AssessmentResultUiState.Missing -> {
            Box(modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
                Text(
                    text = stringResource(R.string.assessment_result_missing),
                    modifier = Modifier.padding(LearnRunTheme.spacing.xl),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textPrimary,
                )
            }
        }

        is AssessmentResultUiState.Valid -> {
            ValidResult(state, onExertionSelected, onNext, modifier)
        }

        is AssessmentResultUiState.Invalid -> {
            InvalidResultScreen(state = state, onRetry = onRetry, modifier = modifier)
        }
    }
}

@Composable
private fun ValidResult(
    state: AssessmentResultUiState.Valid,
    onExertionSelected: (Int) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier,
) {
    val time = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    AssessmentDioramaFrame(
        background = firstZoneSky(),
        modifier = modifier,
        bottom = {
            LearnRunKeycapButton(
                text = stringResource(R.string.assessment_result_next),
                onClick = onNext,
                enabled = state.selectedExertion != null && !state.saving && state.problem != ResultProblem.GOAL_UNAVAILABLE,
                modifier = Modifier.testTag(AssessmentResultTestTags.NEXT),
            )
        },
    ) { viewport ->
        // 섬 장면은 장식이다. 첫 측정을 마쳤다는 내용은 아래 제목과 기록이 전한다.
        CityIslandScene(
            kind = CityIslandSceneKind.MEASURED,
            modifier = Modifier.fillMaxWidth().height(viewport * SCENE_FRACTION),
        )
        Text(
            text = stringResource(R.string.assessment_result_title),
            modifier = Modifier.padding(horizontal = spacing.xxl),
            style = LearnRunTheme.typography.headline,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(spacing.lg))
        LearnRunCard(
            modifier = Modifier.padding(horizontal = spacing.screenHorizontal).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = spacing.xs, vertical = spacing.lg),
        ) {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                Metric(
                    label = stringResource(R.string.assessment_result_sustained),
                    value = durationText(state.sustainedMs),
                    valueColor = colors.primaryText,
                    weight = SUSTAINED_WEIGHT,
                )
                VerticalDivider(modifier = Modifier.fillMaxHeight(), color = colors.line)
                Metric(
                    label = stringResource(R.string.assessment_result_distance),
                    value = AssessmentFormat.kilometers(state.distanceMeters),
                    valueColor = colors.textPrimary,
                )
                VerticalDivider(modifier = Modifier.fillMaxHeight(), color = colors.line)
                Metric(
                    label = stringResource(R.string.assessment_result_pace),
                    value = time.pace(state.comfortablePaceSecPerKm),
                    valueColor = colors.textPrimary,
                )
            }
        }
        Spacer(Modifier.height(spacing.xxl))
        Text(
            text = stringResource(R.string.assessment_result_exertion_title),
            modifier = Modifier.padding(horizontal = spacing.xl),
            style = LearnRunTheme.typography.title,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(spacing.md))
        LearnRunChoiceKeys(
            options = exertionKeys(),
            selectedIndex = state.selectedExertion?.minus(1),
            onSelect = { onExertionSelected(it + 1) },
            modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
            keyModifier = { Modifier.testTag(AssessmentResultTestTags.exertion(it + 1)) },
        )
        state.problem?.let { problem ->
            AssessmentNote(modifier = Modifier.padding(horizontal = spacing.screenHorizontal).padding(top = spacing.lg)) {
                Text(
                    text =
                        stringResource(
                            when (problem) {
                                ResultProblem.RULES_UNAVAILABLE -> R.string.assessment_result_rules_unavailable
                                ResultProblem.GOAL_UNAVAILABLE -> R.string.assessment_result_goal_unavailable
                                ResultProblem.SAVE_FAILED -> R.string.assessment_result_save_failed
                            },
                        ),
                    style = LearnRunTheme.typography.bodySmall,
                    color = colors.cautionText,
                )
            }
        }
    }
}

@Composable
private fun RowScope.Metric(
    label: String,
    value: String,
    valueColor: Color,
    weight: Float = 1f,
) {
    Column(modifier = Modifier.weight(weight).padding(horizontal = LearnRunTheme.spacing.md)) {
        Text(text = label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textSecondary)
        Spacer(Modifier.height(LearnRunTheme.spacing.sm))
        Text(text = value, style = LearnRunTheme.typography.numberMedium, color = valueColor)
    }
}

// 체감 강도 5단계를 날씨로 고른다: 거뜬함(맑음) → 한계(번개). 아이콘 색은 따뜻한 색에서 차가운 색으로 옮겨 간다.
@Composable
private fun exertionKeys(): List<LearnRunChoiceKey> {
    val colors = LearnRunTheme.colors
    return listOf(
        LearnRunChoiceKey(
            stringResource(R.string.assessment_exertion_1),
            DesignR.drawable.ic_lucide_sun,
            colors.warningText,
            colors.warningBackground,
        ),
        LearnRunChoiceKey(
            stringResource(R.string.assessment_exertion_2),
            DesignR.drawable.ic_lucide_cloud_sun,
            colors.paceSlow.text,
            colors.paceSlow.background,
        ),
        LearnRunChoiceKey(
            stringResource(R.string.assessment_exertion_3),
            DesignR.drawable.ic_lucide_cloud,
            colors.primaryText,
            colors.surfaceTint,
        ),
        LearnRunChoiceKey(
            stringResource(R.string.assessment_exertion_4),
            DesignR.drawable.ic_lucide_cloud_rain,
            colors.textStrong,
            colors.surfaceSunken,
        ),
        LearnRunChoiceKey(
            stringResource(R.string.assessment_exertion_5),
            DesignR.drawable.ic_lucide_cloud_lightning,
            colors.accentText,
            colors.surfaceTint,
        ),
    )
}
