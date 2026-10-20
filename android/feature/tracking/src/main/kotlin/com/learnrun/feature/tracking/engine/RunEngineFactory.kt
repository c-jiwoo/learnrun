package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.source.BarometerSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
        private val barometer: BarometerSource,
        private val fatigueSignals: Flow<@JvmSuppressWildcards FatigueSignal>,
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
                    policyInput = policyInput,
                    config = config,
                    clock = clock,
                    monotonic = monotonic,
                    store = store,
                    voice = voice,
                    drainVoiceLogs = voice::drainVoiceLogs,
                    holder = holder,
                    awaitVoiceStarted = { voice.awaitStarted(VOICE_WAIT_MS) },
                )
            return RunEngineRunner(
                engine = engine,
                locations = locations,
                fatigueSignals = fatigueSignals,
                monotonic = monotonic,
                dispatcher = Dispatchers.Default.limitedParallelism(1),
                pressure = barometer.readings(),
            )
        }

        private companion object {
            const val VOICE_WAIT_MS = 3_000L
        }
    }
