package com.learnrun.feature.foundation.permission

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.permission.PermissionFlow
import com.learnrun.core.domain.permission.PermissionFlowProgress
import com.learnrun.core.domain.port.PermissionStateProvider
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PermissionFlowStep {
    EXPLAIN,
    BACKGROUND_LOCATION,
    LOCATION_DENIED,

    // 권한 흐름을 마쳤다. 화면은 배터리 안내(US3)로 넘긴다.
    BATTERY_GUIDE,
}

data class PermissionFlowUiState(
    val step: PermissionFlowStep = PermissionFlowStep.EXPLAIN,
    val permission: PermissionState? = null,
    // 위치 거부 안내에서 OS가 더 묻지 않는 상태다. 버튼을 설정으로 가는 것 하나만 둔다.
    val locationBlocked: Boolean = false,
)

/**
 * 권한 설명 → 단계별 요청 → 배터리 안내까지의 화면 상태(US2).
 * 다음 행동은 provider(PermissionFlow 규칙)가 정하고, OS 요청은 [launches]로 내보내 UI adapter가 실행한다.
 */
class PermissionFlowViewModel(
    private val provider: PermissionStateProvider,
) : ViewModel() {
    private val state = MutableStateFlow(PermissionFlowUiState())
    val uiState: StateFlow<PermissionFlowUiState> = state.asStateFlow()

    // 이번 화면의 흐름에서 이미 묻거나 건너뛴 단계. provider는 Singleton이라 화면을 다시 열면 처음부터 묻도록 여기서 든다.
    private var progress = PermissionFlowProgress()

    private val launchRequests = Channel<PermissionAction>(Channel.BUFFERED)
    val launches: Flow<PermissionAction> = launchRequests.receiveAsFlow()

    init {
        viewModelScope.launch {
            provider.observe().collect { permission -> state.update { it.copy(permission = permission) } }
        }
    }

    fun onContinue() = perform { advance() }

    fun onBackgroundConfirm() = launch(PermissionAction.ExplainBackgroundLocation)

    fun onSkipBackground() =
        perform {
            progress = progress.after(PermissionAction.ExplainBackgroundLocation)
            advance()
        }

    fun onRetryLocation() = perform { launch(PermissionFlow.retryLocation(provider.refresh())) }

    fun onOpenSettings() = launch(provider.openSettings())

    /** 위치 없이 다음 단계로 간다. 위치 NONE은 달리기 시작만 막는다(US2 AS3). */
    fun onNextFromDenied() =
        perform {
            progress = progress.after(PermissionAction.RequestForegroundLocation)
            advance()
        }

    /** UI adapter가 OS 요청이나 설정 화면에서 돌아왔다. */
    fun onActionResult(
        action: PermissionAction,
        canAskAgain: Boolean?,
    ) = perform {
        progress = progress.after(action)
        val permission = provider.onActionResult(action, canAskAgain)
        val locationStep = action == PermissionAction.RequestForegroundLocation || action == PermissionAction.OpenAppSettings
        if (locationStep && permission.location == LocationPermission.NONE) {
            moveTo(PermissionFlowStep.LOCATION_DENIED, locationBlocked = locationBlockedAfter(action, permission))
        } else {
            advance()
        }
    }

    private suspend fun advance() {
        when (val action = provider.requestNext(progress)) {
            null, PermissionAction.ShowBatteryGuide -> {
                moveTo(PermissionFlowStep.BATTERY_GUIDE)
            }

            PermissionAction.ExplainBackgroundLocation -> {
                moveTo(PermissionFlowStep.BACKGROUND_LOCATION)
            }

            // 처음부터 다시 묻지 못하는 상태면 거절 안내에서 설정 버튼을 보여 준다.
            PermissionAction.OpenAppSettings -> {
                moveTo(PermissionFlowStep.LOCATION_DENIED, locationBlocked = true)
            }

            PermissionAction.RequestForegroundLocation, PermissionAction.RequestActivity, PermissionAction.RequestNotification -> {
                moveTo(PermissionFlowStep.EXPLAIN)
                launchRequests.send(action)
            }
        }
    }

    /**
     * 위치를 아직 못 받았을 때 OS가 더 묻지 않는 상태인지. OS 요청 결과는 provider가 받은 판정(locationCanRequest)을 따른다.
     * 설정에서 돌아온 경우 provider는 "매번 묻기"로 바꿨을 수 있어 다시 물을 수 있다고 보지만, 여전히 거부면 설정 버튼을 그대로 둔다.
     */
    private fun locationBlockedAfter(
        action: PermissionAction,
        permission: PermissionState,
    ): Boolean = action == PermissionAction.OpenAppSettings || !permission.locationCanRequest

    // 막힘 표시는 위치 거부 단계에서만 뜻이 있어 단계를 바꿀 때마다 다시 정한다.
    private fun moveTo(
        step: PermissionFlowStep,
        locationBlocked: Boolean = false,
    ) = state.update { it.copy(step = step, locationBlocked = locationBlocked) }

    private fun launch(action: PermissionAction) {
        viewModelScope.launch { launchRequests.send(action) }
    }

    private fun perform(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
