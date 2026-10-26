package com.learnrun.core.data.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import java.util.logging.Logger

/**
 * 화면이 없어도 워치 상태 변화를 바로 받는다(013 US5, T032).
 *
 * - 연결 의도가 있는 동안 [PhoneWatchConnection]을 구독해 Data Layer 변경 알림(워치 앱 설치·삭제, 측정 권한, node 연결)을 계속 받는다.
 *   구독이 없으면 알림 listener도 등록되지 않아 설정 화면을 열기 전까지 상태가 바뀌지 않는다.
 * - PHONE_WATCH 측정 중에는 폴링까지 켜서 알림 없이 끊긴 node도 알아챈다. 측정이 끝나면 알림만 받는다.
 * - 연결 의도가 없으면 Data Layer를 읽지 않는다(US1).
 */
class WatchAvailabilityObserver(
    private val linked: Flow<Boolean>,
    private val measuring: Flow<Boolean>,
    private val connection: PhoneWatchConnection,
    private val scope: CoroutineScope,
) {
    private enum class Mode {
        OFF,
        LISTEN,
        POLL,
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun install() {
        combine(linked, measuring) { linked, measuring ->
            when {
                !linked -> Mode.OFF
                measuring -> Mode.POLL
                else -> Mode.LISTEN
            }
        }.distinctUntilChanged()
            .flatMapLatest { mode ->
                when (mode) {
                    Mode.OFF -> emptyFlow()
                    Mode.LISTEN -> connection.observeQuietly()
                    Mode.POLL -> connection.observe()
                }
            }.catch { logger.warning("워치 상태 관찰 실패: ${it.javaClass.simpleName}") }
            .launchIn(scope)
    }

    private companion object {
        val logger: Logger = Logger.getLogger(WatchAvailabilityObserver::class.java.name)
    }
}
