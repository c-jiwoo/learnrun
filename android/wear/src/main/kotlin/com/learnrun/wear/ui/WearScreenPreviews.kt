package com.learnrun.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.wear.compose.material3.MaterialTheme
import com.learnrun.wear.run.WearRunUiState

/** 시안 확인용 예시. 실제 앱 상태나 센서 데이터에는 사용하지 않는다. */
@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PhoneWatchPreview() {
    MaterialTheme { WearRunScreen(WearRunUiState.PhoneWatch(152, false), {}) }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun PermissionPreview() {
    MaterialTheme { WearExercisePermissionScreen {} }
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
