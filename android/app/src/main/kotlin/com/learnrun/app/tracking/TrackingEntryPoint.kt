package com.learnrun.app.tracking

import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.feature.fatigue.FatigueSignalFeed
import com.learnrun.feature.tracking.audio.TtsVoiceOutput
import com.learnrun.feature.tracking.di.FatigueSignals
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import java.util.Optional

/**
 * Activity 밖에서 006 추적 그래프를 꺼낼 때 쓴다. 연결 테스트(006 T080)가 005 시작 경로와 008·013 실구현이
 * fake·빈 값 대신 주입됐는지 보고, 서비스 테스트(006 T049)가 계정 DB·세션을 열고 기록을 읽는다.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TrackingEntryPoint {
    fun runSessionController(): RunSessionController

    fun runSessionControllerImpl(): RunSessionControllerImpl

    @FatigueSignals
    fun fatigueSignals(): Optional<SharedFlow<FatigueSignal>>

    fun engineFatigueSignals(): Flow<FatigueSignal>

    fun fatigueSignalFeed(): FatigueSignalFeed

    fun engineWatchLiveData(): Optional<WatchLiveData>

    fun engineWatchStarter(): Optional<WatchMeasurementStarter>

    fun runPolicies(): Map<String, @JvmSuppressWildcards RunPolicy>

    fun runSessionReader(): RunSessionReader

    fun databases(): UserDatabaseProvider

    fun runs(): RunRepository

    fun todayRunPlanReader(): TodayRunPlanReader

    fun tokenStore(): TokenStore

    fun ttsVoiceOutput(): TtsVoiceOutput
}
