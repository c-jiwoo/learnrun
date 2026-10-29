package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.GrantState
import java.time.Instant

/**
 * 연결된 워치 하나의 능력과 권한(013 data-model 2절). phone adapter가 Data Layer와 Health Connect에서 읽어 채운다.
 * 워치가 두 개 이상이면 [lastConnectedAt]이 가장 늦은 지원 워치를 활성 node로 쓴다.
 *
 * [WatchStatus]는 [exercisePermission]만 본다. Health Connect 권한 두 개는 보충 수집 여부만 정한다.
 */
data class WatchCapabilities(
    // Data Layer node 식별자.
    val nodeId: String,
    val model: String,
    // 갤럭시 워치4 이후 Wear OS인지.
    val supported: Boolean,
    val appInstalled: Boolean,
    val exercisePermission: GrantState,
    // phone 쪽 Health Connect 읽기 권한.
    val healthConnectHeartRate: GrantState,
    val healthConnectWeight: GrantState,
    val lastConnectedAt: Instant?,
    val batteryPercent: Int? = null,
) {
    fun validate(): DomainResult<WatchCapabilities> =
        validated {
            check(nodeId.isNotBlank(), "nodeId", ValidationCodes.REQUIRED)
        }
}
