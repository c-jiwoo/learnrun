package com.learnrun.stage

import java.util.UUID

/**
 * 기반 상태를 저장하기 전에 다른 spec이 규칙을 더하는 자리(예: 004 스테이지 규칙, 003 측정 규칙).
 * 001 전이 검증을 통과한 뒤, 같은 트랜잭션에서 저장 직전에 부른다.
 * 거절하려면 BusinessRuleException(422)이나 ConflictException(409)을 던진다.
 */
interface FoundationSyncHook {
    fun beforeSave(
        userId: UUID,
        before: FoundationSnapshot,
        plan: FoundationPlan,
    )
}
