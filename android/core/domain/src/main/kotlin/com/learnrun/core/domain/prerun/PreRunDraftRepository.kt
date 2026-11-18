package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.prerun.model.PreRunDraft

/** 계정별 달리기 준비 초안을 보관하는 로컬 전용 저장소다. */
interface PreRunDraftRepository {
    /** 저장된 초안을 읽는다. 체크인 완료 후 30분, 체크인 전이면 마지막 저장 후 30분을 넘긴 초안은 삭제하고 null을 반환한다. */
    suspend fun get(): DomainResult<PreRunDraft?>

    /** 현재 계정의 초안을 사용자당 한 행으로 저장한다. */
    suspend fun save(draft: PreRunDraft): DomainResult<Unit>

    /**
     * 화면 이탈 시 체크인하지 않은 스테이지 초안과 측정 초안을 버린다.
     * 강풍·GPS 안내를 이미 보였으면 답과 선택만 비우고 그 기록은 남겨 재진입 때 다시 띄우지 않는다(SC-005).
     */
    suspend fun discardOnExit(): DomainResult<Unit>

    /** 출발 또는 워치 전달 성공 후 초안을 삭제한다. */
    suspend fun complete(): DomainResult<Unit>
}
