package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow

/**
 * 012 XpRepository.observeRunAward의 lines만 읽는 선택적 연결점.
 * 012가 바인딩하기 전이나 해당 run의 적립이 없으면 null이다. 계산·지급 동작은 두지 않는다.
 */
fun interface RecordXpReader {
    fun observeRunEntries(runId: Id): Flow<List<RecordXpEntry>?>
}
