package com.learnrun.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.wear.compose.material3.MaterialTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.wear.run.WearRunUiState
import java.util.UUID

/** 시안 확인용 예시. 실제 앱 상태나 센서 데이터에는 사용하지 않는다. */
@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun PhoneWatchPreview() {
    MaterialTheme { WearRunScreen(phoneWatchState(), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PhoneWatchMissingHeartRatePreview() {
    MaterialTheme { WearRunScreen(phoneWatchState().copy(heartRateBpm = null), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PhoneWatchStalePreview() {
    MaterialTheme { WearRunScreen(phoneWatchState().copy(display = null), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Preview(device = "id:wearos_large_round", showSystemUi = true)
@Composable
private fun PhoneWatchPausedPreview() {
    val state = phoneWatchState()
    MaterialTheme { WearRunScreen(state.copy(paused = true, display = state.display!!.copy(state = RunSessionState.PAUSED)), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true, fontScale = 1.3f)
@Composable
private fun PhoneWatchLargeTextPreview() {
    MaterialTheme { WearRunScreen(phoneWatchState(), {}) }
}

private fun phoneWatchState() =
    WearRunUiState.PhoneWatch(
        152,
        false,
        display =
            WatchRunDisplaySnapshot(
                Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000489")),
                1,
                0,
                RunSessionState.RUNNING,
                575_000,
                1250.0,
                455.0,
                PaceState.FAST,
                170.0,
                null,
                750.0,
                false,
                0.625,
                false,
            ),
    )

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
private fun IdlePreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.Idle, {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun ButtonStatesPreview() {
    MaterialTheme {
        WearScreenFrame {
            WearActionButton("확인", {})
            WearActionButton("확인", {}, enabled = false)
            WearActionButton("돌아가기", {}, primary = false)
        }
    }
}
