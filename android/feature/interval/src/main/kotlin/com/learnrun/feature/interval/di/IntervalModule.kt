package com.learnrun.feature.interval.di

import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.tracking.RunPolicy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey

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
}
