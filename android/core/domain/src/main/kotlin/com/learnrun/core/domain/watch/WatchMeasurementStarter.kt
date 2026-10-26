package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.RunStartRequest
import java.time.Duration

/**
 * [WatchMeasurementStarter.confirm] 결과. [request]로 기록을 만들고, [fellBack]이면 한 번 안내한다.
 * 전환한 요청은 같은 runId에 방식만 PHONE과 휴대폰 위치를 넣은 값이다.
 */
data class WatchStartDecision(
    val request: RunStartRequest,
    val fellBack: Boolean,
)

/**
 * PHONE_WATCH 기록을 만들기 전에 워치 측정 시작을 확인하는 013 port(FR-012, contracts/watch-live.md 2절).
 * 006 `RunSessionController.start`가 001 기록을 저장하기 전에 부른다. 001 start 영역은 처음 저장한 뒤 바꿀 수 없어서다.
 * 최대 10초 기다리며, 실패해도 예외 대신 PHONE으로 바꾼 결정을 돌려준다.
 */
interface WatchMeasurementStarter {
    suspend fun confirm(request: RunStartRequest): WatchStartDecision

    /**
     * 워치 측정을 멈추고 실시간 수신을 닫는다. [confirm]으로 확인한 뒤 006이 기록을 만들지 못했거나,
     * 앱을 다시 띄운 뒤 이어 가지 않고 닫는 PHONE_WATCH run에 부른다. 워치가 측정 중이 아니면 워치가 거절한다.
     */
    suspend fun abort(runId: RunId)

    /** 앱을 다시 띄워 이어 달리는 PHONE_WATCH run에 다시 붙는다. 시각 보정을 새로 하고 실시간 수신을 연다. */
    suspend fun reattach(runId: RunId)

    companion object {
        /** 워치 시작 확인을 기다리는 최대 시간(FR-012 초안 값). */
        val START_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
