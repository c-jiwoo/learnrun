package com.learnrun.feature.stage.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.theme.LearnRunShapes
import com.learnrun.core.designsystem.theme.LearnRunSpacing
import com.learnrun.core.designsystem.theme.WhiteGlassStyle
import com.learnrun.core.designsystem.theme.WhiteGlassTheme
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.runKindText
import com.learnrun.feature.stage.stageAxisText
import com.learnrun.feature.stage.stageGoalText
import kotlin.math.roundToInt

@Composable
fun StageHomeRoute(
    viewModel: StageHomeViewModel,
    lockedContent: @Composable () -> Unit,
    onStartRun: () -> Unit,
    modifier: Modifier = Modifier,
    reselectionContent: @Composable (() -> Unit)? = null,
    isHomeVisible: Boolean = true,
    topBarContent: @Composable (() -> Unit)? = null,
    bottomCardContent: @Composable (() -> Unit)? = null,
) {
    val plan by viewModel.plan.collectAsStateWithLifecycle()
    val current = plan
    if (current == null) {
        WhiteGlassTheme {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val description = stringResource(R.string.stage_loading)
                CircularProgressIndicator(Modifier.testTag("stage_loading").semantics { contentDescription = description })
            }
        }
    } else {
        StageHomeScreen(
            current,
            lockedContent,
            onStartRun,
            modifier,
            reselectionContent,
            isHomeVisible = isHomeVisible,
            onLowerStageSuggestionShown = { viewModel.onLowerStageSuggestionShown(it) },
            topBarContent = topBarContent,
            bottomCardContent = bottomCardContent,
        )
    }
}

@Composable
fun StageHomeScreen(
    plan: TodayRunPlan,
    lockedContent: @Composable () -> Unit,
    onStartRun: () -> Unit,
    modifier: Modifier = Modifier,
    reselectionContent: @Composable (() -> Unit)? = null,
    isHomeVisible: Boolean = true,
    onLowerStageSuggestionShown: suspend (TodayRunPlan) -> Unit = {},
    // 012 홈 상단 누적 XP·연속 표시(contracts/stage-interfaces.md 7절). null이면 그리지 않는다.
    topBarContent: @Composable (() -> Unit)? = null,
    // 012 이번 주 목표 달성 카드(contracts/stage-interfaces.md 7절). 카드가 없을 때는 012가 아무것도 그리지 않는다.
    bottomCardContent: @Composable (() -> Unit)? = null,
) {
    if (plan.readiness != StageReadiness.READY) {
        lockedContent()
        return
    }

    WhiteGlassTheme {
        Column(
            modifier =
                modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val background = WhiteGlassStyle.background(size)
                        onDrawBehind { drawRect(background) }
                    }.safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = LearnRunSpacing.screenHorizontal, vertical = LearnRunSpacing.section),
            verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.section),
        ) {
            topBarContent?.invoke()
            Text(
                stringResource(R.string.stage_home_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            CurrentStageCard(plan)
            if (isHomeVisible) {
                LowerStageSuggestion(plan, onLowerStageSuggestionShown)
            }
            NextRunCard(plan)
            if (plan.reselectionRequired) reselectionContent?.invoke()
            bottomCardContent?.invoke()
            Button(
                onClick = onStartRun,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = LearnRunSpacing.primaryButtonHeight)
                        .testTag("stage_start_run")
                        .clip(LearnRunShapes.pillShape)
                        .drawWithCache {
                            val background = WhiteGlassStyle.primary(size)
                            onDrawBehind { drawRect(background) }
                        },
                shape = LearnRunShapes.pillShape,
                colors = ButtonDefaults.buttonColors(containerColor = WhiteGlassStyle.transparent),
            ) {
                Text(stringResource(R.string.stage_start_run), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun LowerStageSuggestion(
    plan: TodayRunPlan,
    onShown: suspend (TodayRunPlan) -> Unit,
) {
    // 저장 후 Room의 제안 플래그가 꺼져도 이번 방문에서는 읽을 수 있게 남긴다.
    // 사다리 id는 계정별이며, 주·현재 단계가 바뀌면 이전 안내를 버린다.
    key(plan.ladderId, plan.currentStageNumber, plan.weekStart) {
        var displayedPlan by remember { mutableStateOf(plan.takeIf { it.lowerStageSuggestion }) }
        LaunchedEffect(plan.lowerStageSuggestion) {
            if (displayedPlan == null && plan.lowerStageSuggestion) displayedPlan = plan
        }
        val displayed = displayedPlan
        if (displayed != null) {
            var textVisible by remember { mutableStateOf(false) }
            var attempted by remember { mutableStateOf(false) }
            val latestOnShown by rememberUpdatedState(onShown)
            val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow
                .collectAsStateWithLifecycle()
            GlassCard {
                Text(
                    stringResource(R.string.stage_lower_suggestion),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier =
                        Modifier.testTag("stage_lower_suggestion").onGloballyPositioned { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            textVisible =
                                bounds.width.roundToInt() >= coordinates.size.width && bounds.height.roundToInt() >= coordinates.size.height
                        },
                )
            }
            LaunchedEffect(textVisible, lifecycleState) {
                if (textVisible && lifecycleState == Lifecycle.State.RESUMED && !attempted) {
                    // 배치만 된 화면이나 화면 전환 중인 홈을 표시 완료로 기록하지 않는다.
                    withFrameNanos { }
                    attempted = true
                    latestOnShown(displayed)
                }
            }
        }
    }
}

@Composable
private fun CurrentStageCard(plan: TodayRunPlan) {
    GlassCard {
        Text(
            stringResource(R.string.stage_current_stage, requireNotNull(plan.currentStageNumber)),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag("stage_current_stage").semantics { heading() },
        )
        Text(
            stageAxisText(requireNotNull(plan.axis)),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag("stage_axis"),
        )
        Text(
            stringResource(R.string.stage_current_goal, stageGoalText(requireNotNull(plan.maintenance).goal)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("stage_current_goal"),
        )
        val completed = requireNotNull(plan.completedRuns)
        val frequency = requireNotNull(plan.weeklyFrequency)
        val progressDescription = stringResource(R.string.stage_weekly_progress_description, completed, frequency)
        Text(
            stringResource(R.string.stage_weekly_progress, completed, frequency),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("stage_weekly_progress").semantics { contentDescription = progressDescription },
        )
        if (plan.judgementPendingRunIds.isNotEmpty()) {
            Text(
                stringResource(R.string.stage_judgement_pending),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("stage_judgement_pending"),
            )
        }
    }
}

@Composable
private fun NextRunCard(plan: TodayRunPlan) {
    val challenge = plan.challenge
    val kind =
        if (plan.defaultKind == RunSlotKind.CHALLENGE && challenge == ChallengeAvailability.MaxStageReached) {
            RunSlotKind.MAINTENANCE
        } else {
            requireNotNull(plan.defaultKind)
        }
    val goal =
        if (kind == RunSlotKind.CHALLENGE) {
            requireNotNull(challenge as? ChallengeAvailability.Available).goal
        } else {
            requireNotNull(plan.maintenance).goal
        }
    GlassCard {
        Text(
            stringResource(R.string.stage_next_run),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            runKindText(kind),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag("stage_next_kind"),
        )
        val goalText = stageGoalText(goal)
        Text(
            buildAnnotatedString {
                goalText.forEach { character ->
                    if (character.isDigit() || character == '.' || character == ',') {
                        withStyle(WhiteGlassStyle.targetNumber.toSpanStyle()) { append(character) }
                    } else {
                        append(character)
                    }
                }
            },
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = WhiteGlassStyle.targetNumber.lineHeight),
            modifier = Modifier.testTag("stage_next_goal"),
        )
        if (challenge == ChallengeAvailability.MaxStageReached) {
            Text(stringResource(R.string.stage_max_reached), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = LearnRunShapes.largeCardShape,
        colors = CardDefaults.cardColors(containerColor = WhiteGlassStyle.glassFallback),
        border = BorderStroke(LearnRunSpacing.glassBorder, WhiteGlassStyle.glassBorder),
    ) {
        Column(
            Modifier.padding(LearnRunSpacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.element),
            content = content,
        )
    }
}
