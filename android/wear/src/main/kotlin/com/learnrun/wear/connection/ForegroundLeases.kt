package com.learnrun.wear.connection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.logging.Logger

/**
 * GPS 준비·WATCH·PHONE_WATCH가 공유하는 서비스의 사용 수와 확인된 종류를 관리한다.
 * 384(e2187b344)의 사용 수 관리 방식을 기반으로, 요청 전송이 아닌 실제 승격 확인을 기다린다.
 * 실패·취소된 획득은 되돌려 다른 사용자의 서비스를 내리거나 가짜 사용 수를 남기지 않는다.
 */
internal class ForegroundLeases(
    // 실제로 승격된 종류를 돌려준다. 권한이 없어 일부만 승격되면 빠진 종류는 다음 변경에서 다시 요청한다.
    private val start: suspend (types: Int) -> Int,
    // 마지막으로 띄운 종류를 받는다. 중지 요청도 startForeground를 거치므로 권한이 있는 그 종류로 승격한 뒤 내려간다.
    private val stop: (types: Int) -> Unit,
) {
    private val mutex = Mutex()
    private val counts = mutableMapOf<Int, Int>()
    private var confirmedTypes = 0
    private var lastStartedTypes = 0

    suspend fun acquire(types: Int) =
        mutex.withLock {
            require(types != 0)
            counts[types] = (counts[types] ?: 0) + 1
            try {
                apply()
                // 이 사용자가 필요한 종류가 하나도 승격되지 않았으면 획득 실패다(예: 위치 권한 없이 GPS 준비).
                check(confirmedTypes and types != 0) { "필요한 서비스 종류가 승격되지 않음 types=$types confirmed=$confirmedTypes" }
            } catch (error: Exception) {
                remove(types)
                withContext(NonCancellable) {
                    try {
                        // 실패한 요청이 늦게 처리될 수 있어 이전 사용 상태를 명시적으로 복원한다.
                        confirmedTypes = 0
                        apply()
                    } catch (cleanup: Exception) {
                        error.addSuppressed(cleanup)
                    }
                }
                throw error
            }
        }

    suspend fun release(types: Int) =
        mutex.withLock {
            if (types !in counts) return@withLock
            remove(types)
            try {
                apply()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // 사용권은 해제한 채 유지한다. 다음 변경에서 실제 서비스 상태를 다시 확인한다.
                confirmedTypes = 0
                Logger.getLogger(ForegroundLeases::class.java.name).warning("워치 서비스 해제 적용 실패: ${error.javaClass.simpleName}")
            }
        }

    private fun remove(types: Int) {
        val count = counts[types] ?: return
        if (count <= 1) counts.remove(types) else counts[types] = count - 1
    }

    private suspend fun apply() {
        val wanted = counts.keys.fold(0) { all, type -> all or type }
        if (wanted == 0) {
            confirmedTypes = 0
            stop(lastStartedTypes)
        } else if (wanted != confirmedTypes) {
            confirmedTypes = 0
            val promoted = start(wanted)
            confirmedTypes = promoted
            lastStartedTypes = promoted
        }
    }
}
