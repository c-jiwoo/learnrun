package com.learnrun.core.domain.watch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 워치 현재 상태 port(013 contracts/watch-prerun.md 1절). 005와 설정 화면이 같은 구현을 구독한다.
 *
 * 실제 기기 탐색, 워치 앱 설치 확인, 권한 조회는 US1 phone adapter가 맡는다.
 * 연결 이력(`UserProfile.watchConnected`)으로 이 Flow를 대신하지 않는다. [WatchStatus] 참고.
 */
interface WatchStatusProvider {
    /** 구독하는 순간의 최신 상태를 먼저 보내고, 이후 바뀔 때마다 보낸다. */
    fun observe(): Flow<WatchStatus>

    /** 선택한 연결 워치의 마지막 보고 잔량. 이전 앱이나 연결 끊김·알 수 없음은 null이다. */
    fun observeBatteryPercent(): Flow<Int?> = flowOf(null)
}
