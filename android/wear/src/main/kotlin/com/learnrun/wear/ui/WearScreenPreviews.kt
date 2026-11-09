package com.learnrun.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.wear.compose.material3.MaterialTheme
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.wear.run.WearRunSnapshot
import com.learnrun.wear.run.WearRunUiState

/** 시안 확인용 예시. 실제 앱 상태나 센서 데이터에는 사용하지 않는다. */
@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PhoneWatchPreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.PhoneWatch(152, false, maxHeartRateBpm = 200), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PhoneWatchMissingHeartRatePreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.PhoneWatch(null, false, maxHeartRateBpm = 200), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PhoneWatchFullGaugePreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.PhoneWatch(210, false, maxHeartRateBpm = 200), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PermissionPreview() {
    MaterialTheme { WearExercisePermissionScreen {} }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PermissionSettingsPreview() {
    MaterialTheme { WearExercisePermissionSettingsScreen({}, {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun NoPreparationPreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.NoPrep(), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun ButtonStatesPreview() {
    MaterialTheme {
        WearScreenFrame {
            WearActionButton("시작", {})
            WearActionButton("시작", {}, enabled = false)
            WearActionButton("여기서 끝내기", {}, primary = false)
        }
    }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun RunningPreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.Running(runningSnapshot(), durationAxis = false), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun PausedPreview() {
    MaterialTheme {
        WearRunScreen(
            WearRunUiState.Running(
                runningSnapshot().copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL),
                durationAxis = false,
            ),
            {},
        )
    }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun ExtendJourneyPreview() {
    MaterialTheme {
        WearRunScreen(
            WearRunUiState.Running(
                runningSnapshot().copy(
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
                    remainingMs = 900_000,
                    targetDurationMs = 1_800_000,
                    remainingMeters = 1700.0,
                ),
                durationAxis = true,
            ),
            {},
        )
    }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun HoldDistanceJourneyPreview() {
    MaterialTheme {
        WearRunScreen(
            WearRunUiState.Running(
                runningSnapshot().copy(
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                    currentContinuousDistanceMeters = 250.0,
                    maxContinuousDistanceMeters = 800.0,
                    targetDistanceMeters = 1000.0,
                    remainingMeters = 750.0,
                ),
                durationAxis = false,
            ),
            {},
        )
    }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun ReduceJourneyPreview() {
    MaterialTheme {
        WearRunScreen(
            WearRunUiState.Running(
                runningSnapshot().copy(
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.REDUCE,
                    targetDistanceMeters = 2000.0,
                ),
                durationAxis = false,
            ),
            {},
        )
    }
}

private fun runningSnapshot() =
    WearRunSnapshot(
        state = RunSessionState.RUNNING,
        pauseKind = null,
        elapsedMs = 575_000,
        movingMs = 575_000,
        distanceMeters = 1_250.0,
        currentPaceSecPerKm = 455.0,
        averagePaceSecPerKm = 460.0,
        heartRateBpm = 152,
        cadenceSpm = 170.0,
        paceState = PaceState.FAST,
        targetPace = null,
        remainingMs = null,
        remainingMeters = 750.0,
        goalCompleted = false,
        signalLost = true,
    )
