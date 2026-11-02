package com.learnrun.wear.ui

import com.learnrun.wear.run.WearRunUiState

/** 기록 조회·포기·종료는 허용하고 센서를 시작하는 준비 화면과 조작에만 운동 권한을 요구한다. */
internal fun showExercisePermission(
    state: WearRunUiState,
    granted: Boolean,
): Boolean =
    !granted &&
        (
            state is WearRunUiState.Ready || state is WearRunUiState.NeedsLocation ||
                (state is WearRunUiState.NoPrep && state.pendingTransfers == 0)
        )

internal fun WearRunAction.requiresExercisePermission(): Boolean =
    this == WearRunAction.Start || this == WearRunAction.Continue || this == WearRunAction.Resume
