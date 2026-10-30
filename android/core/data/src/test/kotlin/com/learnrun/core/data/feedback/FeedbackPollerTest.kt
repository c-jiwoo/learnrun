package com.learnrun.core.data.feedback

import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import retrofit2.Response
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T040: 결과 화면 polling. run이 서버에 반영되기 전에는 부르지 않고 sync ack 뒤 시작한다. 1초 간격으로 받고, 최종 상태를 받거나 결과 화면 진입
 * 15초가 지나면 멈춘다. 요청 행이 아직 없어 404가 오면 다음 차례에 다시 본다. 15초 뒤 도착한 문장을 결과 화면에 그리지 않는 판단은
 * FeedbackAiSource 몫이다(feature/feedback FeedbackAiSourceTest).
 */
class FeedbackPollerTest {
    private val openedAt = Instant.parse("2026-10-22T06:30:00Z")
    private val clock = FixedClock(openedAt, ZoneId.of("Asia/Seoul"))
    private val runId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private val until = openedAt.plusSeconds(15)
    private val api = ScriptedApi()
    private val stored = mutableListOf<String>()
    private val poller = FeedbackPoller(api, clock, store = { stored += it.status })

    @Test
    fun `반영된 run은 1초 간격으로 받고 최종 상태를 받으면 멈춘다`() =
        runTest {
            api.responses.addAll(listOf(view("PENDING"), view("REQUESTING"), view("GENERATED"), view("GENERATED")))

            poller.poll(runId, until, MutableStateFlow(true))

            assertEquals(3, api.calls.size)
            assertEquals(listOf(0L, 1_000L, 2_000L), api.calls)
            assertEquals(listOf("PENDING", "REQUESTING", "GENERATED"), stored)
        }

    @Test
    fun `결과 화면 진입 15초가 지나면 최종 상태가 아니어도 멈춘다`() =
        runTest {
            repeat(20) { api.responses.add(view("REQUESTING")) }

            poller.poll(runId, until, MutableStateFlow(true))

            assertEquals(15, api.calls.size)
            assertTrue(currentTime <= 15_000L, "15초를 넘겨 기다렸다: $currentTime")
        }

    @Test
    fun `요청 행이 아직 없어 404가 오면 다음 차례에 다시 본다`() =
        runTest {
            api.responses.addAll(listOf(null, null, view("GENERATED")))

            poller.poll(runId, until, MutableStateFlow(true))

            assertEquals(3, api.calls.size)
            assertEquals(listOf("GENERATED"), stored)
        }

    @Test
    fun `run이 반영되기 전에는 부르지 않고 sync ack 뒤 남은 시간만 받는다`() =
        runTest {
            repeat(20) { api.responses.add(view("REQUESTING")) }
            val synced = MutableStateFlow(false)

            val job = launch { poller.poll(runId, until, synced) }
            advanceTimeBy(12_000)
            runCurrent()
            assertEquals(0, api.calls.size)

            synced.value = true
            advanceUntilIdle()
            job.join()

            // 12초에 ack가 와서 12·13·14초에 세 번 받고 15초에 멈춘다.
            assertEquals(listOf(12_000L, 13_000L, 14_000L), api.calls)
        }

    @Test
    fun `15초 안에 반영되지 않으면 한 번도 부르지 않는다`() =
        runTest {
            poller.poll(runId, until, MutableStateFlow(false))

            assertEquals(0, api.calls.size)
            assertTrue(currentTime <= 15_000L)
        }

    @Test
    fun `이미 15초가 지났으면 바로 끝난다`() =
        runTest {
            poller.poll(runId, openedAt.minusSeconds(1), MutableStateFlow(true))

            assertEquals(0, api.calls.size)
            assertEquals(0L, currentTime)
        }

    private fun view(status: String) =
        FeedbackViewDto(
            runId = UUID.fromString(runId.toString()),
            status = status,
            sentences = if (status == "GENERATED") listOf("잘 달렸어요.") else emptyList(),
            displayOnResult = status == "GENERATED",
            requestedAt = openedAt,
            generatedAt = if (status == "GENERATED") openedAt.plusSeconds(2) else null,
            revision = 1,
            updatedAt = openedAt,
        )

    // 응답 순서대로 돌려준다. null은 404. 부른 시각(가상 시간)을 남긴다.
    private inner class ScriptedApi : FeedbackApi {
        val responses = ArrayDeque<FeedbackViewDto?>()
        val calls = mutableListOf<Long>()

        override suspend fun getRunFeedback(runId: UUID): Response<FeedbackViewDto> {
            calls += currentCoroutineContext()[TestCoroutineScheduler]?.currentTime ?: -1L
            val next = responses.removeFirstOrNull()
            return next?.let { Response.success(it) } ?: Response.error(404, "{}".toResponseBody())
        }

        override suspend fun ensureRunFeedback(runId: UUID): Response<FeedbackViewDto> = Response.error(409, "{}".toResponseBody())

        override suspend fun putFeedbackReaction(
            runId: UUID,
            body: FeedbackReactionPutDto,
        ): Response<FeedbackReactionDto> = Response.error(409, "{}".toResponseBody())

        override suspend fun listFeedbackChanges(
            cursor: String?,
            limit: Int,
        ): Response<FeedbackPageDto> = Response.error(409, "{}".toResponseBody())
    }
}
