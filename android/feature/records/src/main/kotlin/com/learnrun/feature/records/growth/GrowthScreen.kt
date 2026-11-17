package com.learnrun.feature.records.growth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.feature.records.R
import com.learnrun.feature.records.list.RecordsMessage

@Composable
fun GrowthRoute(
    viewModel: GrowthViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    GrowthScreen(state, onBack, viewModel::retry, viewModel::openPastGoal, viewModel::closePastGoal)
}

/**
 * 성장세. 누적 기록, 거리·시간 변화, 성장 곡선, 페이스, 케이던스, 지난 목표 순이다.
 * [GrowthState.past]가 있으면 같은 화면 안에서 이전 목표 기록을 보이고, 뒤로 가기는 성장세로 돌아온다.
 */
@Composable
fun GrowthScreen(
    state: GrowthState,
    onBack: () -> Unit,
    onRetry: () -> Unit = {},
    onOpenPastGoal: (Id) -> Unit = {},
    onClosePastGoal: () -> Unit = {},
) {
    val past = state.past
    BackHandler(enabled = past != null, onBack = onClosePastGoal)
    val spacing = LearnRunTheme.spacing
    val mainScroll = rememberScrollState()
    key(past?.journey?.id) {
        val pastScroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .verticalScroll(if (past == null) mainScroll else pastScroll)
                // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
                .windowInsetsPadding(LearnRunTopBarDefaults.pageTopInsets)
                .padding(bottom = spacing.lg + LocalNavIslandInset.current)
                .testTag("records_growth"),
            // 위 여백·상단 바와 첫 카드 사이는 설정 하위 화면(LearnRunSettingsPage)과 같다.
            verticalArrangement = Arrangement.spacedBy(spacing.xxl),
        ) {
            LearnRunTopBar(
                title = stringResource(if (past == null) R.string.growth_title else R.string.growth_past_title),
                onBack = if (past == null) onBack else onClosePastGoal,
            )
            Column(
                Modifier.padding(horizontal = spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(spacing.section),
            ) {
                if (past == null) {
                    GrowthMainContent(state, onRetry, onOpenPastGoal)
                } else {
                    GrowthPastContent(past, onRetry)
                }
            }
        }
    }
}

@Composable
private fun GrowthMainContent(
    state: GrowthState,
    onRetry: () -> Unit,
    onOpenPastGoal: (Id) -> Unit,
) {
    val view = state.view
    when {
        state.failed -> {
            GrowthFailed(onRetry)
        }

        view == null -> {
            RecordsMessage(stringResource(R.string.growth_loading))
        }

        else -> {
            val track = growthTrack(view)
            view.totals?.let { GrowthTotalsCard(it) }
            GrowthCompareCard(track, view.startGoal)
            GrowthChartCard(track, view.startGoal)
            view.bodySignals?.let {
                GrowthPaceCard(it)
                GrowthCadenceCard(it)
            }
            // 지난 목표는 끝난 여정만, 최근에 끝난 것부터 둔다. 최고 기록이 없는 여정은 카드가 빼고, 남는 게 없으면 그리지 않는다.
            val ended =
                view.journeys.values
                    .filter { it.endedAt != null }
                    .sortedByDescending { it.endedAt }
            if (ended.isNotEmpty()) {
                GoalHistoryCard(ended, view.journeyBests, onOpenPastGoal)
            }
        }
    }
}

@Composable
private fun GrowthFailed(onRetry: () -> Unit) {
    LearnRunCard(Modifier.fillMaxWidth()) {
        RecordsMessage(stringResource(R.string.growth_failed))
        LearnRunTextButton(stringResource(R.string.growth_retry), onRetry)
    }
}

/** 이전 목표 기록. 목표 칩·어디까지 갔는지·기간을 머리에 두고, 그 여정에서 남긴 점만으로 그 여정 축의 변화 카드와 성장 곡선을 보인다. */
@Composable
private fun GrowthPastContent(
    past: GrowthPastState,
    onRetry: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val journey = past.journey
    Column(
        Modifier
            .fillMaxWidth()
            .clip(LearnRunTheme.shapes.inset)
            .background(colors.surfaceSunken)
            .padding(spacing.md)
            .testTag("growth_past_head"),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GrowthGoalChip(past.axis, journey.fixedGoal)
            Spacer(Modifier.weight(1f))
            past.lastStageNumber?.let {
                Text(
                    stringResource(R.string.growth_past_stage, it),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textStrong,
                )
            }
        }
        val from = monthDayText(journey.startedAt.localDate())
        val to = past.endedAt?.let { monthDayText(it.localDate()) }.orEmpty()
        Text(
            stringResource(R.string.growth_past_period, from, to),
            style = LearnRunTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
    val view = past.view
    when {
        past.failed -> {
            GrowthFailed(onRetry)
        }

        view == null -> {
            RecordsMessage(stringResource(R.string.growth_loading))
        }

        else -> {
            val track = growthTrack(view, past.axis, past.journey.kind == JourneyKind.HOLD)
            GrowthCompareCard(track, null)
            if (track.values.isNotEmpty()) GrowthChartCard(track, null)
        }
    }
}

@Preview(name = "성장세 · A 시간 고정", heightDp = 2200)
@Composable
private fun DurationGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(GrowthSamples.duration()), {}) }
}

@Preview(name = "성장세 · B 거리 고정", heightDp = 1600)
@Composable
private fun RecordGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(GrowthSamples.record()), {}) }
}

@Preview(name = "성장세 · C 도전 전(시간 고정)", heightDp = 1400)
@Composable
private fun EmptyDurationGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(GrowthSamples.emptyDuration()), {}) }
}

@Preview(name = "성장세 · D 거리 고정 완주 전", heightDp = 1400)
@Composable
private fun BeforeFinishGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(GrowthSamples.beforeFinish()), {}) }
}

@Preview(name = "성장세 · E 이전 목표 기록", heightDp = 1200)
@Composable
private fun PastGoalGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthSamples.past(), {}) }
}

@Preview(name = "성장세 · 불러오는 중")
@Composable
private fun LoadingGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(), {}) }
}

@Preview(name = "성장세 · 조회 실패")
@Composable
private fun FailedGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(failed = true), {}) }
}

@Preview(name = "성장세 · 빈 기록")
@Composable
private fun EmptyGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(GrowthView(null, null, emptyList(), emptyList(), emptyList(), emptyList())), {}) }
}
