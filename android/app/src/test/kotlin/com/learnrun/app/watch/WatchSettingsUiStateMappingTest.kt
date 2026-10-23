package com.learnrun.app.watch

import com.learnrun.core.data.health.HealthConnectAccess
import com.learnrun.core.data.watch.WatchSetup
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.watch.WatchConnectionState
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.feature.foundation.watch.HealthPermissionUi
import com.learnrun.feature.foundation.watch.WatchSettingsUiState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WatchSettingsUiStateMappingTest {
    private val connected = WatchConnectionState(WatchStatus.CONNECTED, null, null)

    @Test
    fun `워치 이유를 그대로 넘기고 Health Connect 권한을 줄마다 바꾼다`() {
        val setup =
            WatchSetup(
                WatchConnectionState(WatchStatus.NO_PERMISSION, WatchSetupIssue.EXERCISE_PERMISSION_DENIED, null),
                HealthConnectAccess(true, GrantState.GRANTED, GrantState.DENIED, GrantState.DENIED),
            )

        assertEquals(
            WatchSettingsUiState(WatchSetupIssue.EXERCISE_PERMISSION_DENIED, HealthPermissionUi.GRANTED, HealthPermissionUi.DENIED),
            toUiState(setup),
        )
    }

    @Test
    fun `Health Connect가 없으면 두 줄 모두 쓸 수 없음이다`() {
        val state = toUiState(WatchSetup(connected, HealthConnectAccess.UNAVAILABLE))

        assertEquals(HealthPermissionUi.UNAVAILABLE, state.healthConnectHeartRate)
        assertEquals(HealthPermissionUi.UNAVAILABLE, state.healthConnectWeight)
        assertEquals(WatchStatus.CONNECTED, state.status)
    }
}
