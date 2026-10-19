package com.learnrun.core.domain.port

import com.learnrun.core.domain.model.LocationRevocation
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import kotlinx.coroutines.flow.Flow

/** 위치·동작·알림 권한 port. 앱 복귀·설정 복귀 때 구현체가 refresh하고, 달리기 출발 때는 호출하는 쪽이 refresh한다. */
interface PermissionStateProvider {
    fun observe(): Flow<PermissionState>

    /** 위치 권한이 낮아질 때(항상→사용 중, 사용 중→없음)마다 한 번 보낸다. 006이 달리는 중 회수를 기록에 남긴다. */
    fun locationRevocations(): Flow<LocationRevocation>

    suspend fun refresh(): PermissionState

    /** 다음에 할 권한 행동. 더 할 것이 없으면 null. */
    suspend fun requestNext(): PermissionAction?

    /**
     * UI adapter가 [action]을 실행했거나 건너뛰었다고 알린다. 상태를 다시 읽어 돌려준다.
     * [canAskAgain]은 거절 뒤 OS가 다시 물을 수 있는지다. 모르거나 해당 없으면 null.
     */
    suspend fun onActionResult(
        action: PermissionAction,
        canAskAgain: Boolean? = null,
    ): PermissionState

    fun openSettings(): PermissionAction
}
