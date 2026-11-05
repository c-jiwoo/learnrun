package com.learnrun.app.watch

import android.app.Application
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchStartDecision
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * T018: 휴대폰+워치 시작 전 워치 확인을 실제 006 controller·Room 시작 트랜잭션과 연결해 본다(013 FR-012).
 * 001 시작 조건은 저장 뒤 바꿀 수 없으므로, 확인 결과에 따라 처음부터 맞는 방식으로 저장되는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PhoneWatchStartFallbackTest {
    private val harness =
        RunControllerHarness(RuntimeEnvironment.getApplication(), Id(UUID.fromString("00000000-0013-4000-8000-000000000218")), seed = 218)
    private val watchRunId = Id(UUID.fromString("00000000-0013-4000-8000-000000000318"))

    @Before
    fun setUp() = runBlocking { harness.open() }

    @After
    fun tearDown() = runBlocking { harness.close() }

    private class RecordingStarter(
        private val decide: (RunStartRequest) -> WatchStartDecision,
    ) : WatchMeasurementStarter {
        val calls = mutableListOf<RunStartRequest>()
        val aborted = mutableListOf<Id>()

        override suspend fun confirm(request: RunStartRequest): WatchStartDecision {
            calls += request
            return decide(request)
        }

        override suspend fun abort(runId: Id) {
            aborted += runId
        }

        override suspend fun reattach(runId: Id) = Unit
    }

    // 013 bridge처럼 runId를 미리 발급해 넣는다.
    private fun RunStartRequest.withRunId() = copy(start = start.copy(runId = watchRunId))

    @Test
    fun `워치 확인이 없으면 휴대폰만과 기본 위치로 저장하고 한 번 알린다`() =
        runBlocking {
            val starter =
                RecordingStarter { request ->
                    val fallback =
                        request.withRunId().let {
                            it.copy(
                                start = it.start.copy(mode = RunMode.PHONE, phonePosition = PhonePosition.POCKET),
                            )
                        }
                    WatchStartDecision(fallback, fellBack = true)
                }
            val controller = harness.controller(starter)

            val result = controller.start(harness.phoneWatchRequest())

            assertTrue("$result", result is DomainResult.Success)
            assertEquals(watchRunId, result.getOrNull())
            val saved = harness.runs.observe(watchRunId).first()!!
            assertEquals(RunMode.PHONE, saved.mode)
            assertEquals(PhonePosition.POCKET, saved.phonePosition)
            assertTrue(
                harness.holder.snapshot
                    .first { it != null }!!
                    .watchStartFailed,
            )
            assertEquals(1, starter.calls.size)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }

    @Test
    fun `워치 확인이 되면 휴대폰+워치로 저장하고 알리지 않는다`() =
        runBlocking {
            val starter = RecordingStarter { WatchStartDecision(it.withRunId(), fellBack = false) }
            val controller = harness.controller(starter)

            val result = controller.start(harness.phoneWatchRequest())

            assertTrue("$result", result is DomainResult.Success)
            val saved = harness.runs.observe(watchRunId).first()!!
            assertEquals(RunMode.PHONE_WATCH, saved.mode)
            assertFalse(
                harness.holder.snapshot
                    .first { it != null }!!
                    .watchStartFailed,
            )
            assertEquals(DomainResult.Success(Unit), controller.finish())
            assertTrue(starter.aborted.isEmpty())
        }

    @Test
    fun `워치 확인 뒤 기록을 만들지 못하면 워치 측정을 멈춘다`() =
        runBlocking {
            // 확인은 됐지만 시작 조건이 잘못돼 001 저장 전에 거절되는 경우.
            val starter =
                RecordingStarter { request ->
                    val confirmed = request.withRunId()
                    val invalid = confirmed.start.startSnapshot!!.copy(weightKg = -1.0)
                    WatchStartDecision(confirmed.copy(start = confirmed.start.copy(startSnapshot = invalid)), fellBack = false)
                }
            val controller = harness.controller(starter)

            val result = controller.start(harness.phoneWatchRequest())

            assertTrue("$result", result is DomainResult.Failure)
            assertEquals(listOf(watchRunId), starter.aborted)
        }

    @Test
    fun `휴대폰만 요청은 워치 확인을 부르지 않는다`() =
        runBlocking {
            val starter = RecordingStarter { WatchStartDecision(it, fellBack = false) }
            val controller = harness.controller(starter)
            val phone =
                harness
                    .phoneWatchRequest(
                        RunMode.PHONE,
                    ).let { it.copy(start = it.start.copy(phonePosition = PhonePosition.ARMBAND)) }

            val result = controller.start(phone)

            assertTrue("$result", result is DomainResult.Success)
            assertEquals(0, starter.calls.size)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }
}
