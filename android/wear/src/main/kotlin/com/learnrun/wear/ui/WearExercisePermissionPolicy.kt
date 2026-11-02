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
    this == WearRunAction.Start || this == WearRunAction.Continue || this == WearRunAction.Resume || this == WearRunAction.RetryGps

/** 자동 요청이나 중단된 요청은 제외하고, 사용자가 요청했는데도 권한이 없으면 설정 이동을 제안한다. */
internal fun offerExerciseSettings(
    userInitiated: Boolean,
    granted: Boolean,
    result: Map<String, Boolean>,
): Boolean = userInitiated && !granted && result.isNotEmpty()
