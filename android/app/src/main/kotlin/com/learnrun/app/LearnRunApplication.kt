package com.learnrun.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.learnrun.app.watch.AppOpenTracker
import com.learnrun.app.watch.HealthConnectStartupSync
import com.learnrun.app.watch.WatchBackfillStartup
import com.learnrun.core.data.assessment.PendingProposalRefresher
import com.learnrun.core.data.auth.ForegroundActivityTracker
import com.learnrun.core.data.engagement.EngagementStartup
import com.learnrun.core.data.friends.FriendNotificationPublisher
import com.learnrun.core.data.friends.push.PushTokenRegistrar
import com.learnrun.core.data.records.RunCompletedSubscriber
import com.learnrun.core.data.report.PendingReportStartup
import com.learnrun.core.data.report.RecordCardImageStartup
import com.learnrun.core.data.report.UploadHoldStartup
import com.learnrun.core.data.stage.JourneyGoalProfileReconciler
import com.learnrun.core.data.stage.JudgementApplier
import com.learnrun.core.data.sync.ConnectivitySyncTrigger
import com.learnrun.core.data.sync.OutboxSyncTrigger
import com.learnrun.core.data.watch.GmsWatchMessageChannel
import com.learnrun.core.data.watch.WatchAccountDeletionCoordinator
import com.learnrun.core.data.watch.WatchAccountStateSender
import com.learnrun.core.data.watch.WatchAvailabilityObserver
import com.learnrun.core.data.watch.WatchRecordImporter
import com.learnrun.core.data.watch.WatchRetryCollector
import com.learnrun.core.map.KakaoMapInitializer
import com.learnrun.feature.fatigue.FatigueSession
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    // 온보딩·프로필·체중·stage 등 outbox에 쓴 로컬 변경을 다음 앱 실행까지 미루지 않고 보낸다(001 T188).
    @Inject
    lateinit var outboxSyncTrigger: OutboxSyncTrigger

    // 003: 첫 여정을 시작하기 전에 축·목표가 바뀌면 같은 측정값으로 제안을 다시 만든다(FR-002).
    @Inject
    lateinit var pendingProposalRefresher: PendingProposalRefresher

    // 002 T187: 2026-11-09 이전에 만든 늘리기·줄이기 여정의 목표를 비어 있는 프로필 최종 목표로 한 번 맞춘다.
    @Inject
    lateinit var journeyGoalProfileReconciler: JourneyGoalProfileReconciler

    @Inject
    lateinit var judgementApplier: JudgementApplier

    // 009: 지난 프로세스에서 답하지 못한 짧은 기록의 전송 보류를 계정 DB가 열리면 풀고 보낸다(FR-006).
    @Inject
    lateinit var uploadHoldStartup: UploadHoldStartup

    // 009: 결과 화면이 닫히기 전에 프로세스가 죽어 끊긴 종료 처리(report 없는 종료 run)를 계정 DB가 열리면 마무리한다.
    @Inject
    lateinit var pendingReportStartup: PendingReportStartup

    // 009: 지워진 기록의 카드 이미지와 공유용 복사본을 계정 DB가 열리면 정리한다.
    @Inject
    lateinit var recordCardImageStartup: RecordCardImageStartup

    // 008: 달리기가 시작되면 피로 판정·코칭 세션을 연다.
    @Inject
    lateinit var fatigueSession: FatigueSession

    // 012: 앱이 꺼져 있던 동안 끝난 주를 계정 DB가 열리면 판정한다(FR-012).
    @Inject
    lateinit var engagementStartup: EngagementStartup

    @Inject
    lateinit var runCompletedSubscriber: RunCompletedSubscriber

    @Inject
    lateinit var heartRateBackfillListener: com.learnrun.feature.fatigue.HeartRateBackfillListener

    // 013: 앱이 화면에 나올 때마다 체중 가져오기와 심박 보충을 다시 건다(FR-018·FR-027).
    @Inject
    lateinit var appOpenTracker: AppOpenTracker

    // 013: 앱을 열 때 Health Connect 체중을 011 추이와 프로필로 넘긴다(US4).
    @Inject
    lateinit var healthConnectStartupSync: HealthConnectStartupSync

    // 013: 워치 기록이 끝나면 심박 공백을 Health Connect로 채우고, 10분 뒤와 다음 앱 실행에 다시 본다.
    @Inject
    lateinit var watchBackfillStartup: WatchBackfillStartup

    // 013: 워치가 끊긴 동안 보관했다 다시 보낸 심박을 받아 ACK하고 종료 기록에 넣는다.
    @Inject
    lateinit var watchRetryCollector: WatchRetryCollector

    // 013: 워치에서 넘어온 "워치만" 기록을 같은 runId로 저장하고 ACK한다(US6).
    @Inject
    lateinit var watchRecordImporter: WatchRecordImporter

    // S15P31E104-415: 계정이 바뀌면 워치가 다른 계정의 준비값을 지우게 한다.
    @Inject
    lateinit var watchAccountStateSender: WatchAccountStateSender

    @Inject
    lateinit var watchMessageChannel: GmsWatchMessageChannel

    // 013: 연결 의도가 있는 동안 화면 없이도 워치 상태 변화를 받고, 측정 중에는 폴링한다(US5).
    @Inject
    lateinit var watchAvailabilityObserver: WatchAvailabilityObserver

    // 013: 계정 삭제 뒤 워치 보관값 삭제 요청을 ACK까지 재전송한다(Polish T047).
    @Inject
    lateinit var watchAccountDeletionCoordinator: WatchAccountDeletionCoordinator

    // 014: 친구 알림 채널은 앱 시작 때 만든다(fcm-messages.md "앱 수신 처리").
    @Inject
    lateinit var friendNotifications: FriendNotificationPublisher

    // 014: 로그인 직후·앱 시작 때 FCM token을 등록하고 로그아웃하면 지운다. Firebase가 없으면 아무것도 하지 않는다(T075).
    @Inject
    lateinit var pushTokenRegistrar: PushTokenRegistrar

    override fun onCreate() {
        super.onCreate()
        runCompletedSubscriber.install()
        activityTracker.install(this)
        connectivitySyncTrigger.install()
        outboxSyncTrigger.install()
        pendingProposalRefresher.install()
        journeyGoalProfileReconciler.install()
        judgementApplier.install()
        uploadHoldStartup.install()
        pendingReportStartup.install()
        recordCardImageStartup.install()
        fatigueSession.install()
        engagementStartup.install()
        heartRateBackfillListener.install()
        appOpenTracker.install(this)
        healthConnectStartupSync.install()
        watchBackfillStartup.install()
        watchRetryCollector.install()
        watchRecordImporter.install(watchMessageChannel, watchMessageChannel, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        watchAccountStateSender.install(CoroutineScope(SupervisorJob() + Dispatchers.Default))
        watchAvailabilityObserver.install()
        watchAccountDeletionCoordinator.install()
        friendNotifications.ensureChannel()
        pushTokenRegistrar.install(CoroutineScope(SupervisorJob() + Dispatchers.IO))
        // 009·017: 카카오맵 플래그가 켜져 있고 앱 키가 있을 때만 SDK를 초기화한다. release는 플래그가 false로 고정이다(research 5절).
        KakaoMapInitializer.initialize(this)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
