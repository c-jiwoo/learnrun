package com.learnrun.feature.interval.di

import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.interval.IntervalSegmentsReader
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.feature.interval.IntervalHeartRateBackfillListener
import com.learnrun.feature.interval.IntervalHeartRateRecalculator
import com.learnrun.feature.interval.RepositoryIntervalHeartRateWriter
import com.learnrun.feature.interval.run.IntervalFinishCards
import com.learnrun.feature.interval.run.IntervalSegmentsTracker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * 007 인터벌 정책을 006 엔진 정책 map에 넣는다. 006 TrackingModule 규칙대로 key는 `RunPolicyKey.INTERVAL.name`이다.
 * 006 `RunSessionController`는 `policy=INTERVAL`인 시작 요청에서 이 정책을 찾는다.
 */
@Module
@InstallIn(SingletonComponent::class)
object IntervalModule {
    @Provides
    @IntoMap
    @StringKey("INTERVAL")
    fun intervalPolicy(): RunPolicy = IntervalPolicy

    /** 008이 구독하는 지금 구간. 앱이 떠 있는 동안 006 snapshot을 따라가므로 앱 수명 scope를 쓴다. */
    @Provides
    @Singleton
    fun intervalSegmentsReader(reader: RunSessionReader): IntervalSegmentsReader =
        IntervalSegmentsTracker(reader, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    /**
     * 013 심박 보충 알림을 받아 구간 심박 비율을 다시 계산한다(T037). 앱이 시작할 때 `install()`한다.
     * 008 신호는 006 엔진이 `onExternalSignal`로 넘기므로 007이 따로 구독하지 않는다.
     */
    @Provides
    @Singleton
    fun intervalHeartRateBackfillListener(
        notifications: HeartRateBackfillNotifications,
        runs: RunRepository,
    ): IntervalHeartRateBackfillListener =
        IntervalHeartRateBackfillListener(
            notifications = notifications,
            recalculator = IntervalHeartRateRecalculator(runs, RepositoryIntervalHeartRateWriter(runs)),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

    /** 종료 제안 카드 닫힘 여부. 패널 기본값과 같은 인스턴스를 내준다. */
    @Provides
    @Singleton
    fun intervalFinishCards(): IntervalFinishCards = IntervalFinishCards.Shared
}
