package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** 한 번만 알리는 안내의 발화 여부(data-model 1절 warnings). */
data class RunWarnings(
    val batteryLow: Boolean = false,
    val pauseLong: Boolean = false,
    val noCadence: Boolean = false,
)

/** 이번 달리기의 메트로놈 설정(data-model 4절). 기본은 꺼짐이다. */
data class MetronomeSetting(
    val enabled: Boolean,
    val targetSpm: Int,
    val targetSource: MetronomeTargetSource,
    val userTurnedOff: Boolean,
)

/**
 * 진행 중 달리기 재개용 로컬 상태(data-model 1절 RunSession). Room `run_sessions`에 두고 동기화하지 않는다.
 * 휴대폰에 한 행만 있다. 종료 처리가 끝나면 지운다.
 */
data class RunSessionRecord(
    val runId: RunId,
    val policy: RunPolicyKey,
    val kind: RunKind,
    val mode: RunMode,
    val state: RunSessionState,
    // PAUSED일 때만.
    val pauseKind: PauseKind?,
    // 지금 일시정지가 시작된 시각. 방치 자동 종료의 endedAt이다(FR-032).
    val pausedAt: Instant?,
    val autoPauseEnabled: Boolean,
    val startedAt: Instant,
    val startElapsedNanos: Long,
    val bootCount: Int,
    val lastCheckpointAt: Instant,
    val lastCheckpointElapsedNanos: Long,
    val elapsedMs: Long,
    val movingMs: Long,
    val distanceMeters: Double,
    val currentContinuousMs: Long,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
    val goalCompletedAt: Instant?,
    val nextSplitIndex: Int,
    // 마지막으로 저장한 seq. 아직 없으면 -1.
    val lastPointSeq: Int,
    val lastCadenceSeq: Int,
    val lastHeartRateSeq: Int,
    val lastSegmentSeq: Int,
    val stepCounterBase: Double?,
    val cadenceSource: CadenceSource?,
    // 페이스 코치 상태(상태별 확정 시각, phraseKey별 마지막 발화 시각, 처음 1km 여부)를 직렬화한 값.
    val paceCoachState: String?,
    val metronome: MetronomeSetting,
    // RunPolicy가 소유하는 상태를 직렬화한 값.
    val policyState: String?,
    val warnings: RunWarnings,
    val ruleVersion: String,
    // 앱 공백(APP_GAP)으로 이동 시간에서 뺀 누적 시간.
    val appGapMs: Long = 0,
    // FINISHING일 때 종료 이유.
    val finishReason: FinishReason? = null,
)

/**
 * `run_sessions`와 중간 저장 port(research 13절). 구현은 core:data다.
 * feature 모듈은 core:data를 참조하지 못하므로(빌드 규칙) 006 엔진은 이 port로 저장한다.
 */
interface RunSessionStore {
    /** RUNNING·PAUSED·FINISHING·PREPARING 행. 없으면 null. */
    suspend fun active(): RunSessionRecord?

    fun observeActive(): Flow<RunSessionRecord?>

    /**
     * 지난 저장 뒤 추가된 경로 점·케이던스·심박·일시정지·구간·음성 로그([patch])와 [session]을 한 Room 트랜잭션으로 쓴다.
     * 이미 저장한 seq는 다시 쓰지 않는다. [patch]가 null이면 세션 행만 바꾼다.
     */
    suspend fun checkpoint(
        session: RunSessionRecord,
        patch: TrackingPatch?,
    ): DomainResult<Unit>

    /**
     * 종료 확정(001 RunRepository.finish) 뒤 세션 행을 지운다. 이미 끝난 run이면 확정은 건너뛰고 행만 지운다.
     * 저장소가 잠시 안 돼 실패하면 행을 FINISHING으로 남겨 다음 실행 때 다시 시도한다(FR-004).
     * 다시 해도 같은 값이면 매번 실패하는 오류(Validation·Conflict)는 행을 지우고 실패를 돌려준다. run은 마지막 중간 저장까지 남는다.
     * [holdUpload]는 001 RunRepository.finish에 그대로 넘긴다(009 짧은 기록 전송 보류, 같은 트랜잭션).
     */
    suspend fun finish(
        session: RunSessionRecord,
        result: TrackingResult,
        holdUpload: Boolean = false,
    ): DomainResult<Unit>
}

/**
 * 시작 저장 port(research 13절, T040). 001 `RunRepository.start`(runId 발급·시작 조건 고정·outbox),
 * `RunPolicy.initialRecord` 보충값, 첫 `run_sessions` 행을 한 Room 트랜잭션으로 쓴다. 구현은 core:data `RunStartWriter`다.
 */
interface RunStartStore {
    /** 진행 중 세션이 이미 있으면 Validation(NOT_ALLOWED, "runSession")이다. [session]은 저장된 run으로 첫 세션 행을 만든다. */
    suspend fun start(
        request: StartRequest,
        supplement: RecordSupplement?,
        session: (RunRecord) -> RunSessionRecord,
    ): DomainResult<RunRecord>
}
