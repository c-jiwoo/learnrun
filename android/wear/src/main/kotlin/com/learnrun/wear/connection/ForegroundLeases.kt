package com.learnrun.wear.connection

import java.util.logging.Logger

/**
 * foreground service를 쓰는 이유별 사용 수를 세어 서비스 하나를 띄우고 내린다.
 *
 * - 같은 이유를 여러 곳에서 잡아도 모두 놓을 때까지 그 종류를 유지한다. 마지막 사용이 빠질 때만 내린다.
 * - [start]는 실제로 띄운 종류를 돌려준다(권한이 없는 종류는 빠진다). 0이거나 예외면 못 띄운 것이다.
 *   못 띄워도 사용 수는 남기고, [ensureStarted]로 다시 시도할 수 있다.
 */
class ForegroundLeases(
    private val start: (types: Int) -> Int,
    private val stop: (types: Int) -> Unit,
) {
    private val counts = mutableMapOf<Int, Int>()
    private var startedTypes = 0
    private var requestedTypes = 0

    /** [types] 사용을 하나 늘린다. 지금 서비스가 떠 있으면 true다. */
    @Synchronized
    fun acquire(types: Int): Boolean {
        counts[types] = (counts[types] ?: 0) + 1
        return apply()
    }

    /** [types] 사용을 하나 줄인다. 잡은 적 없으면 아무것도 하지 않는다. */
    @Synchronized
    fun release(types: Int) {
        val count = counts[types] ?: return
        if (count <= 1) counts -= types else counts[types] = count - 1
        apply()
    }

    /**
     * 앞서 못 띄웠거나 일부 종류만 띄웠으면(백그라운드라 위치를 뺀 경우 등) 다시 요청한다. 지금 서비스가 떠 있으면 true다.
     * 화면이 보일 때와 운동이 시작된 뒤 부른다.
     */
    @Synchronized
    fun ensureStarted(): Boolean {
        if (counts.isEmpty()) return false
        requestedTypes = 0
        return apply()
    }

    private fun apply(): Boolean {
        val wanted = counts.keys.fold(0) { acc, it -> acc or it }
        if (wanted == 0) {
            if (startedTypes != 0) stop(startedTypes)
            startedTypes = 0
            requestedTypes = 0
            return false
        }
        if (wanted == requestedTypes && startedTypes != 0) return true
        return try {
            val started = start(wanted)
            // 권한이 하나도 없어 못 띄웠으면 앞서 띄운 서비스도 내린다.
            if (started == 0 && startedTypes != 0) stop(startedTypes)
            startedTypes = started
            requestedTypes = wanted
            started != 0
        } catch (e: Exception) {
            // 백그라운드 시작 제한 등. 요청하지 않은 것으로 되돌려 다음 apply·[ensureStarted]가 다시 시도하게 한다.
            // 서비스가 없어도 측정·준비는 이어 간다. 화면이 꺼지면 OS가 프로세스를 줄일 수 있다.
            logger.warning("foreground service 시작 실패 types=$wanted: ${e.javaClass.simpleName}")
            requestedTypes = 0
            false
        }
    }

    private companion object {
        val logger: Logger = Logger.getLogger(ForegroundLeases::class.java.name)
    }
}
