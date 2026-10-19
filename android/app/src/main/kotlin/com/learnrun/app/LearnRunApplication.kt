package com.learnrun.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

// SyncWorker(core:data)를 Hilt로 만들려고 WorkManager 기본 초기화를 끄고(매니페스트) 이 설정을 쓴다.
@HiltAndroidApp
class LearnRunApplication :
    Application(),
    Configuration.Provider {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
