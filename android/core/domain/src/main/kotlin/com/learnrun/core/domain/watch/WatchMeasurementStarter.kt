package com.learnrun.core.domain.watch

import com.learnrun.core.domain.tracking.RunStartRequest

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
}
