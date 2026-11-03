package com.learnrun.feature.tracking.engine

import android.util.Log
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.CadenceDiagnostics
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.feature.tracking.audio.PauseTonePlayer
import com.learnrun.feature.tracking.audio.TtsVoiceOutput
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.service.RunNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.util.Optional
import javax.inject.Inject

/** 달리기마다 엔진과 runner를 만든다. 엔진 호출은 달리기마다 한 스레드(limitedParallelism(1))에서만 한다. */
class RunEngineFactory
    @Inject
    constructor(
        private val config: TrackingRuleConfig,
        private val clock: Clock,
        private val monotonic: MonotonicClock,
        private val store: RunSessionStore,
        private val voice: VoiceGuidanceQueue,
        private val holder: ActiveRunSessionHolder,
        private val locations: LocationUpdates,
        private val barometer: PressureReadings,
        private val stepCounter: StepReadings,
        private val watch: Optional<WatchLiveData>,
        private val tts: TtsVoiceOutput,
        private val tone: PauseTonePlayer,
        private val notification: RunNotification,
        private val fatigueSignals: Flow<@JvmSuppressWildcards FatigueSignal>,
        private val waiter: RunWaiter = RunWaiter.REAL,
        private val weatherUpdates: WeatherUpdates = WeatherUpdates.NONE,
        private val watchStatus: Optional<WatchStatusProvider> = Optional.empty(),
    ) {
        @OptIn(ExperimentalCoroutinesApi::class)
        fun create(
            context: RunContext,
            session: RunSessionRecord,
            restored: Tracking?,
            policy: RunPolicy,
            policyInput: PolicyInput,
        ): RunEngineRunner {
            val engine =
                RunEngine(
                    context = context,
                    session = session,
                    restored = restored,
                    policy = policy,
                    policyInput = context.policyInput(policyInput),
                    config = config,
                    clock = clock,
                    monotonic = monotonic,
                    store = store,
                    voice = voice,
                    drainVoiceLogs = voice::drainVoiceLogs,
                    holder = holder,
                    awaitVoiceStarted = { voice.awaitStarted(VOICE_WAIT_MS) },
                    phoneCadenceAvailable = stepCounter.available,
                    voiceUnavailable = { tts.unavailable.value },
                    pauseTone = tone::play,
                    onPauseLong = { notification.notify(RunNotification.PAUSE_LONG_ID, notification.pauseLong()) },
                    onPauseLongDismiss = { notification.cancel(RunNotification.PAUSE_LONG_ID) },
                    cadenceDiagnostics =
                        CadenceDiagnostics { message ->
                            if (Log.isLoggable(
                                    "CadenceTrace",
                                    Log.DEBUG,
                                )
                            ) {
                                Log.d("CadenceTrace", "run=${context.runId.value} mode=${context.mode} $message")
                            }
                        },
                )
            return RunEngineRunner(
                engine = engine,
                locations = locations,
                fatigueSignals = fatigueSignals,
                monotonic = monotonic,
                dispatcher = Dispatchers.Default.limitedParallelism(1),
                pressure = barometer.readings(),
                steps = stepCounter.readings(),
                // 013 구현 전에는 워치 값이 없다.
                watch = watch.orElse(null)?.samples(context.runId) ?: emptyFlow(),
                waiter = waiter,
                weather = weatherUpdates.updates(),
                watchStatus =
                    if (context.mode == RunMode.PHONE_WATCH) {
                        watchStatus.orElse(null)?.observe() ?: emptyFlow()
                    } else {
                        emptyFlow()
                    },
            )
        }

        private companion object {
            const val VOICE_WAIT_MS = 3_000L
        }
    }
