package com.learnrun.feature.assessment.recommend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.CityIslandScene
import com.learnrun.core.designsystem.component.diorama.CityIslandSceneKind
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LearnRunZones
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.AssessmentNote
import com.learnrun.feature.assessment.FIRST_STAGE
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.firstZoneSky
import com.learnrun.feature.assessment.goalText

object LadderRecommendTestTags {
    const val DEFAULT = "assessment_recommend_default"
    const val EASIER = "assessment_recommend_easier"
    const val KEEP = "assessment_recommend_keep"
}

// 원본은 제목 아래부터 추천 카드 위까지 화면 높이의 40% 남짓을 섬 장면에 쓴다.
private const val SCENE_FRACTION = 0.38f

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
            Box(
                modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = LearnRunTheme.colors.primaryText)
            }
        }

        LadderRecommendUiState.Unavailable -> {
            Box(modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
                Text(
                    text = stringResource(R.string.assessment_recommend_unavailable),
                    modifier = Modifier.padding(LearnRunTheme.spacing.xl),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textPrimary,
                )
            }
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
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    AssessmentDioramaFrame(
        background = firstZoneSky(),
        modifier = modifier,
        bottom = {
            LearnRunKeycapButton(
                text =
                    stringResource(
                        if (state.reassessment) R.string.assessment_recommend_reassess_default else R.string.assessment_recommend_default,
                    ),
                onClick = { onChoose(LadderChoice.DEFAULT) },
                enabled = !state.choosing,
                modifier = Modifier.testTag(LadderRecommendTestTags.DEFAULT),
            )
            LearnRunKeycapButton(
                text =
                    stringResource(
                        if (state.reassessment) R.string.assessment_recommend_reassess_easier else R.string.assessment_recommend_easier,
                        goalText(state.easierGoal),
                    ),
                onClick = { onChoose(LadderChoice.EASIER) },
                style = LearnRunKeycapStyle.SECONDARY,
                enabled = !state.choosing,
                modifier = Modifier.testTag(LadderRecommendTestTags.EASIER),
            )
            // "지금 스테이지 유지"는 재측정에서만 고른다. 사다리는 그대로 두고 측정 기록만 남긴다(FR-019).
            if (state.reassessment) {
                LearnRunTextLink(
                    text = stringResource(R.string.assessment_recommend_keep),
                    onClick = { onChoose(LadderChoice.KEEP) },
                    enabled = !state.choosing,
                    color = colors.textSecondary,
                    modifier = Modifier.fillMaxWidth().testTag(LadderRecommendTestTags.KEEP),
                )
            }
        },
    ) { viewport ->
        Text(
            text =
                stringResource(
                    if (state.reassessment) R.string.assessment_recommend_reassess_title else R.string.assessment_recommend_title,
                ),
            modifier = Modifier.padding(horizontal = spacing.xxl).padding(top = spacing.xl),
            style = LearnRunTheme.typography.display,
            color = colors.textPrimary,
        )
        // 섬 장면은 장식이다. 출발 단계는 아래 카드가 글로 전한다.
        CityIslandScene(
            kind = CityIslandSceneKind.START,
            modifier = Modifier.fillMaxWidth().height(viewport * SCENE_FRACTION),
        )
        LearnRunCard(modifier = Modifier.padding(horizontal = spacing.screenHorizontal).fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                ZoneEmblem(zone = (FIRST_STAGE - 1) / LearnRunZones.STAGES_PER_ZONE, size = LearnRunTheme.sizes.iconTile)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                    Text(
                        text = stringResource(R.string.assessment_recommend_first_goal),
                        style = LearnRunTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    Text(text = goalText(state.firstGoal), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                }
            }
            Spacer(Modifier.height(spacing.section))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(LearnRunTheme.shapes.inset)
                        .background(colors.surfaceTint)
                        .padding(horizontal = spacing.section, vertical = spacing.md),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.assessment_recommend_pace_label),
                    modifier = Modifier.weight(1f),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textStrong,
                )
                Text(
                    text =
                        stringResource(
                            R.string.assessment_recommend_pace_range,
                            time.pace(state.pace.fastSecPerKm),
                            time.pace(state.pace.slowSecPerKm),
                        ),
                    style = LearnRunTheme.typography.numberMedium,
                    color = colors.primaryText,
                )
            }
            Spacer(Modifier.height(spacing.md))
            Text(text = state.reason, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
        }
        if (state.reassessment) {
            // 재측정은 선택 전 자동 적용하지 않고 다음 스테이지 달리기부터 적용한다(FR-019·020).
            AssessmentNote(modifier = Modifier.padding(horizontal = spacing.screenHorizontal).padding(top = spacing.lg)) {
                Text(
                    text = stringResource(R.string.assessment_recommend_apply, applyText(state)),
                    style = LearnRunTheme.typography.label,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.assessment_recommend_apply_when),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textStrong,
                )
            }
        }
        if (state.failed) {
            Text(
                text = stringResource(R.string.assessment_recommend_failed),
                modifier = Modifier.padding(horizontal = spacing.xl).padding(top = spacing.lg),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.cautionText,
            )
        }
    }
}

@Composable
private fun applyText(state: LadderRecommendUiState.Ready): String {
    val axis =
        stringResource(
            when (state.applyAxis) {
                Axis.DURATION -> R.string.assessment_axis_duration
                Axis.DISTANCE -> R.string.assessment_axis_distance
                Axis.RECORD -> R.string.assessment_axis_record
                Axis.WEIGHT -> R.string.assessment_axis_weight
            },
        )
    // 체중 줄이기 목표(체중·기간)는 거리 사다리와 단위가 달라 축만 보여 준다.
    val goal = state.applyGoal?.takeIf { it.axis != Axis.WEIGHT }?.let { goalText(it) }
    return if (goal == null) axis else "$axis $goal"
}
