package com.learnrun.core.data.feedback

import com.learnrun.core.data.network.apiCall
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * 결과 화면이 보이는 동안 피드백 상태를 1초 간격으로 받는다(T033·T045, research R9). run이 아직 서버에 반영되지 않았으면 부르지 않고
 * sync ack([synced]가 true)를 기다린 뒤 시작한다. 최종 상태를 받거나 [until](결과 화면 진입 + 15초)이 지나면 멈추고, 화면을 나가면 부른 쪽이
 * coroutine을 취소한다. 요청 행이 아직 없어 404가 오면 다음 차례에 다시 본다.
 */
internal class FeedbackPoller(
    private val api: FeedbackApi,
    private val clock: Clock,
    private val store: suspend (FeedbackViewDto) -> Unit,
    private val interval: Duration = Duration.ofSeconds(1),
) {
    suspend fun poll(
        runId: RunId,
        until: Instant,
        synced: Flow<Boolean>,
    ) {
        // 남은 시간은 진입 때 한 번만 계산하고, 기다림과 조회를 모두 그 안에 넣는다.
        val remaining = Duration.between(clock.now(), until)
        if (remaining.isNegative || remaining.isZero) return
        val id = UUID.fromString(runId.toString())
        withTimeoutOrNull(remaining.toMillis()) {
            synced.first { it }
            while (true) {
                val result = apiCall { api.getRunFeedback(id) }
                if (result is DomainResult.Success) {
                    store(result.value)
                    if (result.value.toEntity()?.status in FINAL_STATUSES) return@withTimeoutOrNull
                }
                delay(interval.toMillis())
            }
        }
    }
}
