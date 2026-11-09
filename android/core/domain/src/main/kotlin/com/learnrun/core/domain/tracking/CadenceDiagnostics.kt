package com.learnrun.core.domain.tracking

/** 케이던스 지연 진단용 메타데이터. 실제 SPM은 기록하지 않으며 측정·판정 동작에는 관여하지 않는다. */
class CadenceDiagnostics(
    private val write: (String) -> Unit = {},
) {
    private var lastDecision: Pair<Long?, String>? = null

    fun received(
        stage: String,
        nowNanos: Long,
        sampleNanos: Long,
    ) {
        write(
            "stage=$stage sampleMs=${sampleNanos / NANOS_PER_MS} nowMs=${nowNanos / NANOS_PER_MS} ageMs=${(nowNanos - sampleNanos) / NANOS_PER_MS}",
        )
    }

    /** 판정 결과를 관찰만 한다. 같은 표본·사유는 반복 출력하지 않는다. */
    fun decision(
        nowNanos: Long,
        sampleNanos: Long?,
        maxAgeMs: Long,
    ) {
        val age = sampleNanos?.let { nowNanos - it }
        val reason =
            when {
                age == null -> "no_sample"
                age < 0 -> "future"
                age > maxAgeMs * NANOS_PER_MS -> "expired"
                else -> "available"
            }
        val key = sampleNanos to reason
        if (key == lastDecision) return
        lastDecision = key
        write(
            "stage=display_candidate sampleMs=${sampleNanos?.div(
                NANOS_PER_MS,
            )} nowMs=${nowNanos / NANOS_PER_MS} ageMs=${age?.div(NANOS_PER_MS)} limitMs=$maxAgeMs reason=$reason",
        )
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
