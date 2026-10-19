package com.learnrun.feature.foundation.battery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.port.PermissionStateProvider
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 배터리 안내에서 여는 OS 설정 화면. 실제 intent는 [BatterySettingsLauncher]가 만든다. */
enum class BatterySettingsTarget {
    BATTERY_OPTIMIZATION,

    // 삼성은 앱 정보 > 배터리에서 '제한 없음'을 고른다.
    APP_DETAILS,
}

data class BatteryGuideUiState(
    val samsung: Boolean,
    val seen: Boolean = false,
)

/**
 * 배터리 안내(US3, FR-011). 권한 흐름 다음 단계이자 설정 "기록이 끊겨요"의 재진입 화면이다.
 * 확인·건너뛰기 모두 [PermissionAction.ShowBatteryGuide] 결과로 알려 batteryGuideSeen을 남긴다.
 */
class BatteryGuideViewModel(
    private val provider: PermissionStateProvider,
    manufacturer: String,
) : ViewModel() {
    private val samsung = isSamsung(manufacturer)

    val uiState: StateFlow<BatteryGuideUiState> =
        provider
            .observe()
            .map { BatteryGuideUiState(samsung = samsung, seen = it.batteryGuideSeen) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, BatteryGuideUiState(samsung = samsung))

    private val launchRequests = Channel<BatterySettingsTarget>(Channel.BUFFERED)
    val launches: Flow<BatterySettingsTarget> = launchRequests.receiveAsFlow()

    private val finishEvents = Channel<Unit>(Channel.BUFFERED)
    val finished: Flow<Unit> = finishEvents.receiveAsFlow()

    fun onOpenBatterySettings() = launch(BatterySettingsTarget.BATTERY_OPTIMIZATION)

    fun onOpenAppDetails() = launch(BatterySettingsTarget.APP_DETAILS)

    fun onDone() = finish()

    /** "나중에". 건너뛰어도 설정에서 다시 볼 수 있다(FR-011). */
    fun onSkip() = finish()

    private fun finish() {
        viewModelScope.launch {
            provider.onActionResult(PermissionAction.ShowBatteryGuide)
            finishEvents.send(Unit)
        }
    }

    private fun launch(target: BatterySettingsTarget) {
        viewModelScope.launch { launchRequests.send(target) }
    }
}

internal fun isSamsung(manufacturer: String): Boolean = manufacturer.trim().equals("samsung", ignoreCase = true)
