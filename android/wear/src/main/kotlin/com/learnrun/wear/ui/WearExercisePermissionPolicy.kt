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

/**
 * 앱을 열 때 시스템 권한 창을 바로 띄울지. 그냥 열었으면 띄우지 않고 권한 안내 화면(이유 + 허용)을 먼저 보인다.
 * 휴대폰 "워치에서 허용하기"처럼 권한 딥링크로 처음 열렸을 때만 바로 묻는다(S15P31E104-599, QA 5차 F56).
 */
internal fun requestExerciseOnLaunch(
    firstCreate: Boolean,
    granted: Boolean,
    permissionDeepLink: Boolean,
): Boolean = firstCreate && !granted && permissionDeepLink

/** 자동 요청이나 중단된 요청은 제외하고, 사용자가 요청했는데도 권한이 없으면 설정 이동을 제안한다. */
internal fun offerExerciseSettings(
    userInitiated: Boolean,
    granted: Boolean,
    result: Map<String, Boolean>,
): Boolean = userInitiated && !granted && result.isNotEmpty()
