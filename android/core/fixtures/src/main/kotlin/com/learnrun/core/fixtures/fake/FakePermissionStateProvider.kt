package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.LocationRevocation
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.permission.PermissionFlow
import com.learnrun.core.domain.permission.PermissionFlowProgress
import com.learnrun.core.domain.port.PermissionStateProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * 화면·ViewModel 테스트용 [PermissionStateProvider]. OS 상태는 [updateOs]로 바꾸고 다음 [refresh]에 반영된다.
 * 기본값은 API 34 기기에서 아무 권한도 주지 않은 상태다.
 */
class FakePermissionStateProvider(
    private val clock: Clock,
    initial: PermissionState = deniedState(clock),
) : PermissionStateProvider {
    private var os = initial
    private val state = MutableStateFlow(initial)
    private val revocations = MutableSharedFlow<LocationRevocation>(extraBufferCapacity = 8)

    var refreshCount = 0
        private set

    fun updateOs(transform: (PermissionState) -> PermissionState) {
        os = transform(os)
    }

    override fun observe(): Flow<PermissionState> = state.asStateFlow()

    override fun locationRevocations(): Flow<LocationRevocation> = revocations.asSharedFlow()

    override suspend fun refresh(): PermissionState {
        refreshCount++
        val previous = state.value
        val canRequest = os.location != LocationPermission.NONE || previous.locationCanRequest
        val next = os.copy(locationCanRequest = canRequest, batteryGuideSeen = previous.batteryGuideSeen, observedAt = clock.now())
        if (next.location < previous.location) revocations.tryEmit(LocationRevocation(previous.location, next.location, next.observedAt))
        os = next
        state.value = next
        return next
    }

    override suspend fun requestNext(progress: PermissionFlowProgress): PermissionAction? = PermissionFlow.next(refresh(), progress)

    override suspend fun onActionResult(
        action: PermissionAction,
        canAskAgain: Boolean?,
    ): PermissionState {
        // 실제 provider처럼 설정에서 돌아오면 다시 요청할 수 있다고 본다.
        val canRequest = if (action == PermissionAction.OpenAppSettings) true else canAskAgain
        if ((action == PermissionAction.RequestForegroundLocation || action == PermissionAction.OpenAppSettings) && canRequest != null) {
            os = os.copy(locationCanRequest = canRequest)
            state.value = state.value.copy(locationCanRequest = canRequest)
        }
        if (action == PermissionAction.ShowBatteryGuide) state.value = state.value.copy(batteryGuideSeen = true)
        return refresh()
    }

    override fun openSettings(): PermissionAction = PermissionAction.OpenAppSettings

    companion object {
        val DEVICE_ID = Id(UUID.fromString("33333333-3333-4333-8333-333333333333"))

        fun deniedState(clock: Clock): PermissionState =
            PermissionState(
                deviceId = DEVICE_ID,
                location = LocationPermission.NONE,
                activity = GrantState.DENIED,
                notification = GrantState.DENIED,
                batteryGuideSeen = false,
                locationCanRequest = true,
                activityApplicable = true,
                notificationApplicable = true,
                observedAt = clock.now(),
            )
    }
}
