package com.learnrun.feature.assessment.result

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import com.learnrun.core.designsystem.component.LearnRunChoiceKey
import com.learnrun.core.designsystem.component.LearnRunChoiceKeys
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.diorama.CityIslandScene
import com.learnrun.core.designsystem.component.diorama.CityIslandSceneKind
import com.learnrun.core.designsystem.component.diorama.firstRunCitySky
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.AssessmentDemo
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.AssessmentNote
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.SceneGlow
import com.learnrun.feature.assessment.XpTag
import com.learnrun.feature.assessment.assessmentTopBarGap
import com.learnrun.feature.assessment.sceneGlow
import com.learnrun.core.designsystem.R as DesignR

object AssessmentResultTestTags {
    const val NEXT = "assessment_result_next"
    const val CLOSE = "assessment_result_close"
    const val RETRY_MEASURE = "assessment_result_retry_measure"

    fun exertion(level: Int) = "assessment_result_exertion_$level"
}

// 섬 오른쪽 아래 하늘에 번지는 빛.
private val MEASURED_GLOW = SceneGlow(centerX = 0.85f, centerY = 0.73f, radius = 0.34f, squash = 0.8f)

// 버틴 시간 칸은 다른 두 칸보다 넓다(원본 grid 1.2fr 1fr 1fr).
private const val SUSTAINED_WEIGHT = 1.2f

/**
 * 결과 화면 route. 체감 강도까지 저장하면 [onProposal]로 첫 여정·새 여정 제안 화면에 보낸다. 재측정이 지금 여정 1단계 이상이면
 * [onLevel]로 수준 안내에 보내고, 004 다음 목표 대기 중이면 [onNextGoal]로 그 측정을 넘긴다. 수준을 낼 여정이 없으면 [onFinished]로 돌아간다.
 * 무효면 [onRetry]로 다시 잰다. 왼쪽 위 닫기 키와 시스템 뒤로가기는 [onClose]로 홈에 보낸다(019 FR-011).
 * 첫 실행 흐름에서는 이 화면 뒤에 쌓인 화면이 없어 뒤로가기를 그냥 두면 앱이 백그라운드로 내려간다.
 */
@Composable
fun AssessmentResultRoute(
    viewModel: AssessmentResultViewModel,
    onProposal: (Id) -> Unit,
    onRetry: () -> Unit,
    routeMap: (@Composable (Modifier) -> Unit)? = null,
    onFinished: () -> Unit = {},
    onLevel: () -> Unit = onFinished,
    onNextGoal: (measurementId: Id) -> Unit = { onFinished() },
    onClose: () -> Unit = onFinished,
) {
    BackHandler(onBack = onClose)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val proposal by viewModel.proposal.collectAsStateWithLifecycle()
    val finished by viewModel.finished.collectAsStateWithLifecycle()
    LaunchedEffect(proposal) { proposal?.let(onProposal) }
    LaunchedEffect(finished) { if (finished) onFinished() }
    val level by viewModel.level.collectAsStateWithLifecycle()
    LaunchedEffect(level) { if (level) onLevel() }
    val nextGoal by viewModel.nextGoal.collectAsStateWithLifecycle()
    LaunchedEffect(nextGoal) { nextGoal?.let(onNextGoal) }
    AssessmentResultScreen(
        state = state,
        onExertionSelected = viewModel::onExertionSelected,
        onNext = viewModel::onNext,
        onRetry = onRetry,
        onRetrySave = viewModel::retryInvalidSave,
        onClose = onClose,
        routeMap = routeMap,
    )
}

@Composable
fun AssessmentResultScreen(
    state: AssessmentResultUiState,
    onExertionSelected: (Int) -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onRetrySave: () -> Unit,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    routeMap: (@Composable (Modifier) -> Unit)? = null,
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
            Column(
                modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen).safeDrawingPadding(),
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg),
            ) {
                if (onClose != null) {
                    ResultCloseKey(onClose, Modifier.padding(start = LearnRunTheme.spacing.xl, top = LearnRunTheme.spacing.xl))
                }
                Text(
                    text = stringResource(R.string.assessment_result_missing),
                    modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.xl),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textPrimary,
                )
            }
        }

        is AssessmentResultUiState.Valid -> {
            ValidResult(state, onExertionSelected, onNext, onRetry, modifier, onClose)
        }

        is AssessmentResultUiState.Invalid -> {
            InvalidResultScreen(
                state = state,
                onRetry = if (state.saveFailed) onRetrySave else onRetry,
                modifier = modifier,
                onClose = onClose,
                routeMap = routeMap,
            )
        }
    }
}

@Composable
private fun ValidResult(
    state: AssessmentResultUiState.Valid,
    onExertionSelected: (Int) -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
    onClose: (() -> Unit)?,
) {
    val time = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val stagger = LearnRunTheme.motion.staggerMillis
    AssessmentDioramaFrame(
        // 시안은 측정 결과 하늘을 첫 실행 도시 섬 하늘과 같은 색으로 칠한다.
        background = firstRunCitySky(),
        modifier = modifier,
        bottom = {
            if (state.problem == ResultProblem.JOURNEY_UNAVAILABLE) {
                // 같은 측정값으로는 다시 눌러도 같은 결과라 다음 대신 다시 재기만 준다.
                LearnRunKeycapButton(
                    text = stringResource(R.string.assessment_invalid_retry),
                    onClick = onRetry,
                    modifier = Modifier.testTag(AssessmentResultTestTags.RETRY_MEASURE),
                )
            } else {
                LearnRunKeycapButton(
                    text = stringResource(R.string.assessment_result_next),
                    onClick = onNext,
                    enabled = state.selectedExertion != null && !state.saving && state.problem != ResultProblem.GOAL_UNAVAILABLE,
                    modifier = Modifier.testTag(AssessmentResultTestTags.NEXT),
                )
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().sceneGlow(colors.surface, MEASURED_GLOW)) {
            // 섬 장면은 장식이다. 첫 측정을 마쳤다는 내용은 위 알약과 아래 제목·기록이 전한다.
            CityIslandScene(kind = CityIslandSceneKind.MEASURED, fullSky = true, modifier = Modifier.fillMaxWidth().floating())
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl).padding(top = assessmentTopBarGap()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                if (onClose != null) ResultCloseKey(onClose)
                LearnRunTag(
                    text =
                        stringResource(
                            if (state.firstMeasurement) R.string.assessment_result_first_done else R.string.assessment_result_reassess_done,
                        ),
                )
                Spacer(Modifier.weight(1f))
                if (state.firstMeasurement && state.earnsXp) XpTag(AssessmentDemo.FIRST_MEASUREMENT_XP)
            }
        }
        Text(
            text = headline(state.sustainedMs),
            modifier = Modifier.padding(horizontal = spacing.xxl).enterUp(),
            style = LearnRunTheme.typography.headline,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(spacing.lg))
        LearnRunCard(
            modifier = Modifier.padding(horizontal = spacing.screenHorizontal).fillMaxWidth().enterUp(stagger),
            contentPadding = PaddingValues(start = spacing.xs, end = spacing.xs, top = spacing.lg, bottom = spacing.md),
        ) {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                Metric(label = stringResource(R.string.assessment_result_sustained), weight = SUSTAINED_WEIGHT) {
                    Text(text = time.elapsed(state.sustainedMs), style = LearnRunTheme.typography.numberTitle, color = colors.primaryText)
                }
                VerticalDivider(modifier = Modifier.fillMaxHeight(), color = colors.line)
                Metric(label = stringResource(R.string.assessment_result_distance)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        Text(
                            text = AssessmentFormat.kilometerNumber(state.distanceMeters),
                            style = LearnRunTheme.typography.numberCard,
                            color = colors.textPrimary,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            text = stringResource(R.string.assessment_unit_km),
                            style = LearnRunTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
                VerticalDivider(modifier = Modifier.fillMaxHeight(), color = colors.line)
                Metric(label = stringResource(R.string.assessment_result_pace)) {
                    Text(
                        text = time.pace(state.comfortablePaceSecPerKm),
                        style = LearnRunTheme.typography.numberCard,
                        color = colors.textPrimary,
                    )
                }
            }
        }
        Spacer(Modifier.height(spacing.lg))
        Column(
            modifier = Modifier.padding(horizontal = spacing.screenHorizontal).enterUp(stagger * 2),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.padding(start = spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.assessment_result_exertion_title),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
                RequiredTag()
            }
            LearnRunChoiceKeys(
                options = exertionKeys(),
                selectedIndex = state.selectedExertion?.minus(1),
                onSelect = { onExertionSelected(it + 1) },
                keyModifier = { Modifier.testTag(AssessmentResultTestTags.exertion(it + 1)) },
            )
            AssessmentNote {
                Text(
                    text = stringResource(R.string.assessment_result_exertion_note),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textStrong,
                )
            }
            state.problem?.let { problem ->
                AssessmentNote {
                    Text(
                        text =
                            stringResource(
                                when (problem) {
                                    ResultProblem.RULES_UNAVAILABLE -> R.string.assessment_result_rules_unavailable
                                    ResultProblem.GOAL_UNAVAILABLE -> R.string.assessment_result_goal_unavailable
                                    ResultProblem.JOURNEY_UNAVAILABLE -> R.string.assessment_result_journey_unavailable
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
}

/** 결과 화면을 그냥 닫는 왼쪽 위 키. 무효 결과의 닫기 키와 같은 모양이다. */
@Composable
private fun ResultCloseKey(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunRoundIconButton(
        icon = DesignR.drawable.ic_lucide_x,
        contentDescription = stringResource(R.string.assessment_close),
        onClick = onClose,
        modifier = modifier.testTag(AssessmentResultTestTags.CLOSE),
    )
}

/** 버틴 시간으로 만든 제목. 1분 미만은 초, 딱 떨어지면 "동안", 남으면 "넘게"라고 쓴다. */
@Composable
private fun headline(sustainedMs: Long): String {
    val seconds = (sustainedMs / 1_000).coerceAtLeast(0)
    val minutes = (seconds / 60).toInt()
    return when {
        minutes == 0 -> stringResource(R.string.assessment_result_headline_seconds, seconds.toInt())
        seconds % 60 == 0L -> stringResource(R.string.assessment_result_headline_minutes, minutes)
        else -> stringResource(R.string.assessment_result_headline_over, minutes)
    }
}

/** 체감 강도를 꼭 골라야 한다는 작은 태그. */
@Composable
private fun RequiredTag() {
    Text(
        text = stringResource(R.string.assessment_required),
        style = LearnRunTheme.typography.micro,
        color = LearnRunTheme.colors.primaryText,
        modifier =
            Modifier
                .clip(LearnRunTheme.shapes.pill)
                .background(LearnRunTheme.colors.surfaceTint)
                .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.xxs),
    )
}

@Composable
private fun RowScope.Metric(
    label: String,
    weight: Float = 1f,
    value: @Composable () -> Unit,
) {
    Column(modifier = Modifier.weight(weight).padding(horizontal = LearnRunTheme.spacing.md)) {
        Text(text = label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textSecondary)
        Spacer(Modifier.height(LearnRunTheme.spacing.xxs))
        value()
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
