package com.learnrun.core.domain.report.card

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * 기록 카드 저장소(data-model 3절). 구현은 `core/data/report`의 Room `record_cards`이고 서버로 보내지 않는다.
 * run 행이 지워지면 같이 지워진다. 이미지 파일은 부르는 쪽이 지우고, 남은 파일은 앱 시작 정리(`CardImageSweeper`)가 지운다.
 */
interface RecordCardRepository {
    /** 그 기록의 카드. `PHOTO`, `AUTO` 순서로 최대 2개다. */
    fun observe(runId: RunId): Flow<List<RecordCard>>

    suspend fun get(
        runId: RunId,
        kind: CardKind,
    ): DomainResult<RecordCard?>

    /**
     * 같은 기록·종류의 카드가 있으면 바꾼다. 바뀌어 빠진 이전 카드를 돌려줘서 부르는 쪽이 그 이미지 파일을 지우게 한다.
     * run 행이 없으면 Validation(REQUIRED, "runId"), 값이 어긋나면 [RecordCard.validate]의 실패를 돌려준다.
     */
    suspend fun save(card: RecordCard): DomainResult<RecordCard?>

    /** 공유 시트를 연 시각을 남긴다. 카드가 없으면 Validation(REQUIRED, "id"). */
    suspend fun markShared(
        id: Id,
        sharedAt: Instant,
    ): DomainResult<Unit>
}
