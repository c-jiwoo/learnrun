package com.learnrun.feature.tracking.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import java.util.UUID

internal data class JourneyPreviewCase(
    val snapshot: RunSessionSnapshot,
    val panel: RunPanel,
)

internal class JourneyPreviewProvider : PreviewParameterProvider<JourneyPreviewCase> {
    private val base =
        RunSessionSnapshot(
            runId = Id(UUID.fromString("00000000-0000-4000-8000-000000000006")),
            kind = RunKind.CHALLENGE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 600_000,
            movingMs = 600_000,
            distanceMeters = 1234.0,
            currentPaceSecPerKm = 450.0,
            averagePaceSecPerKm = 450.0,
            paceState = null,
            targetPace = null,
            cadenceSpm = 170.0,
            cadenceSource = null,
            heartRateBpm = null,
            remaining = Remaining.Time(1_200_000),
            goalCompleted = false,
            currentSplitIndex = 1,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
            continuousGoalMs = 1_800_000,
            currentContinuousMs = 600_000,
            maxContinuousMs = 600_000,
            goalDistanceMeters = 3970.0,
            remainingDistanceMeters = 2736.0,
            journeyKind = JourneyKind.EXTEND,
        )
    private val reduce = base.copy(journeyKind = JourneyKind.REDUCE, continuousGoalMs = null, remaining = Remaining.Distance(2736.0))
    private val holdTime = base.copy(journeyKind = JourneyKind.HOLD, goalDistanceMeters = null, remainingDistanceMeters = null)
    private val holdDistance =
        reduce.copy(
            journeyKind = JourneyKind.HOLD,
            currentContinuousDistanceMeters = 800.0,
            maxContinuousDistanceMeters = 1000.0,
        )

    // 일시정지와 버티기 쉬는 시간 제한(006 FR-044). 버티기는 자동 종료까지 남은 초를 보인다.
    private val paused = RunSessionState.PAUSED
    private val manual = com.learnrun.core.domain.model.run.PauseKind.MANUAL
    private val extendPaused = base.copy(state = paused, pauseKind = manual)
    private val holdTimePaused = holdTime.copy(state = paused, pauseKind = manual, restRemainingMs = 18_000)
    private val holdDistancePaused = holdDistance.copy(state = paused, pauseKind = manual, restRemainingMs = 4_000)
    private val holdTimeStopped = holdTime.copy(stopped = true, restRemainingMs = 24_000)

    // 자동 종료를 끈 러닝이 목표를 채운 순간의 카드(006 FR-025, 2026-11-17). 늘리기·줄이기·버티기 거리.
    private val extendGoal =
        base.copy(
            goalCompleted = true,
            continuesAfterGoal = true,
            remaining = Remaining.Time(0),
            movingMs = 1_800_000,
            elapsedMs = 1_830_000,
        )
    private val reduceGoal =
        reduce.copy(goalCompleted = true, continuesAfterGoal = true, remaining = Remaining.Distance(0.0), distanceMeters = 3990.0)
    private val holdDistanceGoal =
        holdDistance.copy(
            goalCompleted = true,
            continuesAfterGoal = true,
            remaining = Remaining.Distance(0.0),
            maxContinuousDistanceMeters = 3970.0,
        )

    override val values =
        sequenceOf(
            JourneyPreviewCase(extendPaused, RunPanel.LIVE),
            JourneyPreviewCase(holdTimePaused, RunPanel.LIVE),
            JourneyPreviewCase(holdDistancePaused, RunPanel.LIVE),
            JourneyPreviewCase(holdTimeStopped, RunPanel.LIVE),
            JourneyPreviewCase(base, RunPanel.LIVE),
            JourneyPreviewCase(reduce, RunPanel.LIVE),
            JourneyPreviewCase(holdTime, RunPanel.LIVE),
            JourneyPreviewCase(holdDistance, RunPanel.LIVE),
            JourneyPreviewCase(base, RunPanel.END_CONFIRM),
            JourneyPreviewCase(reduce, RunPanel.END_CONFIRM),
            JourneyPreviewCase(holdDistance, RunPanel.END_CONFIRM),
            JourneyPreviewCase(extendGoal, RunPanel.LIVE),
            JourneyPreviewCase(reduceGoal, RunPanel.LIVE),
            JourneyPreviewCase(holdDistanceGoal, RunPanel.LIVE),
        )
}

@Preview(name = "여정별 러닝·종료 확인·목표 도달", widthDp = 390, heightDp = 800)
@Composable
internal fun RunJourneyPreview(
    @PreviewParameter(JourneyPreviewProvider::class) case: JourneyPreviewCase,
) {
    LearnRunTheme {
        RunScreen(
            state = RunUiState(case.snapshot),
            onPause = {},
            onResume = {},
            onFinish = {},
            onRecover = {},
            onDismissNotice = {},
            initialPanel = case.panel,
        )
    }
}
