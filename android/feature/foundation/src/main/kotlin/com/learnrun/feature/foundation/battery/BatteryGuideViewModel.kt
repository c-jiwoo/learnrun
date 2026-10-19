package com.learnrun.feature.foundation.battery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.port.PermissionStateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    // 저장하고 넘어가는 중. 완료·나중에 버튼을 막는다.
    val finishing: Boolean = false,
    // 열 수 있는 설정 화면이 하나도 없었다.
    val settingsUnavailable: Boolean = false,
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

    private val finishing = MutableStateFlow(false)
    private val settingsUnavailable = MutableStateFlow(false)
    private var finishJob: Job? = null

    val uiState: StateFlow<BatteryGuideUiState> =
        combine(provider.observe(), finishing, settingsUnavailable) { permission, finishing, unavailable ->
            BatteryGuideUiState(
                samsung = samsung,
                seen = permission.batteryGuideSeen,
                finishing = finishing,
                settingsUnavailable = unavailable,
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, BatteryGuideUiState(samsung = samsung))

    private val launchRequests = Channel<BatterySettingsTarget>(Channel.BUFFERED)
    val launches: Flow<BatterySettingsTarget> = launchRequests.receiveAsFlow()

    private val finishEvents = Channel<Unit>(Channel.BUFFERED)
    val finished: Flow<Unit> = finishEvents.receiveAsFlow()

    fun onOpenBatterySettings() = launch(BatterySettingsTarget.BATTERY_OPTIMIZATION)

    fun onOpenAppDetails() = launch(BatterySettingsTarget.APP_DETAILS)

    fun onDone() = finish()

    /** "나중에". 건너뛰어도 설정에서 다시 볼 수 있다(FR-011). */
    fun onSkip() = finish()

    /** launcher가 열 수 있는 설정 화면을 하나도 못 찾았을 때 부른다. */
    fun onSettingsUnavailable() {
        settingsUnavailable.value = true
    }

    // 연달아 눌러도 다음 화면 이동은 한 번만 한다. 화면이 닫히면 ViewModel도 같이 없어진다.
    private fun finish() {
        if (finishJob != null) return
        finishing.value = true
        finishJob =
            viewModelScope.launch {
                // 본 것 저장은 best-effort다. 실패해도 안내에 갇히지 않게 넘긴다.
                try {
                    provider.onActionResult(PermissionAction.ShowBatteryGuide)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 저장 못 해도 다음에 권한 흐름이 안내를 다시 보여 줄 뿐이다.
                }
                finishEvents.send(Unit)
            }
    }

    private fun launch(target: BatterySettingsTarget) {
        settingsUnavailable.value = false
        viewModelScope.launch { launchRequests.send(target) }
    }
}

internal fun isSamsung(manufacturer: String): Boolean = manufacturer.trim().equals("samsung", ignoreCase = true)
