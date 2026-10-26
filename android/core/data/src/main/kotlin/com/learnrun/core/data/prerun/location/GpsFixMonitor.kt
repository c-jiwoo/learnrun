package com.learnrun.core.data.prerun.location

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.prerun.GpsReadinessEvaluator
import com.learnrun.core.domain.prerun.PreRunGpsMonitor
import com.learnrun.core.domain.prerun.PreRunGpsReading
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import javax.inject.Inject

/** 006 위치 port를 재사용한다. 구독별 판정기를 두고, fix가 없어도 1초마다 만료·탐색 시간을 판정한다. */
class GpsFixMonitor
    @Inject
    constructor(
        private val locations: LocationUpdates,
        private val permissions: PermissionStateProvider,
        private val monotonic: MonotonicClock,
    ) : PreRunGpsMonitor {
        @OptIn(ExperimentalCoroutinesApi::class)
        override fun observe(mode: RunMode): Flow<PreRunGpsReading> =
            flow {
                if (mode == RunMode.WATCH) {
                    emit(PreRunGpsReading(GpsStatus.NOT_USED))
                    awaitCancellation()
                }
                permissions.refresh()
                val evaluator = GpsReadinessEvaluator()
                emitAll(
                    combine(
                        permissions.observe().map { it.location }.distinctUntilChanged(),
                        locations.availability().distinctUntilChanged(),
                        ::Pair,
                    ).flatMapLatest { (permission, availability) ->
                        // 권한·서비스 복구 시 이전 구독의 fix와 탐색 타이머를 재사용하지 않는다.
                        evaluator.reset()
                        if (permission == LocationPermission.NONE || availability == LocationAvailability.OFF) {
                            flow {
                                emit(
                                    PreRunGpsReading(
                                        evaluator.evaluate(monotonic.elapsedRealtimeNanos(), null, permission, availability, mode),
                                    ),
                                )
                                awaitCancellation()
                            }
                        } else {
                            val fixes =
                                locations
                                    .fixes()
                                    .map { FixInput(it) }
                                    .onStart { emit(FixInput()) }
                                    // 권한 오류는 권한 카드로 복구한다. 그 밖의 요청 오류(등록 실패 등)는 잠시 뒤 다시 구독한다.
                                    .retryWhen { cause, _ ->
                                        if (cause is SecurityException) {
                                            false
                                        } else {
                                            emit(FixInput(error = cause))
                                            delay(RETRY_MS)
                                            true
                                        }
                                    }.catch { emit(FixInput(error = it)) }
                            combine(fixes, ticks()) { input, now ->
                                if (input.error is SecurityException) {
                                    PreRunGpsReading(GpsStatus.PERMISSION_REQUIRED, error = DomainError.Unavailable())
                                } else {
                                    // 다시 구독을 기다리는 동안에도 탐색 시간을 판정해 60초가 지나면 SLOW 안내로 바꾼다.
                                    PreRunGpsReading(
                                        evaluator.evaluate(now, input.fix, permission, availability, mode),
                                        input.fix,
                                        error = input.error?.let { DomainError.Unavailable() },
                                    )
                                }
                            }
                        }
                    },
                )
            }.catch {
                emit(PreRunGpsReading(GpsStatus.SEARCHING, error = DomainError.Unavailable()))
            }.distinctUntilChanged()

        private fun ticks(): Flow<Long> =
            flow {
                while (true) {
                    emit(monotonic.elapsedRealtimeNanos())
                    delay(TICK_MS)
                }
            }

        private data class FixInput(
            val fix: LocationFix? = null,
            val error: Throwable? = null,
        )

        private companion object {
            const val TICK_MS = 1_000L

            // 위치 요청 오류 뒤 다시 구독할 때까지 기다리는 시간. 1Hz fix 주기보다 길게 둬 재등록을 반복하지 않는다.
            const val RETRY_MS = 5_000L
        }
    }
