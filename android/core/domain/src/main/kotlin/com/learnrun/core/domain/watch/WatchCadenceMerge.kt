package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration
import java.time.Instant

/** 보충에 쓰는 케이던스 한 값. 워치 재전송 값을 phone 시각으로 보정한 것이다. */
data class CadenceReading(
    val at: Instant,
    val spm: Double,
)

/**
 * 종료 기록의 케이던스 보충 규칙(013 US3-1).
 *
 * - 006은 달리는 중 워치 케이던스를 [TrackingRuleConfig.cadenceIntervalMs](5초)마다 한 번 남긴다. 재전송 값도 같은 간격을 지키도록
 *   기존 표본과 이미 넣은 값에서 그 간격 안에 있는 값은 넣지 않는다. 그래서 끊긴 구간만 채워진다.
 * - 출처는 "워치"다. 휴대폰 걸음 센서 값이나 Health Connect로는 채우지 않는다(data-model 9절).
 * - 001 케이던스 보충 묶음은 기존 표본을 두고 더하기만 하는 변경을 받는다([keepsAll]). 기존 표본은 seq만 시각 순으로 다시 매긴다.
 */
object WatchCadenceMerge {
    private val INTERVAL: Duration = Duration.ofMillis(TrackingRuleConfig.DEFAULT.cadenceIntervalMs)

    /** 끊긴 동안 워치가 보관했다 보낸 값을 기존 표본과 [INTERVAL] 넘게 떨어진 곳에만 넣는다. */
    fun addWatchRetry(
        existing: List<CadenceSample>,
        readings: List<CadenceReading>,
    ): List<CadenceSample> {
        val kept = existing.toMutableList()
        readings.sortedBy { it.at }.forEach { reading ->
            if (!hasSampleNear(kept, reading.at)) kept += CadenceSample(0, reading.at, reading.spm, CadenceSource.WATCH)
        }
        return renumber(kept)
    }

    /** [at]에서 [INTERVAL] 안에 표본이 있는지. 그 시각은 이미 기록에 있어 보충으로 더하지 않는다. */
    fun hasSampleNear(
        samples: List<CadenceSample>,
        at: Instant,
    ): Boolean = samples.any { Duration.between(it.at, at).abs() < INTERVAL }

    /** [merged]가 [existing]의 표본을 모두 같은 값으로 갖고 있는지. seq는 다시 매길 수 있어 보지 않는다. */
    fun keepsAll(
        existing: List<CadenceSample>,
        merged: List<CadenceSample>,
    ): Boolean {
        val remaining = counts(merged)
        return existing.all { sample ->
            val count = remaining[sample.identity()] ?: 0
            if (count > 0) remaining[sample.identity()] = count - 1
            count > 0
        }
    }

    /** 두 기기의 표본별 최대 개수를 보존한다. 서버에 같은 표본이 여러 개 있어도 삭제하지 않는다. */
    fun union(
        first: List<CadenceSample>,
        second: List<CadenceSample>,
    ): List<CadenceSample> {
        val remaining = counts(first)
        val added =
            second.filter { sample ->
                val count = remaining[sample.identity()] ?: 0
                if (count > 0) remaining[sample.identity()] = count - 1
                count == 0
            }
        return renumber(first + added)
    }

    /** 두 목록이 seq만 빼고 같은 표본을 같은 개수로 갖는지. 저장할 새 표본이 있는지 볼 때 쓴다. */
    fun sameSamples(
        first: List<CadenceSample>,
        second: List<CadenceSample>,
    ): Boolean = first.size == second.size && counts(first) == counts(second)

    private fun renumber(samples: List<CadenceSample>): List<CadenceSample> =
        samples.sortedWith(compareBy({ it.at }, { it.seq })).mapIndexed { index, sample -> sample.copy(seq = index) }

    private fun counts(samples: List<CadenceSample>): MutableMap<List<Any>, Int> =
        samples.groupingBy { it.identity() }.eachCount().toMutableMap()

    private fun CadenceSample.identity() = listOf(at, spm, source)
}
