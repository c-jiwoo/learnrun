package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.run.Split

/**
 * 1km 구간(FR-006, research 9절). 채택 점이 경계를 넘으면 두 점 사이를 선형 보간해 경계의 이동 시간을 구한다.
 * 마지막 잔여 구간은 [finish]에서 낸다.
 */
class SplitCalculator(
    private val splitMeters: Double = 1_000.0,
) {
    private var index = 0
    private var startMovingMs = 0.0
    private var lastDistance = 0.0
    private var lastMovingMs = 0L

    /** 다음 구간 번호(0부터). */
    val nextIndex: Int get() = index

    /** 이어 달리기 뒤 상태를 다시 세운다. */
    fun restore(
        nextIndex: Int,
        splitStartMovingMs: Long,
        distanceMeters: Double,
        movingMs: Long,
    ) {
        index = nextIndex
        startMovingMs = splitStartMovingMs.toDouble()
        lastDistance = distanceMeters
        lastMovingMs = movingMs
    }

    /** 지금까지 누적 거리·이동 시간을 넣으면 이번에 끝난 구간을 돌려준다. */
    fun add(
        distanceMeters: Double,
        movingMs: Long,
    ): List<Split> {
        val done = mutableListOf<Split>()
        while (distanceMeters >= (index + 1) * splitMeters) {
            val boundary = (index + 1) * splitMeters
            val span = distanceMeters - lastDistance
            val fraction = if (span > 0) (boundary - lastDistance) / span else 1.0
            val boundaryMoving = lastMovingMs + fraction * (movingMs - lastMovingMs)
            done += split(index, splitMeters, boundaryMoving - startMovingMs)
            startMovingMs = boundaryMoving
            lastDistance = boundary
            lastMovingMs = boundaryMoving.toLong()
            index += 1
        }
        lastDistance = distanceMeters
        lastMovingMs = movingMs
        return done
    }

    /** 경계 뒤 남은 거리. 없으면 null. */
    fun finish(
        distanceMeters: Double,
        movingMs: Long,
    ): Split? {
        val rest = distanceMeters - index * splitMeters
        if (rest <= 0) return null
        return split(index, rest, movingMs - startMovingMs)
    }

    /** 지금 구간이 시작된 이동 시간. 중간 저장에 남긴다. */
    val splitStartMovingMs: Long get() = startMovingMs.toLong()

    private fun split(
        index: Int,
        distance: Double,
        movingMs: Double,
    ): Split {
        val ms = movingMs.toLong().coerceAtLeast(0)
        return Split(index = index, distanceMeters = distance, movingMs = ms, paceSecPerKm = if (ms > 0) ms / distance else null)
    }
}
