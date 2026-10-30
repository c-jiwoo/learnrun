package com.learnrun.app.simulator

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchStartDecision
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.simulator.inputs.SimulatedInputs
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.inputs.SwitchingWatchMeasurementStarter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * T115: 시뮬레이터가 가상 입력을 설치한 동안 휴대폰+워치 시나리오가 휴대폰 방식으로 바뀌지 않는다.
 * 실제 워치가 없으면 013 확인은 PHONE으로 바꾼 결정을 돌려주므로, 설치한 동안만 가상 확인으로 대신한다. 평소에는 013을 그대로 부른다.
 */
class SimulatorWatchStartTest {
    private val runId = RunId(UUID.fromString("00000000-0115-4000-8000-000000000001"))
    private val request =
        RunStartRequest(
            StartRequest(
                runId = runId,
                kind = RunKind.MAINTENANCE,
                goalSnapshot = null,
                mode = RunMode.PHONE_WATCH,
                phonePosition = null,
                checkIn = null,
                autoPause = true,
            ),
        )

    // 실제 013처럼 워치가 없으면 휴대폰으로 바꾼다.
    private class Real : WatchMeasurementStarter {
        val calls = mutableListOf<String>()

        override suspend fun confirm(request: RunStartRequest): WatchStartDecision {
            calls += "confirm"
            return WatchStartDecision(request.copy(start = request.start.copy(mode = RunMode.PHONE)), fellBack = true)
        }

        override suspend fun abort(runId: RunId) {
            calls += "abort"
        }

        override suspend fun reattach(runId: RunId) {
            calls += "reattach"
        }
    }

    private val real = Real()
    private val starter = SwitchingWatchMeasurementStarter(real)

    @AfterEach
    fun tearDown() = SwitchableTrackingInputs.clear()

    @Test
    fun `가상 입력을 설치한 동안은 PHONE_WATCH 그대로 시작하고 013을 부르지 않는다`() =
        runBlocking {
            SwitchableTrackingInputs.install(simulated())

            val decision = starter.confirm(request)
            starter.abort(runId)
            starter.reattach(runId)

            assertEquals(RunMode.PHONE_WATCH, decision.request.start.mode)
            assertFalse(decision.fellBack)
            assertEquals(emptyList<String>(), real.calls)
        }

    @Test
    fun `설치 전과 해제 뒤에는 실제 013 확인을 그대로 부른다`() =
        runBlocking {
            val before = starter.confirm(request)
            SwitchableTrackingInputs.install(simulated())
            SwitchableTrackingInputs.clear()
            val after = starter.confirm(request)
            starter.abort(runId)
            starter.reattach(runId)

            assertEquals(RunMode.PHONE, before.request.start.mode)
            assertEquals(RunMode.PHONE, after.request.start.mode)
            assertEquals(listOf("confirm", "confirm", "abort", "reattach"), real.calls)
        }

    private fun simulated() =
        SimulatedInputs(
            location =
                object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = emptyFlow()

                    override fun availability(): Flow<LocationAvailability> = emptyFlow()
                },
            monotonic =
                object : MonotonicClock {
                    override fun elapsedRealtimeNanos() = 0L

                    override fun bootCount() = 1
                },
            clock = FixedClock(Instant.parse("2026-10-30T00:00:00Z"), ZoneOffset.UTC),
            waiter = RunWaiter.REAL,
            steps =
                object : StepReadings {
                    override val available = true

                    override fun readings(): Flow<StepReading> = emptyFlow()
                },
            pressure =
                object : PressureReadings {
                    override val available = false

                    override fun readings(): Flow<PressureAltitude> = emptyFlow()
                },
            battery =
                object : BatteryLevels {
                    override fun levels(): Flow<Int> = emptyFlow()
                },
            weather = WeatherUpdates.NONE,
            watch =
                object : WatchLiveData {
                    override fun samples(runId: RunId): Flow<WatchLiveSample> = emptyFlow()
                },
        )
}
