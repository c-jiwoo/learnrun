package com.learnrun.core.data.weeklyreport.di

import com.learnrun.core.data.weeklyreport.FakeWeeklyReportApi
import com.learnrun.core.data.weeklyreport.WeeklyReportApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeWeeklyReportApi를 쓴다. debug 메뉴·테스트가 시나리오를 바꿀 수 있게 같은 인스턴스를 그대로 노출한다. */
@Module
@InstallIn(SingletonComponent::class)
object WeeklyReportApiModule {
    @Provides
    @Singleton
    fun fakeWeeklyReportApi(clock: Clock): FakeWeeklyReportApi = FakeWeeklyReportApi(clock)

    @Provides
    @Singleton
    fun weeklyReportApi(fake: FakeWeeklyReportApi): WeeklyReportApi = fake
}
