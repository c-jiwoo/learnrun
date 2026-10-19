package com.learnrun.core.domain.port

import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import kotlinx.coroutines.flow.Flow

/** 위치·동작·알림 권한 port. 앱 복귀·설정 복귀·달리기 출발 때 refresh한다. */
interface PermissionStateProvider {
    fun observe(): Flow<PermissionState>

    suspend fun refresh(): PermissionState

    /** 다음에 할 권한 행동. 더 할 것이 없으면 null. */
    suspend fun requestNext(): PermissionAction?

    fun openSettings(): PermissionAction
}
