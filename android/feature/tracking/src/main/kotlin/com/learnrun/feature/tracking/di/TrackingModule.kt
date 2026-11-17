package com.learnrun.feature.tracking.di

import android.content.Context
import android.util.Log
import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.PhraseRegistry
import com.learnrun.core.domain.report.UploadHoldRepository
import com.learnrun.core.domain.tracking.LiveRouteReader
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.audio.MetronomePlayer
import com.learnrun.feature.tracking.audio.MetronomeSound
import com.learnrun.feature.tracking.audio.TtsVoiceOutput
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunHaptics
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import com.learnrun.feature.tracking.engine.VibratorRunHaptics
import com.learnrun.feature.tracking.settings.GoalAutoFinishPreference
import com.learnrun.feature.tracking.settings.GoalAutoFinishSettings
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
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
 * Dagger map key를 core:domain(순수 Kotlin)에 둘 수 없어 enum 대신 이름 문자열을 key로 쓴다. 003은 "ASSESSMENT".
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

    @Provides
    @Singleton
    fun runHaptics(
        @ApplicationContext context: Context,
    ): RunHaptics = VibratorRunHaptics(context)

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

    // 017 달리기 화면 지도. RunSessionReader와 같은 holder 인스턴스다.
    @Binds
    abstract fun liveRouteReader(holder: ActiveRunSessionHolder): LiveRouteReader

    @Binds
    abstract fun voiceGuidance(queue: VoiceGuidanceQueue): VoiceGuidance

    @Binds
    abstract fun runSessionController(impl: RunSessionControllerImpl): RunSessionController

    @Binds
    abstract fun goalAutoFinishPreference(settings: GoalAutoFinishSettings): GoalAutoFinishPreference

    @Binds
    abstract fun metronomeRequests(controller: MetronomeController): MetronomeRequests

    @Multibinds
    abstract fun runPolicies(): Map<String, RunPolicy>

    @BindsOptionalOf
    @FatigueSignals
    abstract fun fatigueSignalFlow(): SharedFlow<FatigueSignal>

    // 013이 WatchLiveData를 provide하면 휴대폰+워치 달리기의 케이던스·심박을 받는다.
    // 바인딩은 app의 빌드 타입별 WatchLiveDataModule에 있다. debug는 015 시뮬레이터 전환형으로 013 구현을 감싼다.
    @BindsOptionalOf
    abstract fun watchLiveData(): WatchLiveData

    @BindsOptionalOf
    abstract fun watchStatusProvider(): WatchStatusProvider

    // 009 core/data가 provide한다. 워밍업 3분 미만 기록을 종료 직후 지울 때 쓴다(FR-006, 2026-11-06).
    @BindsOptionalOf
    abstract fun uploadHoldRepository(): UploadHoldRepository

    // 013이 provide하면 휴대폰+워치 기록을 만들기 전에 워치 시작을 확인한다(013 FR-012).
    @BindsOptionalOf
    abstract fun watchMeasurementStarter(): WatchMeasurementStarter
}

/** Hilt map의 이름 key를 정책 종류로 찾는다. */
fun Map<String, RunPolicy>.policyFor(key: RunPolicyKey): RunPolicy? = this[key.name]
