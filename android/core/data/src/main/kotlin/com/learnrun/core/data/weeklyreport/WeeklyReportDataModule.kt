package com.learnrun.core.data.weeklyreport

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 018 주간 리포트 저장소 주입 자리. Api·Dao·Repository·읽음 mutation은 US2(T053)에서 여기에 더한다.
 * WeeklyReportApi는 010 FeedbackApi처럼 flavor별 모듈이 내준다.
 */
@Module
@InstallIn(SingletonComponent::class)
object WeeklyReportDataModule
