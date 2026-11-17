package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.watch.WatchStatus
import java.time.Instant

// 진행 중 달리기 상태 타입(contracts/run-session.md). PauseKind·TrackSegmentKind·TrackingEndReason은 001 계약 1.1.0 타입(model.run)을 그대로 쓴다.

/** data-model 1절 상태. 신호 불량·멈춤(판정 제외)은 RUNNING 아래 보조 플래그로 둔다. */
enum class RunSessionState {
    PREPARING,
    RUNNING,
    PAUSED,
    FINISHING,
}

/** 10초 확정 페이스 상태. 느림은 게이지에만 보이고 음성이 없다(FR-018). */
enum class PaceState {
    SLOW,
    IN_RANGE,
    FAST,
}

enum class AltitudeSource {
    BAROMETER,
    GNSS,
}

/** 달리는 중 GAP. 008 판정 입력이고 실시간 게이지·음성에는 쓰지 않는다(research 5·9절). */
data class LiveGap(
    val gapPaceSecPerKm: Double,
    val grade: Double,
    val altitudeSource: AltitudeSource,
)

/** 가장 크게 보여 줄 남은 값(FR-002). 시간 축은 현재 연속 구간 기준이고 달성 뒤 0이다. */
sealed interface Remaining {
    data class Time(
        val ms: Long,
    ) : Remaining

    data class Distance(
        val meters: Double,
    ) : Remaining
}

/** 판정에서 뺄 초의 이유. 같은 초에 여럿이면 앞 순서가 우선이다. */
enum class ExcludedReason {
    PAUSED_MANUAL,
    STOPPED_EXCLUDED,
    SIGNAL_LOST,
}

/** 006 안의 종료 이유. 기록에는 [toEndReason]으로 001 [TrackingEndReason]을 남긴다. */
enum class FinishReason {
    USER,
    GOAL,
    SAFETY_LIMIT,
    STOP,
    APP_EXIT,
    PERMISSION_REVOKED,
    LOCATION_OFF,
    START_FAILED,
    PAUSE_TIMEOUT,
    ;

    fun toEndReason(): TrackingEndReason =
        when (this) {
            USER -> TrackingEndReason.USER
            GOAL -> TrackingEndReason.GOAL
            SAFETY_LIMIT -> TrackingEndReason.SAFETY_LIMIT
            STOP -> TrackingEndReason.STOP
            APP_EXIT -> TrackingEndReason.APP_EXIT
            PERMISSION_REVOKED -> TrackingEndReason.PERMISSION_REVOKED
            LOCATION_OFF -> TrackingEndReason.LOCATION_OFF
            START_FAILED -> TrackingEndReason.START_FAILED
            PAUSE_TIMEOUT -> TrackingEndReason.PAUSE_TIMEOUT
        }
}

data class MetronomeView(
    val enabled: Boolean,
    val targetSpm: Int,
)

/** 진행 중 달리기 화면·008·013이 읽는 값. 1초마다, 그리고 상태가 바뀔 때 갱신한다. */
data class RunSessionSnapshot(
    val runId: RunId,
    val kind: RunKind,
    val mode: RunMode,
    val state: RunSessionState,
    // PAUSED일 때만.
    val pauseKind: PauseKind?,
    val stopped: Boolean,
    val signalLost: Boolean,
    // 출발부터 흐른 시간. 일시정지·멈춤도 포함한다. 결과 화면·기록의 "총 시간"에만 쓴다.
    val elapsedMs: Long,
    // 움직인 시간. 멈춤·일시정지 동안 늘지 않는다. 러닝 화면 타이머는 모두 이 값을 쓴다(019 FR-007).
    val movingMs: Long,
    val distanceMeters: Double,
    // 멈춤·신호 불량·거리 0이면 null.
    val currentPaceSecPerKm: Double?,
    val averagePaceSecPerKm: Double?,
    // 목표 페이스가 없으면 null. 10초 확정 상태다.
    val paceState: PaceState?,
    val targetPace: PaceRange?,
    val cadenceSpm: Double?,
    val cadenceSource: CadenceSource?,
    val heartRateBpm: Int?,
    val remaining: Remaining?,
    val goalCompleted: Boolean,
    val currentSplitIndex: Int,
    val firstKilometer: Boolean,
    val metronome: MetronomeView,
    val policyView: PolicyView?,
    // 케이던스를 못 재는 달리기면 true. 화면에 한 번 표시한다(FR-014).
    val cadenceUnavailable: Boolean = false,
    // 설정으로 자동 종료를 끈 스테이지 러닝이면 true. 목표를 채워도 끝내지 않고 목표 도달 카드를 보인다(FR-025, 2026-11-17).
    val continuesAfterGoal: Boolean = false,
    // 한국어 TTS가 없으면 true. 화면에 한 번 알린다(research 11절).
    val voiceUnavailable: Boolean = false,
    // 정책이 화면에 종료 제안 카드를 띄우라고 했으면 true.
    val suggestFinish: Boolean = false,
    // 휴대폰+워치로 눌렀지만 워치 시작 확인이 없어 휴대폰만으로 시작했으면 true. 화면에 한 번 알린다(013 FR-012).
    val watchStartFailed: Boolean = false,
    // 휴대폰+워치의 실제 연결 불가가 유예 시간을 넘겼으면 true. 재연결 뒤에도 한 번 안내한 이력은 유지한다.
    val watchDisconnected: Boolean = false,
    // PHONE_WATCH의 실제 연결 상태. 센서 신선도와 별개이며 미조회·다른 방식이면 null이다.
    val watchStatus: WatchStatus? = null,
    // 종료 저장 실패. FINISHING에서도 화면을 다시 붙여 오류와 재시도를 보여 준다.
    val finishSaveError: DomainError? = null,
    // 코칭 음소거(FR-041). 켜져 있으면 페이스 상태 안내를 내지 않는다. 이어 달리기에도 유지한다.
    val coachingMuted: Boolean = false,
    // 시간 축 기록 유지·도전의 연속 구간 목표와 지금 연속 구간 이동 시간(FR-038). 그 밖의 달리기는 null이다.
    val continuousGoalMs: Long? = null,
    val currentContinuousMs: Long? = null,
    val maxContinuousMs: Long? = null,
    // 달리는 중 멈춘 지 얼마나 됐는지. 움직이거나 일시정지 중이면 0이다. 일시정지 동안에는 세지 않는다(019 FR-008).
    val stoppedForMs: Long = 0,
    // 지금 일시정지한 지 얼마나 됐는지. 일시정지 중이 아니면 0이다. 움직인 시간과 따로 보인다(019 FR-007).
    val pausedForMs: Long = 0,
    // 거리 고정과 늘리기의 목표 거리. 늘리기의 완료 기준은 고정 시간이다(FR-039).
    val goalDistanceMeters: Double? = null,
    val journeyKind: com.learnrun.core.domain.model.stage.JourneyKind? = null,
    val currentContinuousDistanceMeters: Double? = null,
    val maxContinuousDistanceMeters: Double? = null,
    val remainingDistanceMeters: Double? = null,
    // 버티기에서 멈춤·일시정지로 쉬는 동안 자동 종료까지 남은 시간(FR-044). 쉬고 있지 않거나 다른 여정이면 null이다.
    val restRemainingMs: Long? = null,
    // GPS 신호 불량이 열린 순간의 움직인 시간. 지도 말풍선 "MM:SS에서 멈춤"에 쓴다. 신호가 정상이면 null이다(S15P31E104-602).
    val signalLostAtMovingMs: Long? = null,
)

/** 지난 이벤트를 다시 주지 않는다. 놓치면 안 되는 값은 snapshot에도 있다. */
sealed interface RunEvent {
    data class Started(
        val runId: RunId,
    ) : RunEvent

    data class Paused(
        val kind: PauseKind,
    ) : RunEvent

    data object Resumed : RunEvent

    data object StoppedExcludedStarted : RunEvent

    data object StoppedExcludedEnded : RunEvent

    data object SignalLost : RunEvent

    data object SignalRecovered : RunEvent

    data class SplitCompleted(
        val index: Int,
        val paceSecPerKm: Double?,
        val gapless: Boolean,
    ) : RunEvent

    data class PaceStateConfirmed(
        val state: PaceState,
    ) : RunEvent

    /**
     * 페이스 음성 안내([phraseKey])가 실제로 재생되기 시작했다. 휴대폰+워치면 워치가 같은 때 진동으로 알린다(S15P31E104-622).
     * 반복 제한은 이미 음성 판정이 지켰다. 음성을 껐거나 재생하지 못한 안내는 나오지 않는다.
     */
    data class PaceCueSpoken(
        val phraseKey: String,
    ) : RunEvent

    data object GoalCompleted : RunEvent

    data object HeadwindEntered : RunEvent

    data object HeadwindLeft : RunEvent

    data object LocationUnavailable : RunEvent

    data class Finishing(
        val reason: FinishReason,
    ) : RunEvent

    data class Finished(
        val runId: RunId,
    ) : RunEvent

    data class SamplesDropped(
        val count: Int,
    ) : RunEvent
}

/** 1초에 하나. 일시정지 중에도 나온다(excluded=true). 008 판정 입력이다. */
data class RunSample(
    val at: Instant,
    val elapsedMs: Long,
    val movingMs: Long,
    val distanceMeters: Double,
    val speedMps: Double?,
    val paceSecPerKm: Double?,
    val liveGap: LiveGap?,
    val cadenceSpm: Double?,
    val cadenceSource: CadenceSource?,
    val heartRateBpm: Int?,
    val altitudeMeters: Double?,
    val excluded: Boolean,
    val excludedReason: ExcludedReason?,
    // 정책이 붙이는 표시. STAGE·ASSESSMENT는 null.
    val policyTag: String?,
    val paceState: PaceState?,
    val heartRateTrusted: Boolean = true,
    val heartRateSource: com.learnrun.core.domain.model.run.HeartRateSource = com.learnrun.core.domain.model.run.HeartRateSource.WATCH_LIVE,
    val heartRateAt: Instant? = if (heartRateBpm != null) at else null,
)
