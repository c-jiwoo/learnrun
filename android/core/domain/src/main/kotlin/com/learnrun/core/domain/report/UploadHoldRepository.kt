package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.Flow

/**
 * 짧은 기록 전송 보류 저장소(data-model 5절 `UploadHold`, research 15절). 구현은 `core/data/report`의 Room `run_upload_holds`이고
 * 서버로 보내지 않는다. hold 행이 있는 run은 001 sync가 `START`를 뺀 영역을 보내지 않는다.
 * hold 행은 006 종료 저장이 `RunRepository.finish(holdUpload = true)`로 종료 tracking과 같은 트랜잭션에 넣는다.
 * 결과 화면(T044)은 "보관"·응답 없이 화면 이탈 때 [release], "버리기" 때 [discard]를 부른다.
 */
interface UploadHoldRepository {
    /** hold 행이 있는지 Room에서 바로 읽는다. 결과 화면은 이 값을 캐시하지 않는다. */
    fun observeHeld(runId: RunId): Flow<Boolean>

    suspend fun isHeld(runId: RunId): DomainResult<Boolean>

    /**
     * 이미 끝난 run에 hold 행을 넣는다. 006 종료 저장은 이 함수가 아니라 `RunRepository.finish(holdUpload = true)`를 쓴다.
     * run이 없으면 Validation(REQUIRED, "runId"), 진행 중이면 Validation(NOT_ALLOWED, "tracking.endedAt")이다.
     */
    suspend fun hold(runId: RunId): DomainResult<Unit>

    /** hold 행을 지우고 sync를 깨운다. 남은 outbox 행이 평소처럼 나간다. hold가 없으면 아무것도 하지 않는다. */
    suspend fun release(runId: RunId): DomainResult<Unit>

    /**
     * hold 행·보내지 않은(`PENDING`) outbox 행·run 집계·`run_report_details`를 한 트랜잭션에 지운다.
     * 종료 tracking이 이미 서버에 반영됐거나 hold가 이미 풀린 기록은 지우지 않고 [release]와 같이 처리한 뒤 [DiscardOutcome.KEPT]를 준다.
     */
    suspend fun discard(runId: RunId): DomainResult<DiscardOutcome>

    /** 남은 hold를 모두 풀고 sync를 깨운다. 푼 개수를 준다. 앱 프로세스 시작 때 [ReleaseStaleUploadHolds]가 부른다. */
    suspend fun releaseAll(): DomainResult<Int>
}

/** "버리기" 결과. KEPT면 결과 화면이 "판정 없이 보관" 문구를 보인다(FR-006). */
enum class DiscardOutcome {
    DISCARDED,
    KEPT,
}
