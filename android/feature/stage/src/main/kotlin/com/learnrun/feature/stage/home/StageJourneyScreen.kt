package com.learnrun.feature.stage.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunSmallRoundIconButton
import com.learnrun.core.designsystem.component.diorama.JourneyZoneText
import com.learnrun.core.designsystem.component.diorama.StageJourneyMap
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.journeyKindText
import com.learnrun.feature.stage.stageGoalText
import kotlin.math.min
import com.learnrun.core.designsystem.R as DesignR

/**
 * 전체 여정: 1~이번 여정 단계 수(stage-1.x 사다리는 30)의 섬을 세로로 쌓은 지도. 처음 열면 지금 단계 섬이 화면 가운데 오도록 내려 둔다.
 * 노드를 누르면 [onStageTap]으로 그 단계를 홈에서 연다(잠긴 단계는 승급 안내). 위 막대의 뒤로 키는 [onBack].
 */
@Composable
internal fun StageJourneyScreen(
    plan: TodayRunPlan,
    onBack: () -> Unit,
    onStageTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val density = LocalDensity.current
    val current = plan.current()
    val stageCount = plan.stageCount()
    val journey = plan.journey
    // 섬이 있는 지형만 이름표를 달고, 마지막 지형의 범위는 여정 마지막 단계에서 끝낸다.
    val zones = LearnRunTheme.zones.all.take(zoneOf(stageCount) + 1)
    val zoneTexts =
        zones.mapIndexed { z, palette ->
            val first = zoneFirstStage(z)
            val status =
                when {
                    zoneLastStage(z) < current -> R.string.stage_journey_zone_passed
                    first <= current -> R.string.stage_journey_zone_current
                    else -> R.string.stage_journey_zone_locked
                }
            JourneyZoneText(
                name = palette.name,
                range = stringResource(R.string.stage_journey_zone_range, first, min(zoneLastStage(z), stageCount)),
                status = stringResource(status),
            )
        }
    val statusTop = with(density) { WindowInsets.safeDrawing.getTop(this).toDp() }
    BoxWithConstraints(modifier.testTag("stage_journey")) {
        val scroll = rememberScrollState()
        val viewport = constraints.maxHeight
        val width = maxWidth
        LaunchedEffect(current) {
            withFrameNanos { }
            // 지금 단계 섬 높이(원본 지도 좌표 300 + 단계 간격 170)를 화면 가운데로
            val y = with(density) { ((MAP_TOP + (stageCount - current) * MAP_STEP) * width.value / MAP_WIDTH).dp.roundToPx() }
            scroll.scrollTo((y - viewport / 2).coerceAtLeast(0))
        }
        Column(Modifier.verticalScroll(scroll)) {
            StageJourneyMap(
                currentStage = current,
                zones = zoneTexts,
                startLabel = stringResource(R.string.stage_journey_start),
                stageCount = stageCount,
                maxReached = plan.maxReached(),
                pickText = stringResource(R.string.stage_home_pick_today),
                contentDescription =
                    stringResource(R.string.stage_journey_description, stageCount, LearnRunTheme.zones.forStage(current).name, current),
                onNodeClick = onStageTap,
                nodeModifier = { stage -> Modifier.testTag("stage_journey_node_$stage") },
                modifier = Modifier.fillMaxWidth(),
            ) { stage, state ->
                val goal = plan.goalText(plan.goalFor(stage))
                Text(
                    if (state == StageNodeState.CURRENT) {
                        stringResource(R.string.stage_current_stage, stage)
                    } else {
                        stringResource(R.string.stage_home_stage_number, stage)
                    },
                    style = LearnRunTheme.typography.micro,
                    maxLines = 1,
                )
                Text(
                    if (state == StageNodeState.NEXT) stringResource(R.string.stage_home_island_challenge, goal) else goal,
                    style = LearnRunTheme.typography.caption,
                    maxLines = 1,
                )
            }
        }
        LearnRunCard(
            modifier =
                Modifier
                    .padding(top = max(statusTop, LearnRunTheme.sizes.touchTarget))
                    .padding(horizontal = spacing.screenHorizontal)
                    .fillMaxWidth(),
            contentPadding = PaddingValues(start = spacing.sm, end = spacing.lg, top = spacing.sm, bottom = spacing.sm),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                LearnRunSmallRoundIconButton(
                    icon = DesignR.drawable.ic_lucide_chevron_left,
                    contentDescription = stringResource(R.string.stage_journey_back),
                    onClick = onBack,
                    size = LearnRunTheme.sizes.roundButton,
                    face = colors.surfaceTint,
                    lip = false,
                    modifier = Modifier.testTag("stage_journey_back"),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.stage_journey_title),
                        color = colors.textPrimary,
                        style = LearnRunTheme.typography.headline,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        if (journey != null) {
                            val goal = stageGoalText(journey.journeyGoal, journey.kind)
                            stringResource(
                                R.string.stage_journey_subtitle_journey,
                                journey.journeyIndex,
                                journeyKindText(journey.kind),
                                stringResource(
                                    if (journey.intermediateGoal) {
                                        R.string.stage_home_journey_intermediate_goal
                                    } else {
                                        R.string.stage_home_journey_goal
                                    },
                                    goal,
                                ),
                            )
                        } else {
                            stringResource(R.string.stage_journey_subtitle, LAST_STAGE)
                        },
                        color = colors.textSecondary,
                        style = LearnRunTheme.typography.micro,
                        maxLines = 1,
                    )
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        stringResource(R.string.stage_journey_count, current),
                        color = colors.primaryText,
                        style = LearnRunTheme.typography.numberStat,
                        modifier = Modifier.testTag("stage_journey_count"),
                    )
                    Text(
                        stringResource(R.string.stage_journey_count_total, stageCount),
                        color = colors.textSecondary,
                        style = LearnRunTheme.typography.caption,
                        modifier = Modifier.testTag("stage_journey_count_total"),
                    )
                }
            }
        }
    }
}

// 원본 전체 여정 지도의 섬 높이 규칙(폭 390 기준). 처음 스크롤 위치를 잡을 때만 쓴다.
private const val MAP_WIDTH = 390f
private const val MAP_TOP = 300f
private const val MAP_STEP = 170f
