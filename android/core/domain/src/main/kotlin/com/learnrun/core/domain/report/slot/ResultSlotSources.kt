package com.learnrun.core.domain.report.slot

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

// 결과 화면 자리 내용을 주는 port. 각 스펙이 구현을 Hilt로 바꿔 끼운다. 그 전에는 아래 기본값이 자리를 비운다.

/** 008 `FatigueSectionMapper.map(run, evaluation)`. 저장된 값만 읽는 순수 함수다. */
fun interface FatigueSectionSource {
    fun section(record: RunRecord): FatigueSectionModel?

    /** 008이 들어오기 전 기본값. 피로 자리를 그리지 않는다. */
    object None : FatigueSectionSource {
        override fun section(record: RunRecord): FatigueSectionModel? = null
    }
}

/** 010 `FeedbackRepository.observe(runId)`를 자리 모델로 바꾼 값. */
fun interface AiFeedbackSource {
    fun observe(runId: RunId): Flow<AiFeedbackSlot>

    /** 결과 화면의 도움 반응. 실제 저장소가 없는 기본 구현은 저장 성공으로 처리하지 않는다. */
    suspend fun markHelpful(runId: RunId): DomainResult<Unit> = DomainResult.Failure(DomainError.Unavailable())

    /** 010이 들어오기 전 기본값. AI 자리를 접는다. */
    object Hidden : AiFeedbackSource {
        override fun observe(runId: RunId): Flow<AiFeedbackSlot> = flowOf(AiFeedbackSlot.HIDDEN)
    }
}

/** 012 XP 적립. 적립이 없으면 null. */
fun interface XpSource {
    fun observe(runId: RunId): Flow<XpBadge?>

    /** 012가 들어오기 전 기본값. XP 자리를 그리지 않는다. */
    object None : XpSource {
        override fun observe(runId: RunId): Flow<XpBadge?> = flowOf(null)
    }
}
