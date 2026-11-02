package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.stage.model.RunSelection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

/**
 * 달리기 기록 port. 006·013은 tracking, 009는 report, 011은 완료 이벤트를 쓴다.
 * 모든 쓰기는 같은 Room 트랜잭션에서 outbox를 만든다.
 */
interface RunRepository {
    fun observe(id: RunId): Flow<RunRecord?>

    fun observePage(query: RunQuery): Flow<List<RunRecord>>

    /**
     * [observePage]와 같은 조건·순서로 기록의 id와 시작 시각만 읽는다. 경로 점·표본 같은 본문을 올리지 않아,
     * 전체 기록을 훑는 쪽(워치 심박 보충 등)이 기록이 많아도 메모리를 쓰지 않는다.
     */
    fun observePageKeys(query: RunQuery): Flow<List<RunKey>> = observePage(query).map { page -> page.map { RunKey(it.id, it.startedAt) } }

    /**
     * 바깥 Room 트랜잭션 안에서 부를 수 있다. watch가 넘긴 runId는 새로 만들지 않는다.
     * [StartRequest.startSnapshot]이 없으면 Validation(REQUIRED, "startSnapshot")으로 거절한다.
     */
    suspend fun start(request: StartRequest): DomainResult<RunId>

    /** 진행 중 run에만 쓴다. 종료 뒤에는 [supplementTracking]만 쓴다. */
    suspend fun appendTracking(
        id: RunId,
        patch: TrackingPatch,
    ): DomainResult<Unit>

    /** 진행 중 run의 신호만 id 기준으로 추가·갱신한다. 진행 수치는 저장 시점 값을 유지하고 같은 트랜잭션에서 outbox를 만든다. */
    suspend fun appendFatigueSignals(
        id: RunId,
        signals: List<FatigueSignal>,
    ): DomainResult<Unit>

    /** 종료 요약의 심박 값과 DRIFT 신호를 원자적으로 갱신한다. driftSignals가 null이면 기존 신호를 유지한다. 계산에 쓴 표본이 바뀌었으면 HR_SAMPLES_CHANGED로 거절한다. */
    suspend fun updateFatigueHeartRate(
        id: RunId,
        expectedSamples: List<HeartRateSample>,
        evaluation: FatigueEvaluation,
        driftSignals: List<FatigueSignal>? = null,
    ): DomainResult<Unit>

    /**
     * 완료 저장 커밋 뒤 [completedEvents]로 RunCompleted(id, origin)를 한 번 낸다.
     * 008이 별도로 저장한 fatigueSignals는 같은 트랜잭션에서 보존한다. 같은 id는 저장된 최신 값을 우선한다.
     * [holdUpload]가 true면 009 짧은 기록 전송 보류 행(`run_upload_holds`)을 종료 tracking과 같은 트랜잭션에 넣는다.
     * 트랜잭션을 나누면 그 사이에 sync가 tracking 행을 보낼 수 있다(009 research 15절). 006 종료 저장만 true를 넘긴다.
     */
    suspend fun finish(
        id: RunId,
        result: TrackingResult,
        origin: CompletionOrigin = CompletionOrigin.LOCAL_FINISH,
        holdUpload: Boolean = false,
    ): DomainResult<Unit>

    suspend fun supplementReport(
        id: RunId,
        result: ReportResult,
    ): DomainResult<Unit>

    /** 1.1.0. endedAt이 있는 run에만, 묶음별로 한 번. 두 번째는 Validation(SUPPLEMENT_ALREADY_APPLIED). */
    suspend fun supplementTracking(
        id: RunId,
        supplement: TrackingSupplement,
    ): DomainResult<Unit>

    /** 1.1.0. 앱 프로세스 안의 hot Flow라 구독 전 이벤트는 다시 받지 못한다. 소비자는 runId로 중복을 거른다. */
    val completedEvents: Flow<RunCompleted>
}

/**
 * 달리기 시작 요청. 004 선택 값(selection·preparedPlanVersion)은 004가 더한다.
 * 스테이지 달리기는 [StageRepository.prepareStart] 결과를 [startSnapshot]에 넣어 [RunRepository.start]에 넘긴다.
 */
data class StartRequest(
    // watch가 넘긴 id. null이면 RunRepository가 IdGenerator로 만든다.
    val runId: RunId?,
    val kind: RunKind,
    val goalSnapshot: GoalSnapshot?,
    val mode: RunMode,
    // PHONE일 때만 채운다.
    val phonePosition: PhonePosition?,
    // 측정은 null.
    val checkIn: CheckInInput?,
    val autoPause: Boolean,
    val weather: List<WeatherHour> = emptyList(),
    // watch에서 이미 시작한 run의 시작 시각. null이면 Clock 값을 쓴다.
    val startedAt: Instant? = null,
    // prepareStart에 넘길 때는 아직 없어서 null이다. start에 넘길 때는 prepareStart 결과(측정은 006이 만든 값)가 꼭 있어야 한다.
    val startSnapshot: RunStartSnapshot? = null,
    val selection: RunSelection? = null,
    // 버전 차이만으로 유효한 Current 선택을 거절하지 않고 저장된 사다리로 다시 해석한다.
    val preparedPlanVersion: Long = 0,
)

/** [RunRepository.observePageKeys]가 돌려주는 기록 열쇠. 다음 페이지 기준([RunQuery.beforeStartedAt]·[RunQuery.beforeId])으로 쓴다. */
data class RunKey(
    val id: RunId,
    val startedAt: Instant,
)

/** [RunRepository.observePage] 조건. startedAt 내림차순 keyset 페이지다. */
data class RunQuery(
    val kinds: Set<RunKind> = RunKind.entries.toSet(),
    val fromLocalDate: LocalDate? = null,
    val toLocalDate: LocalDate? = null,
    val beforeStartedAt: Instant? = null,
    val limit: Int = 50,
    val beforeId: RunId? = null,
)

/**
 * 진행 중 중간 저장. 수치 값은 현재 값으로 바꾸고, 목록은 지난 저장 뒤 더해진 항목을 seq·index 기준으로 추가하거나 갱신한다.
 */
data class TrackingPatch(
    val elapsedMs: Long,
    val movingMs: Long,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
    val distanceMeters: Double,
    val averagePaceSecPerKm: Double?,
    val stepCount: Long?,
    val routePoints: List<RoutePoint> = emptyList(),
    val splits: List<Split> = emptyList(),
    val cadenceSamples: List<CadenceSample> = emptyList(),
    val pauses: List<Pause> = emptyList(),
    val weather: List<WeatherHour> = emptyList(),
    val heartRateSamples: List<HeartRateSample> = emptyList(),
    val fatigueSignals: List<FatigueSignal> = emptyList(),
    val voiceLogs: List<VoiceLog> = emptyList(),
    val intervals: List<Interval> = emptyList(),
    val segments: List<TrackSegment> = emptyList(),
    val goalCompletedAt: Instant? = null,
    val cadenceValid: Boolean? = null,
    // 006 추적 규칙 버전. 진행 중에도 기록해 두고 종료 때 TrackingResult로 확정한다.
    val trackingRuleVersion: String? = null,
    // 1.1.0. 007 시작 보충값의 인터벌 구성 정보. null이면 지금 값을 그대로 둔다. 결과는 종료 때 TrackingResult로 확정한다.
    val intervalSummary: IntervalSummary? = null,
)

/** 종료 확정 tracking 전체 snapshot. endedAt이 있어야 한다. */
data class TrackingResult(
    val tracking: Tracking,
) {
    fun validate(): DomainResult<TrackingResult> =
        if (tracking.endedAt == null) validationFailure(ValidationCodes.REQUIRED, "tracking.endedAt") else DomainResult.Success(this)
}

enum class CompletionOrigin {
    LOCAL_FINISH,
    SYNC_RESTORE,
    WATCH_TRANSFER,
}

data class RunCompleted(
    val runId: RunId,
    val origin: CompletionOrigin,
)

/** 1.1.0 종료 뒤 tracking 보충 묶음. 이 세 가지뿐이다. */
sealed interface TrackingSupplement {
    val group: TrackingSupplementGroup

    /** 009 DEM GAP 확정. gapSource는 Report.gapSource에 저장한다. */
    data class Gap(
        val gapSplits: List<Split>,
        val gapSource: GapSource,
    ) : TrackingSupplement {
        override val group get() = TrackingSupplementGroup.GAP
    }

    /** 008 종료 계산. */
    data class Fatigue(
        val fatigueSignals: List<FatigueSignal>,
        val fatigueEvaluation: FatigueEvaluation,
    ) : TrackingSupplement {
        override val group get() = TrackingSupplementGroup.FATIGUE
    }

    /**
     * 013 심박 공백 보충. [heartRateSamples]는 보충 뒤 전체 목록이며 기존 표본을 모두 같은 값으로 가져야 한다(seq는 다시 매겨도 된다).
     * 늦게 들어오는 Health Connect 값 때문에 여러 번 보충할 수 있다.
     * [intervals]는 007이 보충된 심박으로 다시 계산한 구간 전체 목록이다. 저장된 구간과 `inHeartRateRangeRatio`만 다를 수 있고,
     * null이면 구간은 그대로 둔다(007 FR-021).
     */
    data class HeartRate(
        val heartRateSamples: List<HeartRateSample>,
        val intervals: List<Interval>? = null,
    ) : TrackingSupplement {
        override val group get() = TrackingSupplementGroup.HEART_RATE

        /** [intervals]가 없거나, [stored]와 개수·순서가 같고 `inHeartRateRangeRatio` 밖의 값이 모두 같은지. */
        fun keepsIntervals(stored: List<Interval>?): Boolean {
            val updated = intervals ?: return true
            if (stored == null || stored.size != updated.size) return false
            return stored.zip(updated).all { (before, after) ->
                before.copy(inHeartRateRangeRatio = null) == after.copy(inHeartRateRangeRatio = null)
            }
        }
    }

    /**
     * 013 케이던스 공백 보충. [cadenceSamples]는 보충 뒤 전체 목록이며 기존 표본을 모두 같은 값으로 가져야 한다(seq는 다시 매겨도 된다).
     * 워치가 끊긴 동안 잰 값을 다시 연결될 때마다 보내므로 여러 번 보충할 수 있다.
     */
    data class Cadence(
        val cadenceSamples: List<CadenceSample>,
    ) : TrackingSupplement {
        override val group get() = TrackingSupplementGroup.CADENCE
    }
}
