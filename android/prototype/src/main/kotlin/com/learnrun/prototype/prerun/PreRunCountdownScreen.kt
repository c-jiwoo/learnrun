package com.learnrun.prototype.prerun

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.prototype.R
import com.learnrun.core.designsystem.R as DesignR

/** 출발 직전 카운트다운(Figma 220:2). GPS가 튈 수 있다는 안내를 달리기마다 한 번 보여 준다(FR-019). */
@Immutable
data class PreRunCountdownUiState(
    val count: Int,
    val kind: RunKind,
    val stage: Int,
    val goalMinutes: Int,
    val paceFastSecPerKm: Double,
    val paceSlowSecPerKm: Double,
    val gps: GpsStatus,
) {
    companion object {
        const val START_COUNT = 3

        fun from(state: PreRunStartUiState) =
            PreRunCountdownUiState(
                count = START_COUNT,
                kind = state.kind,
                stage = state.stage,
                goalMinutes = state.goalMinutes,
                paceFastSecPerKm = state.paceFastSecPerKm,
                paceSlowSecPerKm = state.paceSlowSecPerKm,
                gps = state.gps,
            )
    }
}

@Composable
fun PreRunCountdownScreen(
    state: PreRunCountdownUiState,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val time = LocalTimeFormatter.current
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.screen)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LearnRunTheme.spacing.screenHorizontal, vertical = LearnRunTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LearnRunTag(
            stringResource(
                R.string.prerun_countdown_tag,
                LearnRunTheme.zones.forStage(state.stage).name,
                state.stage,
                kindLabel(state.kind),
            ),
        )
        Text(
            text = stringResource(R.string.prerun_countdown_title, state.goalMinutes),
            style = LearnRunTheme.typography.display,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.md).semantics { heading() },
        )
        val paceRange = stringResource(R.string.prerun_pace_range, time.pace(state.paceFastSecPerKm), time.pace(state.paceSlowSecPerKm))
        val paceLine = stringResource(R.string.prerun_countdown_pace, paceRange)
        val paceStyle =
            LearnRunTheme.typography.numberSmall
                .toSpanStyle()
                .merge(SpanStyle(color = colors.primaryText))
        Text(
            text =
                buildAnnotatedString {
                    append(paceLine)
                    val start = paceLine.indexOf(paceRange)
                    if (start >= 0) addStyle(paceStyle, start, start + paceRange.length)
                },
            style = LearnRunTheme.typography.bodySmall,
            color = colors.textStrong,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.xs),
        )
        CountdownRing(state.count, Modifier.padding(top = LearnRunTheme.spacing.lg))
        StepDots(state.count, Modifier.padding(top = LearnRunTheme.spacing.lg))
        LearnRunCard(Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.xl), contentPadding = PaddingValues()) {
            RunMap(
                meters = 0,
                dot =
                    when (state.gps) {
                        GpsStatus.READY -> RunMapDot.RUN
                        GpsStatus.SEARCHING, GpsStatus.SLOW -> RunMapDot.WEAK
                        else -> RunMapDot.NONE
                    },
                contentDescription = stringResource(R.string.prerun_map_description),
                tag = stringResource(R.string.prerun_map_tag_start),
                fade = false,
                padTop = RunMapDefaults.CardPadding,
                padBottom = RunMapDefaults.CardPadding,
                modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
            )
        }
        LearnRunCard(
            Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.lg),
            contentPadding = PaddingValues(horizontal = LearnRunTheme.spacing.lg, vertical = LearnRunTheme.spacing.section),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                Box(
                    Modifier
                        .clip(LearnRunTheme.shapes.segmentOption)
                        .background(colors.warningBackground)
                        .padding(LearnRunTheme.spacing.xs),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_info),
                        contentDescription = null,
                        tint = colors.warningText,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                }
                Column {
                    Text(
                        PreRunPhrases.text(PreRunPhrases.GPS_JUMP_NOTICE),
                        style = LearnRunTheme.typography.label,
                        color = colors.textPrimary,
                    )
                    Text(
                        stringResource(R.string.prerun_countdown_voice),
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
                    )
                }
            }
        }
        Spacer(Modifier.height(LearnRunTheme.spacing.lg))
        LearnRunKeycapButton(
            text = stringResource(R.string.prerun_countdown_cancel),
            onClick = onCancel,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.xxs),
        )
    }
}

@Composable
private fun CountdownRing(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.prerun_countdown_a11y, count)
    Box(
        modifier =
            modifier
                .size(LearnRunTheme.sizes.countdownRing)
                .semantics {
                    contentDescription = description
                    liveRegion = LiveRegionMode.Polite
                },
        contentAlignment = Alignment.Center,
    ) {
        Image(painter = painterResource(R.drawable.prototype_countdown_ring), contentDescription = null, modifier = Modifier.fillMaxSize())
        Text(
            text = "$count",
            style = LearnRunTheme.typography.countdown,
            color = LearnRunTheme.colors.primaryText,
            modifier = Modifier.padding(bottom = LearnRunTheme.spacing.sm),
        )
    }
}

// 3·2·1 중 지금 몇 번째인지. 지난 단계와 남은 단계를 모두 작은 점으로 둔다.
@Composable
private fun StepDots(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        for (step in PreRunCountdownUiState.START_COUNT downTo 1) {
            val active = step == count
            Box(
                Modifier
                    .height(LearnRunTheme.sizes.stepDot)
                    .width(if (active) LearnRunTheme.sizes.stepDotActive else LearnRunTheme.sizes.stepDot)
                    .clip(LearnRunTheme.shapes.pill)
                    .then(if (active) Modifier.background(colors.primary.brush()) else Modifier.background(colors.keyLip)),
            )
        }
    }
}

@Preview(name = "3 (220:2)", heightDp = 844)
@Composable
private fun PreRunCountdownPreview() {
    LearnRunTheme {
        PreRunCountdownScreen(PreRunCountdownUiState.from(PreRunSamples.challengeSearching.copy(gps = GpsStatus.READY)), onCancel = {})
    }
}

@Preview(name = "1", heightDp = 844)
@Composable
private fun PreRunCountdownLastPreview() {
    LearnRunTheme {
        PreRunCountdownScreen(
            PreRunCountdownUiState.from(PreRunSamples.challengeSearching.copy(gps = GpsStatus.READY)).copy(count = 1),
            onCancel = {},
        )
    }
}
