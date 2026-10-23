package com.learnrun.core.data.feedback

import com.learnrun.core.data.network.apiCall
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * 결과 화면이 보이는 동안 피드백 상태를 1초 간격으로 받는다(T033, research R9). 최종 상태를 받거나 [until](결과 화면 진입 + 8초)이 지나면 멈추고,
 * 화면을 나가면 부른 쪽이 coroutine을 취소한다. 요청 행이 아직 없어 404가 오면(run 미반영 포함) 다음 차례에 다시 본다.
 * run 미반영 때 polling 대신 동기화를 기다리는 처리는 US2(T045)가 더한다.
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
    ) {
        // 남은 시간을 조회 횟수로 바꿔 둔다. 시계가 멈춘 테스트에서도 끝난다.
        val remaining = Duration.between(clock.now(), until)
        if (remaining.isNegative || remaining.isZero) return
        val rounds = (remaining.toMillis() + interval.toMillis() - 1) / interval.toMillis()
        val id = UUID.fromString(runId.toString())
        for (round in 0 until rounds) {
            val result = apiCall { api.getRunFeedback(id) }
            if (result is DomainResult.Success) {
                store(result.value)
                if (result.value.toEntity()?.status in FINAL_STATUSES) return
            }
            if (round < rounds - 1) delay(interval.toMillis())
        }
    }
}
