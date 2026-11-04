package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StartRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** 진행 중 달리기 읽기 창구(contracts/run-session.md). 화면·007·008·013이 구독한다. */
interface RunSessionReader {
    /** 진행 중 달리기가 없으면 null. */
    val snapshot: StateFlow<RunSessionSnapshot?>

    /** replay 0. 놓치면 안 되는 값은 snapshot에도 있다. */
    val events: SharedFlow<RunEvent>

    /** 1Hz 샘플. buffer 120을 넘기면 [RunEvent.SamplesDropped]를 낸다. */
    val samples: SharedFlow<RunSample>
}

/**
 * 001 [StartRequest]에 정책과 정책 입력을 더한 시작 요청. 시작 버튼 연결은 005, 측정 시작은 003이 만든다.
 * 정책은 run 종류에서 정한다(data-model 1절).
 */
data class RunStartRequest(
    val start: StartRequest,
    val policyInput: PolicyInput = NoPolicyInput,
) {
    val policy: RunPolicyKey get() = RunPolicyKey.of(start.kind)
}

enum class RecoveryDecision {
    RESUME,
    FINISH,
}

/** 복구 화면에 보여 줄 값. 측정 공백 20초 초과·24시간 무응답은 묻지 않고 닫으므로 여기 오지 않는다. */
data class RecoveryPrompt(
    val runId: Id,
    val kind: RunKind,
    val gapMs: Long,
    val elapsedMs: Long,
    val distanceMeters: Double,
    val lastCheckpointAt: Instant,
)

/** 진행 중 달리기 명령. 화면과 알림 action이 같은 명령을 쓴다. */
interface RunSessionController {
    /**
     * 성공은 해당 추적 구독의 위치 요청 등록과 FGS 시작 요청까지 확인한 결과다. 첫 fix는 기다리지 않는다.
     * 등록 실패·시간 초과는 Validation(LOCATION_REGISTRATION_FAILED, "location")이며 시작 기록은 START_FAILED로 닫는다.
     * 진행 중 run이 있으면 Validation(NOT_ALLOWED, "runSession")이다.
     */
    suspend fun start(request: RunStartRequest): DomainResult<RunId>

    suspend fun pause(): DomainResult<Unit>

    suspend fun resume(): DomainResult<Unit>

    /** 길게 누르기 판정은 화면 책임이다. */
    suspend fun finish(reason: FinishReason = FinishReason.USER): DomainResult<Unit>

    /** false면 이번 달리기에서 사용자가 직접 끈 것으로 남긴다(FR-028). */
    suspend fun setMetronome(enabled: Boolean): DomainResult<Unit>

    /** 코칭 음소거(FR-041). 켜면 이번 러닝이 끝날 때까지 페이스 상태 안내를 내지 않는다. 진행 중인 러닝이 없으면 아무 일도 하지 않는다. */
    suspend fun setCoachingMuted(muted: Boolean): DomainResult<Unit> = DomainResult.Success(Unit)

    suspend fun recover(decision: RecoveryDecision): DomainResult<Unit>

    /** 앱 실행 때 복구할 세션이 있으면 값. 013의 워치만 결과 화면보다 먼저 보여 준다. */
    fun observeRecovery(): Flow<RecoveryPrompt?>
}
