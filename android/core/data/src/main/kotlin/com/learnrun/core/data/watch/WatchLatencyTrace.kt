package com.learnrun.core.data.watch

import android.os.SystemClock
import android.util.Log
import com.learnrun.core.data.BuildConfig
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchClockSync

/**
 * 실기기에서 PHONE_WATCH 지연(SC-002)과 시각 보정(SC-003)을 재기 위한 기록(013 T052, field-test-results.md 5절).
 *
 * - 워치 송신은 [sent], phone 수신은 [received], phone 시각 보정값은 [opened]로 남긴다.
 * - 같은 packet은 `run`과 `seq`로 잇는다. 심박·케이던스·좌표 값은 남기지 않고 식별자와 시각만 남긴다.
 * - 시각은 각 기기의 단조 시각(elapsedRealtime) ms다. phone 쪽 `sampleMs`는 워치 표본 시각을 phone 시각으로 보정한 값이다.
 */
interface WatchLatencyTrace {
    fun opened(
        runId: RunId,
        clock: WatchClockSync,
    ) = Unit

    fun sent(
        runId: RunId,
        seq: Long,
        sampleNanos: Long,
    ) = Unit

    fun received(
        runId: RunId,
        seq: Long,
        phoneSampleNanos: Long,
    ) = Unit

    companion object {
        val None: WatchLatencyTrace = object : WatchLatencyTrace {}

        /** debug 빌드에서만 logcat에 남긴다. release 빌드는 아무것도 하지 않는다. */
        fun forBuild(): WatchLatencyTrace = if (BuildConfig.DEBUG) LogcatWatchLatencyTrace else None
    }

    /** 기존 지연 로그에서 케이던스 packet을 구분한다. 값은 기록하지 않는다. */
    fun cadencePacket(
        runId: RunId,
        seq: Long,
        sampleNanos: Long,
        stage: String,
    ) = Unit
}

/** `adb logcat -s WatchLatency`로 모은다. 형식은 field-test-results.md 5절과 맞춘다. */
internal object LogcatWatchLatencyTrace : WatchLatencyTrace {
    const val TAG = "WatchLatency"

    override fun cadencePacket(
        runId: RunId,
        seq: Long,
        sampleNanos: Long,
        stage: String,
    ) {
        if (!Log.isLoggable("CadenceTrace", Log.DEBUG)) return
        val now = SystemClock.elapsedRealtimeNanos()
        Log.d(
            "CadenceTrace",
            "stage=$stage run=${runId.value} seq=$seq sampleMs=${sampleNanos.ms()} nowMs=${now.ms()} ageMs=${(now - sampleNanos).ms()}",
        )
    }

    override fun opened(
        runId: RunId,
        clock: WatchClockSync,
    ) {
        Log.d(TAG, "open run=${runId.value} offsetMs=${clock.offsetNanos.ms()} rttMs=${clock.roundTripNanos.ms()}")
    }

    override fun sent(
        runId: RunId,
        seq: Long,
        sampleNanos: Long,
    ) {
        val now = SystemClock.elapsedRealtimeNanos()
        Log.d(TAG, "send run=${runId.value} seq=$seq sampleMs=${sampleNanos.ms()} sendMs=${now.ms()} waitMs=${(now - sampleNanos).ms()}")
    }

    override fun received(
        runId: RunId,
        seq: Long,
        phoneSampleNanos: Long,
    ) {
        val now = SystemClock.elapsedRealtimeNanos()
        Log.d(
            TAG,
            "recv run=${runId.value} seq=$seq sampleMs=${phoneSampleNanos.ms()} recvMs=${now.ms()} delayMs=${(now - phoneSampleNanos).ms()}",
        )
    }

    private fun Long.ms(): Long = this / 1_000_000L
}
