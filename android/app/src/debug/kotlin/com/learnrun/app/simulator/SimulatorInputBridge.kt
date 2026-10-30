package com.learnrun.app.simulator

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.simulator.input.DomainInputs
import com.learnrun.core.simulator.input.InputChannel
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.input.InputTick
import com.learnrun.core.simulator.inputs.SimulatedInputs
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.time.VirtualTimeline
import com.learnrun.core.simulator.time.VirtualTimeline.Phase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch

/**
 * 입력 다리(T042). [InputGenerator]가 만든 입력을 [SwitchableTrackingInputs]에 설치한 가상 소스로 흘리고,
 * 저장된 달리기 명령을 그 가상 시각에 기존 [RunSessionController]로 보낸다.
 *
 * - 입력 공급은 [startSupply]부터다. 세션이 앱 run 시작 성공을 확인한 뒤 부른다.
 * - 같은 가상 시각에는 저장된 명령 → 생성기 이벤트 적용 → 입력(위치, 걸음, 기압, 워치, 배터리, 날씨) 순서로 처리한다.
 *   앱 엔진은 입력을 자기 스레드에서 받으므로 채널 사이 처리 순서까지는 보장하지 않는다(FR-008 앱 재생 범위).
 *   다만 넘긴 입력을 엔진이 다 처리할 때까지 진행기가 기다리므로 같은 초의 입력은 그 초의 tick보다 먼저 들어간다(T117).
 * - 코스 구간의 바람은 날씨 입력으로 보낸다(FR-022, T012 seam).
 * - 누락(null) 값은 보내지 않는다. 워치 재전송 값은 측정 시각 그대로 보낸다.
 */
class SimulatorInputBridge(
    private val scenario: Scenario,
    private val timeline: VirtualTimeline,
    private val generator: InputGenerator,
    private val controller: RunSessionController,
    private val scope: CoroutineScope,
    private val onTick: (InputTick) -> Unit = {},
    private val onCommand: (atMs: Long, RunAction, Result<Unit>) -> Unit = { _, _, _ -> },
) {
    private val domain = DomainInputs(scenario.clock)

    // 엔진이 구독하기 전 값은 공급하지 않으므로 replay는 두지 않는다. 엔진이 느려도 입력을 버리지 않게 넉넉히 쌓는다.
    private fun <T> channel() = MutableSharedFlow<T>(extraBufferCapacity = BUFFER, onBufferOverflow = BufferOverflow.SUSPEND)

    // 구독자마다 값 하나를 넘긴다. 구독자가 그 값을 다 처리하면 [acked]가 진행기에 알린다.
    private fun <T> MutableSharedFlow<T>.supply(value: T) {
        val subscribers = subscriptionCount.value
        // 엔진이 값을 받자마자 처리를 끝낼 수 있으므로 넘기기 전에 센다.
        timeline.handOff(subscribers)
        if (!tryEmit(value)) repeat(subscribers) { timeline.handled() }
    }

    // 엔진의 collect 블록이 값을 다 처리한 뒤에 emit이 돌아온다. first()처럼 받자마자 구독을 끝내도 처리한 것으로 센다.
    private fun <T> Flow<T>.acked(): Flow<T> =
        flow {
            collect {
                try {
                    emit(it)
                } finally {
                    timeline.handled()
                }
            }
        }

    private val fixes = channel<LocationFix>()
    private val steps = channel<StepReading>()
    private val pressure = channel<PressureAltitude>()
    private val watch = channel<WatchLiveSample>()
    private val battery = channel<Int>()
    private val weather = channel<List<WeatherHour>>()
    private val availability = MutableStateFlow(LocationAvailability.AVAILABLE)

    @Volatile
    var finishedSupply = false
        private set

    val inputs: SimulatedInputs =
        SimulatedInputs(
            location =
                object : LocationUpdates {
                    // 가상 위치는 구독하는 순간 등록된 것으로 본다.
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = fixes.onSubscription { onRegistered() }.acked()

                    override fun availability(): Flow<LocationAvailability> = availability
                },
            monotonic = timeline.monotonic,
            clock = timeline.clock,
            waiter = timeline.waiter,
            steps =
                object : StepReadings {
                    override val available: Boolean = true

                    override fun readings(): Flow<StepReading> = steps.acked()
                },
            pressure =
                object : PressureReadings {
                    override val available: Boolean = true

                    override fun readings(): Flow<PressureAltitude> = pressure.acked()
                },
            battery =
                object : BatteryLevels {
                    override fun levels(): Flow<Int> = battery.acked()
                },
            weather =
                object : WeatherUpdates {
                    override fun updates(): Flow<List<WeatherHour>> = weather.acked()
                },
            watch =
                object : WatchLiveData {
                    override fun samples(runId: RunId): Flow<WatchLiveSample> = watch.acked()
                },
        )

    /** 지금 가상 시각부터 입력과 저장된 명령을 예약한다. */
    fun startSupply() {
        scenario.events.forEach { event ->
            val command = event.payload as? EventPayload.RunCommand ?: return@forEach
            if (event.atMs >= timeline.nowMs) timeline.schedule(event.atMs, Phase.EVENT) { send(event.atMs, command.action) }
        }
        generator.nextTickMs()?.let(::scheduleTick)
    }

    private fun scheduleTick(atMs: Long) {
        timeline.schedule(atMs, Phase.EVENT) {
            val tick = generator.step() ?: return@schedule
            timeline.schedule(atMs, Phase.INPUT) { supply(tick) }
            val next = generator.nextTickMs()
            if (next == null) finishedSupply = true else scheduleTick(next)
        }
    }

    private fun supply(tick: InputTick) {
        onTick(tick)
        tick.envelopes.forEach { envelope ->
            when (envelope.channel) {
                InputChannel.LOCATION -> domain.location(envelope)?.let { fixes.supply(it) }
                InputChannel.STEPS -> domain.steps(envelope)?.let { steps.supply(it) }
                InputChannel.PRESSURE -> domain.pressure(envelope)?.let { pressure.supply(it) }
                InputChannel.WATCH -> domain.watch(envelope)?.let { watch.supply(it) }
                InputChannel.PHONE_BATTERY -> domain.battery(envelope)?.let { battery.supply(it) }
                InputChannel.WATCH_BATTERY -> Unit
                InputChannel.WIND -> domain.weather(envelope)?.let { weather.supply(it) }
            }
        }
    }

    private fun send(
        atMs: Long,
        action: RunAction,
    ) {
        // 엔진 스레드에 넘기기 전까지 바로 실행해 같은 시각 tick보다 명령이 먼저 엔진에 들어가게 한다(T117).
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result =
                when (action) {
                    RunAction.PAUSE -> controller.pause()
                    RunAction.RESUME -> controller.resume()
                    RunAction.FINISH -> controller.finish(FinishReason.USER)
                }
            onCommand(
                atMs,
                action,
                if (result is DomainResult.Success) Result.success(Unit) else Result.failure(IllegalStateException("$result")),
            )
        }
    }

    private companion object {
        const val BUFFER = 4_096
    }
}
