package com.learnrun.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.learnrun.core.data.auth.ForegroundActivityTracker
import com.learnrun.core.data.sync.ConnectivitySyncTrigger
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

// SyncWorker(core:data)를 Hilt로 만들려고 WorkManager 기본 초기화를 끄고(매니페스트) 이 설정을 쓴다.
@HiltAndroidApp
class LearnRunApplication :
    Application(),
    Configuration.Provider {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    // Credential Manager 계정 선택을 지금 보이는 Activity 위에 띄운다(server flavor).
    @Inject
    lateinit var activityTracker: ForegroundActivityTracker

    // 연결이 돌아오면 네트워크 오류 backoff를 기다리지 않고 바로 보낸다(SC-006).
    @Inject
    lateinit var connectivitySyncTrigger: ConnectivitySyncTrigger

    override fun onCreate() {
        super.onCreate()
        activityTracker.install(this)
        connectivitySyncTrigger.install()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
