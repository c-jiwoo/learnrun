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
 * - 워치가 표본을 붙잡는 곳을 가르려고 워치는 Health Services에서 표본을 받은 때([collected]), 재전송 묶음([retryStarted]·
 *   [retryFinished]), 화면이 보이고 가려진 때([screen]), 심박 배치 요청([batching])도 남긴다(S15P31E104-429).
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

    /**
     * 워치가 Health Services 표본에 seq를 붙인 때. 보내기 줄을 기다리기 전이다.
     * 심박과 케이던스는 배치 주기가 달라 [heartRate]로 나눈다(심박 값이 있으면 true).
     */
    fun collected(
        runId: RunId,
        seq: Long,
        sampleNanos: Long,
        heartRate: Boolean,
    ) = Unit

    /** 워치 재전송 묶음을 보내기 시작한 때. 측정 중 보내기 줄 안에서 부른 재전송이면 [inLive]가 true다. 보낼 packet이 없으면 부르지 않는다. */
    fun retryStarted(inLive: Boolean) = Unit

    /** 워치 재전송 묶음이 끝난 때, 보낸 packet 수와 결과(ok·failed·cancelled·error). */
    fun retryFinished(
        inLive: Boolean,
        sent: Int,
        result: String,
    ) = Unit

    /** 워치 운동을 시작하며 심박 5초 배치를 요청했는지. */
    fun batching(
        standalone: Boolean,
        heartRate5s: Boolean,
    ) = Unit

    /** 워치 앱 화면이 보이기 시작하거나(true) 가려진(false) 때. */
    fun screen(visible: Boolean) = Unit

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

    override fun collected(
        runId: RunId,
        seq: Long,
        sampleNanos: Long,
        heartRate: Boolean,
    ) {
        val now = SystemClock.elapsedRealtimeNanos()
        val kind = if (heartRate) "hr" else "cadence"
        Log.d(
            TAG,
            "collect run=${runId.value} seq=$seq kind=$kind sampleMs=${sampleNanos.ms()} collectMs=${now.ms()} " +
                "hsWaitMs=${(now - sampleNanos).ms()}",
        )
    }

    override fun retryStarted(inLive: Boolean) {
        Log.d(TAG, "retry start inLive=$inLive atMs=${SystemClock.elapsedRealtimeNanos().ms()}")
    }

    override fun retryFinished(
        inLive: Boolean,
        sent: Int,
        result: String,
    ) {
        Log.d(TAG, "retry end inLive=$inLive sent=$sent result=$result atMs=${SystemClock.elapsedRealtimeNanos().ms()}")
    }

    override fun batching(
        standalone: Boolean,
        heartRate5s: Boolean,
    ) {
        Log.d(TAG, "hs_batching standalone=$standalone heartRate5s=$heartRate5s atMs=${SystemClock.elapsedRealtimeNanos().ms()}")
    }

    override fun screen(visible: Boolean) {
        Log.d(TAG, "screen visible=$visible atMs=${SystemClock.elapsedRealtimeNanos().ms()}")
    }

    private fun Long.ms(): Long = this / 1_000_000L
}
