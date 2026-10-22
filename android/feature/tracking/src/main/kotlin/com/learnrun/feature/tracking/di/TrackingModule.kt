package com.learnrun.feature.tracking.di

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.PhraseRegistry
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.audio.MetronomePlayer
import com.learnrun.feature.tracking.audio.MetronomeSound
import com.learnrun.feature.tracking.audio.TtsVoiceOutput
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.feature.tracking.source.BarometerSource
import com.learnrun.feature.tracking.source.BatteryBroadcastSource
import com.learnrun.feature.tracking.source.StepCounterSource
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.Multibinds
import dagger.multibindings.StringKey
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow
import java.util.Optional
import javax.inject.Qualifier
import javax.inject.Singleton

/** 008이 공개하는 피로 신호 Flow. 008이 `@FatigueSignals SharedFlow<FatigueSignal>`을 provide하면 엔진이 구독한다. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class FatigueSignals

/** 엔진 실행용 coroutine scope. 앱 프로세스와 수명이 같다. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TrackingScope

/**
 * 006 Hilt 바인딩(T021). RunPolicy는 `@IntoMap @StringKey(RunPolicyKey.X.name)`로 등록한다.
 * Dagger map key를 core:domain(순수 Kotlin)에 둘 수 없어 enum 대신 이름 문자열을 key로 쓴다. 003은 "ASSESSMENT", 007은 "INTERVAL".
 */
@Module
@InstallIn(SingletonComponent::class)
object TrackingModule {
    @Provides
    @Singleton
    fun phraseRegistry(): PhraseRegistry = CoachPhraseSources.registry()

    @Provides
    fun ruleConfig(): TrackingRuleConfig = TrackingRuleConfig.DEFAULT

    @Provides
    @Singleton
    @TrackingScope
    fun trackingScope(): CoroutineScope =
        // 엔진 runner가 놓친 예외가 앱을 죽이지 않게 받는다. runner는 입력·저장 예외를 스스로 처리한다.
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                CoroutineExceptionHandler { _, error -> Log.e("LearnRunTracking", "tracking coroutine failed", error) },
        )

    @Provides
    @Singleton
    fun monotonicClock(
        @ApplicationContext context: Context,
    ): MonotonicClock =
        object : MonotonicClock {
            override fun elapsedRealtimeNanos(): Long = android.os.SystemClock.elapsedRealtimeNanos()

            override fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        }

    @Provides
    @Singleton
    fun ttsVoiceOutput(
        @ApplicationContext context: Context,
    ): TtsVoiceOutput = TtsVoiceOutput(context)

    @Provides
    @Singleton
    fun voiceGuidanceQueue(
        phrases: PhraseRegistry,
        output: TtsVoiceOutput,
        clock: Clock,
        monotonic: MonotonicClock,
        holder: ActiveRunSessionHolder,
        config: TrackingRuleConfig,
        settings: VoiceGuidanceSettings,
        @TrackingScope scope: CoroutineScope,
        waiter: RunWaiter,
    ): VoiceGuidanceQueue =
        VoiceGuidanceQueue(
            phrases = phrases,
            output = output,
            clock = clock,
            elapsedMs = { monotonic.elapsedRealtimeNanos() / 1_000_000 },
            scope = scope,
            sessionActive = { holder.snapshot.value != null },
            voiceEnabled = { settings.current },
            awaitVoiceEnabled = { settings.awaitEnabled() },
            ruleVersion = config.version,
            firstKilometer = { holder.snapshot.value?.firstKilometer == true },
            waiter = waiter,
        ).also { it.start() }

    // runner·음성 큐가 기다리는 시간. 운영은 실제 시간이다.
    @Provides
    fun runWaiter(): RunWaiter = RunWaiter.REAL

    // 운영은 시작 날씨만 쓴다. 달리는 중 바람 입력은 015 시뮬레이터만 넣는다.
    @Provides
    fun weatherUpdates(): WeatherUpdates = WeatherUpdates.NONE

    @Provides
    @Singleton
    fun metronomeSound(): MetronomeSound = MetronomePlayer()

    @Provides
    @Singleton
    fun metronomeController(
        sound: MetronomeSound,
        queue: VoiceGuidanceQueue,
        config: TrackingRuleConfig,
        @TrackingScope scope: CoroutineScope,
    ): MetronomeController = MetronomeController(sound, queue.speaking, scope, config)

    @Provides
    @IntoMap
    @StringKey("STAGE")
    fun stagePolicy(): RunPolicy = StageRunPolicy

    /** 008 구현 전에는 빈 Flow다. */
    @Provides
    fun fatigueSignals(
        @FatigueSignals signals: Optional<SharedFlow<FatigueSignal>>,
    ): Flow<FatigueSignal> = signals.orElse(null) ?: emptyFlow()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TrackingBindings {
    @Binds
    abstract fun runSessionReader(holder: ActiveRunSessionHolder): RunSessionReader

    @Binds
    abstract fun voiceGuidance(queue: VoiceGuidanceQueue): VoiceGuidance

    @Binds
    abstract fun runSessionController(impl: RunSessionControllerImpl): RunSessionController

    @Binds
    abstract fun metronomeRequests(controller: MetronomeController): MetronomeRequests

    @Binds
    abstract fun stepReadings(source: StepCounterSource): StepReadings

    @Binds
    abstract fun pressureReadings(source: BarometerSource): PressureReadings

    @Binds
    abstract fun batteryLevels(source: BatteryBroadcastSource): BatteryLevels

    @Multibinds
    abstract fun runPolicies(): Map<String, RunPolicy>

    @BindsOptionalOf
    @FatigueSignals
    abstract fun fatigueSignalFlow(): SharedFlow<FatigueSignal>

    // 013이 WatchLiveData를 provide하면 휴대폰+워치 달리기의 케이던스·심박을 받는다.
    @BindsOptionalOf
    abstract fun watchLiveData(): WatchLiveData
}

/** Hilt map의 이름 key를 정책 종류로 찾는다. */
fun Map<String, RunPolicy>.policyFor(key: RunPolicyKey): RunPolicy? = this[key.name]
