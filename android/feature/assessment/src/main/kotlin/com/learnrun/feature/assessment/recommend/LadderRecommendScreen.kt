package com.learnrun.feature.assessment.recommend

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.CityIslandScene
import com.learnrun.core.designsystem.component.diorama.CityIslandSceneKind
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LearnRunZones
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.AssessmentNote
import com.learnrun.feature.assessment.AssessmentStepBar
import com.learnrun.feature.assessment.FIRST_STAGE
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.SceneGlow
import com.learnrun.feature.assessment.assessmentTopBarGap
import com.learnrun.feature.assessment.durationText
import com.learnrun.feature.assessment.firstZoneSky
import com.learnrun.feature.assessment.goalText
import com.learnrun.feature.assessment.sceneGlow

object LadderRecommendTestTags {
    const val DEFAULT = "assessment_recommend_default"
    const val EASIER = "assessment_recommend_easier"
    const val KEEP = "assessment_recommend_keep"
    const val EASIER_CONFIRM = "assessment_recommend_easier_confirm"
    const val EASIER_REVERT = "assessment_recommend_easier_revert"
}

/** 제안 화면 route. 고르면 [onDone]으로 스테이지 홈에 돌아간다. [onBack]이 있으면 왼쪽 위 뒤로 키를 보인다. */
@Composable
fun LadderRecommendRoute(
    viewModel: LadderRecommendViewModel,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onDone() }
    LadderRecommendScreen(state = state, onChoose = viewModel::onChoose, onBack = onBack)
}

@Composable
fun LadderRecommendScreen(
    state: LadderRecommendUiState,
    onChoose: (LadderChoice) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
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
            Ready(state, onChoose, onBack, modifier)
        }
    }
}

/**
 * 첫 측정 제안은 "조금 쉽게 시작"을 누르면 바로 정하지 않고 쉬운 목표를 한 번 더 보여 준다(Figma 216, 테스트용 흐름).
 * 재측정 제안은 기존처럼 세 선택지(기본·조금 쉽게·유지)를 바로 고른다.
 */
@Composable
private fun Ready(
    state: LadderRecommendUiState.Ready,
    onChoose: (LadderChoice) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier,
) {
    var easierAsked by rememberSaveable { mutableStateOf(false) }
    val confirming = easierAsked && !state.reassessment
    BackHandler(enabled = confirming) { easierAsked = false }
    Crossfade(targetState = confirming, animationSpec = LearnRunTheme.motion.medium.tween(), label = "easierConfirm") { easier ->
        if (easier) {
            EasierConfirm(
                state = state,
                onConfirm = { onChoose(LadderChoice.EASIER) },
                onRevert = { easierAsked = false },
                modifier = modifier,
            )
        } else {
            Proposal(
                state = state,
                onChoose = onChoose,
                onEasier = { if (state.reassessment) onChoose(LadderChoice.EASIER) else easierAsked = true },
                onBack = onBack,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun Proposal(
    state: LadderRecommendUiState.Ready,
    onChoose: (LadderChoice) -> Unit,
    onEasier: () -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val zones = LearnRunTheme.zones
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
                    if (state.reassessment) {
                        stringResource(R.string.assessment_recommend_reassess_easier, goalText(state.easierGoal))
                    } else {
                        stringResource(R.string.assessment_recommend_easier)
                    },
                onClick = onEasier,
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
    ) {
        SceneHeader(
            onBack = onBack,
            nodeLabel = stringResource(R.string.assessment_recommend_start_here),
            eyebrow =
                stringResource(
                    if (state.reassessment) R.string.assessment_recommend_reassess_eyebrow else R.string.assessment_recommend_eyebrow,
                ),
            title =
                if (state.reassessment) {
                    stringResource(R.string.assessment_recommend_reassess_title)
                } else {
                    stringResource(R.string.assessment_recommend_start_title, zones.forStage(FIRST_STAGE).name, FIRST_STAGE)
                },
            trailingTag =
                zones.all.getOrNull((FIRST_STAGE - 1) / LearnRunZones.STAGES_PER_ZONE + 1)?.let {
                    stringResource(R.string.assessment_recommend_next_zone, it.name)
                },
        )
        StageCard(
            eyebrow = AnnotatedText(stringResource(R.string.assessment_recommend_first_goal)),
            goal = state.firstGoal,
            state = state,
            reason = state.reason,
        )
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
        FailedNote(state)
    }
}

/** "조금 쉽게 시작" 확인(Figma 216). 쉬운 목표로 정하거나 기본 목표로 되돌린다. */
@Composable
private fun EasierConfirm(
    state: LadderRecommendUiState.Ready,
    onConfirm: () -> Unit,
    onRevert: () -> Unit,
    modifier: Modifier,
) {
    val defaultValue = goalText(state.firstGoal)
    val easierValue = goalText(state.easierGoal)
    val reduced = goalDelta(state.firstGoal, state.easierGoal)
    AssessmentDioramaFrame(
        background = firstZoneSky(),
        modifier = modifier,
        bottom = {
            LearnRunKeycapButton(
                text = stringResource(R.string.assessment_easier_confirm, easierValue, particle(easierValue)),
                onClick = onConfirm,
                enabled = !state.choosing,
                modifier = Modifier.testTag(LadderRecommendTestTags.EASIER_CONFIRM),
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.assessment_easier_revert, defaultValue, particle(defaultValue)),
                onClick = onRevert,
                style = LearnRunKeycapStyle.SECONDARY,
                enabled = !state.choosing,
                modifier = Modifier.testTag(LadderRecommendTestTags.EASIER_REVERT),
            )
        },
    ) {
        SceneHeader(
            onBack = onRevert,
            nodeLabel = stringResource(R.string.assessment_easier_reduced, reduced),
            eyebrow = stringResource(R.string.assessment_easier_eyebrow),
            title = stringResource(R.string.assessment_easier_title, FIRST_STAGE, easierValue, particle(easierValue)),
            leadingTag = stringResource(R.string.assessment_easier_fog),
        )
        val instead = stringResource(R.string.assessment_easier_instead, defaultValue, easierValue)
        StageCard(
            eyebrow = AnnotatedText(instead, struck = defaultValue),
            goal = state.easierGoal,
            state = state,
            reason = stringResource(R.string.assessment_easier_reason, defaultValue, reduced),
        )
        FailedNote(state)
    }
}

/** 섬 장면 위에 뒤로 키·진행 막대, 제목, 오른쪽 위 태그([trailingTag]) 또는 제목 아래 태그([leadingTag])를 겹친다. */
@Composable
private fun SceneHeader(
    onBack: (() -> Unit)?,
    nodeLabel: String,
    eyebrow: String,
    title: String,
    trailingTag: String? = null,
    leadingTag: String? = null,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    // 제목은 뒤로 키 줄 아래 lg만큼 띄운다(원본 top 108).
    val titleTop = assessmentTopBarGap() + LearnRunTheme.sizes.roundButton + spacing.lg
    Box(Modifier.fillMaxWidth().sceneGlow(colors.surface, START_GLOW)) {
        // 원본처럼 안개 태그는 섬 장면 뒤에 깔려 구름에 조금 가린다.
        if (leadingTag != null) {
            LearnRunTag(
                text = leadingTag,
                modifier =
                    Modifier
                        .padding(
                            start = spacing.xxl,
                            top = titleTop + LearnRunTheme.sizes.choiceTile + spacing.xl + spacing.xxl,
                        ).enterUp(),
            )
        }
        // 섬 장면은 장식이다. 출발 단계는 아래 카드가 글로 전한다.
        CityIslandScene(
            kind = if (leadingTag != null) CityIslandSceneKind.START_FOGGED else CityIslandSceneKind.START,
            fullSky = true,
            nodeLabel = nodeLabel,
            modifier = Modifier.fillMaxWidth().floating(),
        )
        AssessmentStepBar(onBack = onBack)
        Column(
            modifier = Modifier.padding(start = spacing.xxl, top = titleTop).enterUp(),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(text = eyebrow, style = LearnRunTheme.typography.labelSmall, color = colors.textStrong)
            Text(text = title, style = LearnRunTheme.typography.headlineLarge, color = colors.textPrimary)
        }
        if (trailingTag != null) {
            LearnRunTag(
                text = trailingTag,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = spacing.lg, top = titleTop - spacing.xxs),
            )
        }
    }
}

// 섬 왼쪽 구름 둘레 하늘에 번지는 빛.
private val START_GLOW = SceneGlow(centerX = 0.3f, centerY = 0.48f, radius = 0.6f, squash = 0.45f, alpha = 0.55f)

/** 카드 머리 한 줄. [struck]이 있으면 그 부분에 취소선을 긋는다(기본 16분 대신 14분). */
private class AnnotatedText(
    val text: String,
    val struck: String? = null,
)

/** 출발 단계 카드: 지형 엠블럼, 단계·목표 한 줄, 편한 페이스 범위(가운데 값), 이유. */
@Composable
private fun StageCard(
    eyebrow: AnnotatedText,
    goal: Goal,
    state: LadderRecommendUiState.Ready,
    reason: String,
) {
    val time = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val goalLine =
        stringResource(
            if (goal.axis == Axis.DURATION) R.string.assessment_goal_duration_line else R.string.assessment_goal_distance_line,
            goalText(goal),
        )
    LearnRunCard(
        modifier =
            Modifier
                .padding(horizontal = spacing.screenHorizontal)
                .fillMaxWidth()
                .enterUp(LearnRunTheme.motion.staggerMillis),
        contentPadding =
            PaddingValues(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.cardPadding, bottom = spacing.xxl),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            ZoneEmblem(zone = (FIRST_STAGE - 1) / LearnRunZones.STAGES_PER_ZONE, size = LearnRunTheme.sizes.iconTile)
            Column(modifier = Modifier.weight(1f)) {
                val label =
                    buildAnnotatedString {
                        val at = eyebrow.struck?.let { eyebrow.text.indexOf(it) } ?: -1
                        if (at < 0 || eyebrow.struck == null) {
                            append(eyebrow.text)
                        } else {
                            append(eyebrow.text.substring(0, at))
                            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(eyebrow.struck) }
                            append(eyebrow.text.substring(at + eyebrow.struck.length))
                        }
                    }
                Text(text = label, style = LearnRunTheme.typography.labelSmall, color = colors.textSecondary)
                Text(
                    text = stringResource(R.string.assessment_stage_goal, FIRST_STAGE, goalLine),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
            }
        }
        Spacer(Modifier.height(spacing.section))
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.surfaceTint)
                    .padding(horizontal = spacing.section, vertical = spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.assessment_recommend_pace_label),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textStrong,
                )
                Text(
                    text =
                        stringResource(
                            R.string.assessment_recommend_pace_middle,
                            time.pace((state.pace.fastSecPerKm + state.pace.slowSecPerKm) / 2),
                        ),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
            Text(
                text =
                    stringResource(
                        R.string.assessment_recommend_pace_range,
                        time.pace(state.pace.fastSecPerKm),
                        time.pace(state.pace.slowSecPerKm),
                    ),
                style = LearnRunTheme.typography.numberCard,
                color = colors.primaryText,
            )
        }
        Spacer(Modifier.height(spacing.section))
        Text(text = reason, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
    }
}

@Composable
private fun FailedNote(state: LadderRecommendUiState.Ready) {
    if (state.failed) {
        Text(
            text = stringResource(R.string.assessment_recommend_failed),
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.xl).padding(top = LearnRunTheme.spacing.lg),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.cautionText,
        )
    }
}

/** 기본 목표에서 쉬운 목표까지 줄어든 양(2분, 100m). */
@Composable
private fun goalDelta(
    first: Goal,
    easier: Goal,
): String =
    if (first.axis == Axis.DURATION) {
        durationText(((first.durationMs ?: 0) - (easier.durationMs ?: 0)).coerceAtLeast(0))
    } else {
        AssessmentFormat.goalDistance(((first.distanceMeters ?: 0.0) - (easier.distanceMeters ?: 0.0)).coerceAtLeast(0.0))
    }

/** [word] 끝소리에 맞춘 조사 으로/로. 받침이 없거나 ㄹ 받침, 영문 단위(km·m)는 "로"다. */
@Composable
private fun particle(word: String): String {
    val last = word.lastOrNull()
    val finalConsonant = if (last != null && last in HANGUL_FIRST..HANGUL_LAST) (last - HANGUL_FIRST) % JONG_COUNT else 0
    val euro = finalConsonant != 0 && finalConsonant != RIEUL
    return stringResource(if (euro) R.string.assessment_particle_euro else R.string.assessment_particle_ro)
}

// 한글 음절 블록: 받침 28개(0은 받침 없음, 8은 ㄹ)
private const val HANGUL_FIRST = '가'
private const val HANGUL_LAST = '힣'
private const val JONG_COUNT = 28
private const val RIEUL = 8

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
