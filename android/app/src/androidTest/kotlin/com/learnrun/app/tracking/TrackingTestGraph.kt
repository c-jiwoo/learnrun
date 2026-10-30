package com.learnrun.app.tracking

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.provider.Settings
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.learnrun.app.MainActivity
import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentStartMapper
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import com.learnrun.core.simulator.inputs.SimulatedInputs
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.feature.prerun.usecase.PreRunStartRequestFactory
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * 실제 앱 Hilt 그래프로 006 달리기를 띄우는 androidTest 준비(T049·T080).
 * 계정 DB는 로그인 대신 [owner]로 직접 열고 004 스테이지 상태를 넣는다. 위치·배터리는 debug 빌드의 015 입력 전환 지점에
 * [location]·[battery]를 설치해 넣고, 시계·대기는 실제 시간을 쓴다. 서비스·엔진·Room·알림은 앱 그대로다.
 */
class TrackingTestGraph(
    private val owner: Id,
) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val graph: TrackingEntryPoint = EntryPointAccessors.fromApplication(context, TrackingEntryPoint::class.java)
    val location = FakeLocationUpdates()
    val battery = MutableStateFlow(80)
    val monotonic =
        object : MonotonicClock {
            override fun elapsedRealtimeNanos(): Long = android.os.SystemClock.elapsedRealtimeNanos()

            // 앱 AndroidMonotonicClock과 같은 값이어야 프로세스를 다시 띄운 복구가 같은 boot의 elapsedRealtime으로 공백을 잰다.
            override fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        }
    lateinit var profile: UserProfile
        private set

    private var mockGps = false
    private var shown: Activity? = null

    /**
     * 권한을 주고 계정 DB를 새로 열어 스테이지 상태를 넣는다. [simulated]면 가상 위치·배터리를 설치하고,
     * 아니면 실제 FusedLocation·배터리 브로드캐스트를 쓴다. 이때 위치는 [startMockGps]로 GPS test provider에 넣는다.
     * 런타임 권한은 회수하면 프로세스가 죽어서 [motionPermission]이 false면 동작 권한을 주지 않을 뿐이다.
     */
    suspend fun open(
        simulated: Boolean = true,
        motionPermission: Boolean = true,
    ) {
        grantRunPermissions(motionPermission)
        warmUpTts()
        context.deleteDatabase(UserDatabaseProvider.fileName(owner))
        graph.databases().openNow(owner)
        seedStage()
        SwitchableTrackingInputs.clear()
        if (simulated) SwitchableTrackingInputs.install(inputs())
    }

    // 앱은 MainActivity가 뜰 때 TTS를 만들어 둔다. 테스트는 시작 직전에 처음 만들어 첫 안내가 초기화를 기다리다 만료되므로 미리 준비시킨다.
    private suspend fun warmUpTts() {
        withTimeoutOrNull(20_000) { graph.ttsVoiceOutput().speak(" ") {} }
    }

    /**
     * 실제 시작처럼 앱 화면을 띄운다. 시작 버튼을 누를 때 앱은 최상단이라 첫 안내의 오디오 포커스를 받는다(Android 15 포커스 제한).
     * 로그인 세션이 없으면 MainActivity가 계정 DB를 잠그므로 같은 계정 토큰을 넣는다. [hideApp]으로 되돌린다.
     */
    fun showApp(): Activity {
        graph.tokenStore().save(StoredTokens("test-access", "test-refresh", owner, null))
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return InstrumentationRegistry.getInstrumentation().startActivitySync(intent).also { shown = it }
    }

    /** 떠 있는 Activity를 모두 닫고 내려갈 때까지 기다린 뒤 토큰을 지운다. */
    suspend fun hideApp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val open = listOf(Stage.PRE_ON_CREATE, Stage.CREATED, Stage.STARTED, Stage.RESUMED, Stage.PAUSED, Stage.STOPPED)
        var activities: List<Activity> = emptyList()
        instrumentation.runOnMainSync {
            activities = open.flatMap { monitor.getActivitiesInStage(it) }
            activities.forEach(Activity::finish)
        }
        withTimeoutOrNull(10_000) {
            while (true) {
                var alive = false
                instrumentation.runOnMainSync { alive = activities.any { monitor.getLifecycleStageOf(it) != Stage.DESTROYED } }
                if (!alive) break
                delay(100)
            }
        }
        shown = null
        graph.tokenStore().clear()
    }

    /** 프로세스가 죽은 뒤 다시 뜬 테스트가 같은 계정 DB를 지우지 않고 연다. [simulated]면 가상 입력도 다시 설치한다. */
    suspend fun reopen(simulated: Boolean = true) {
        graph.databases().openNow(owner)
        SwitchableTrackingInputs.clear()
        if (simulated) SwitchableTrackingInputs.install(inputs())
    }

    /** 남은 run을 닫고 입력을 실제로 되돌린 뒤 계정 DB를 지운다. */
    suspend fun close() {
        graph.runSessionController().finish(com.learnrun.core.domain.tracking.FinishReason.USER)
        withTimeoutOrNull(10_000) { graph.runSessionReader().snapshot.first { it == null } }
        SwitchableTrackingInputs.clear()
        if (mockGps) stopMockGps()
        hideApp()
        graph.databases().delete(owner)
    }

    /** 003 측정 시작 요청. [safetyLimitMs]로 안전 상한을 줄여 debug 1분처럼 쓴다. */
    fun assessmentStartRequest(safetyLimitMs: Long): RunStartRequest {
        val plan =
            when (val created = AssessmentPlanFactory.create(profile, null)) {
                is DomainResult.Success -> created.value.copy(safetyLimitMs = safetyLimitMs)
                is DomainResult.Failure -> error("측정 계획을 만들지 못했다: ${created.error}")
            }
        return when (val start = AssessmentStartMapper.toStartRequest(plan, RunMode.PHONE, PhonePosition.HAND, autoPause = true)) {
            is DomainResult.Success -> RunStartRequest(start.value)
            is DomainResult.Failure -> error("측정 시작 요청을 만들지 못했다: ${start.error}")
        }
    }

    suspend fun start(request: RunStartRequest): RunId =
        when (val started = graph.runSessionController().start(request)) {
            is DomainResult.Success -> started.value
            is DomainResult.Failure -> error("시작 실패: ${started.error}")
        }

    /** 서울시청에서 동쪽으로 [index]초 동안 [speedMps]로 달린 위치. 정확도 5m. */
    fun movingFix(
        index: Int,
        speedMps: Double = 3.0,
    ): LocationFix =
        FakeLocationUpdates
            .fix(
                5.0,
                monotonic.elapsedRealtimeNanos(),
                longitude =
                    FakeLocationUpdates.DEFAULT_LONGITUDE + index * speedMps * DEG_PER_METER_EAST,
            ).copy(speedMps = speedMps)

    /** 앱 프로세스에 위치 모의 권한을 주고 GPS test provider를 켠다. FusedLocation이 이 위치를 받는다. */
    fun startMockGps() {
        shell("appops set ${context.packageName} android:mock_location allow")
        val manager = context.getSystemService(LocationManager::class.java)
        runCatching { manager.removeTestProvider(LocationManager.GPS_PROVIDER) }
        manager.addTestProvider(
            LocationManager.GPS_PROVIDER,
            false,
            false,
            false,
            false,
            true,
            true,
            true,
            Criteria.POWER_HIGH,
            Criteria.ACCURACY_FINE,
        )
        manager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
        mockGps = true
    }

    fun pushMockGps(fix: LocationFix) {
        val location =
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = fix.latitude
                longitude = fix.longitude
                accuracy = fix.accuracyMeters.toFloat()
                fix.speedMps?.let { speed = it.toFloat() }
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            }
        context.getSystemService(LocationManager::class.java).setTestProviderLocation(LocationManager.GPS_PROVIDER, location)
    }

    private fun stopMockGps() {
        runCatching { context.getSystemService(LocationManager::class.java).removeTestProvider(LocationManager.GPS_PROVIDER) }
        shell("appops set ${context.packageName} android:mock_location default")
        mockGps = false
    }

    /** 005 준비 화면과 같은 경로로 시작 요청을 만든다. 오늘 계획은 실제 004 reader가 계정 DB에서 읽은 값이다. */
    suspend fun stageStartRequest(): RunStartRequest {
        val plan = withTimeout(10_000) { graph.todayRunPlanReader().observe().first() }
        val now = SystemClock.now()
        val draft =
            PreRunDraft(
                profile.userId,
                Id(java.util.UUID.randomUUID()),
                PreRunMode.STAGE,
                null,
                null,
                null,
                false,
                emptySet<PainArea>(),
                2,
                now,
                null,
                null,
                null,
                null,
                null,
                now,
                now,
            )
        val state =
            PreRunState(
                screenMode = PreRunScreenMode.STAGE,
                todayPlan = plan,
                selection = RunSelection(RunSlotKind.MAINTENANCE),
                gps = GpsStatus.READY,
            )
        return when (val request = PreRunStartRequestFactory().create(draft, state, profile)) {
            is DomainResult.Success -> request.value
            is DomainResult.Failure -> error("005 시작 요청을 만들지 못했다: ${request.error}")
        }
    }

    suspend fun startStageRun(): RunId = start(stageStartRequest())

    /** 위치 요청이 등록될 때까지 기다린다. 구독 전 fix는 버려진다. */
    suspend fun awaitLocationSubscriber() {
        withTimeout(10_000) { location.fixSubscribers.first { it > 0 } }
    }

    suspend fun awaitSnapshot(predicate: (com.learnrun.core.domain.tracking.RunSessionSnapshot) -> Boolean) =
        withTimeout(20_000) { graph.runSessionReader().snapshot.first { it != null && predicate(it) }!! }

    suspend fun saved(runId: RunId) = graph.runs().observe(runId).firstOrNull()

    fun shell(command: String): String =
        InstrumentationRegistry
            .getInstrumentation()
            .uiAutomation
            .executeShellCommand(command)
            .let { fd ->
                android.os.ParcelFileDescriptor
                    .AutoCloseInputStream(fd)
                    .bufferedReader()
                    .use { it.readText() }
            }

    // 테스트 프로세스는 화면 없이 뜨므로 위치 FGS를 백그라운드에서 시작할 수 있게 절전 예외에 넣는다.
    private fun grantRunPermissions(motion: Boolean) {
        val pkg = context.packageName
        listOfNotNull(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.ACTIVITY_RECOGNITION".takeIf { motion },
        ).forEach { shell("pm grant $pkg $it") }
        shell("cmd deviceidle whitelist +$pkg")
    }

    private suspend fun seedStage() {
        val clock = FixedClock(Instant.now(), ZoneId.systemDefault())
        val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
        profile = bundle.profile.copy(defaultPhonePosition = PhonePosition.HAND)
        val db = graph.databases().require()
        db.withTransaction {
            db.userProfileDao().upsert(profile.toEntity(null, null))
            db.stageDao().upsertMeasurements(bundle.measurements.map { it.toEntity() })
            bundle.stageLadders.forEach {
                db.stageLadderDao().insert(
                    it
                        .copy(
                            appliedProfileGoal =
                                AppliedProfileGoal.from(
                                    requireNotNull(profile.axis),
                                    profile.goal,
                                    profile.targetDistanceMeters,
                                ),
                        ).toEntity(),
                )
            }
            bundle.weeklyRunGuides.forEach { db.weeklyRunGuideDao().merge(it.toEntity()) }
            db.stageDao().upsertStage(requireNotNull(bundle.stageState).toEntity())
            db.onboardingProgressDao().upsert(
                OnboardingProgress
                    .start(owner, clock.now())
                    .copy(lastSavedStep = OnboardingStep.COMPLETED, completedAt = clock.now())
                    .toEntity(null),
            )
        }
    }

    /**
     * 가상 위치·배터리 입력 묶음. 시계·대기는 기본이 실제 시간이고, 007 T040처럼 015 [com.learnrun.core.simulator.time.VirtualTimeline]의
     * 시계·대기를 넘기면 26분 달리기를 실제로 기다리지 않고 돌릴 수 있다.
     */
    fun inputs(
        clock: Clock = SystemClock,
        monotonic: MonotonicClock = this.monotonic,
        waiter: RunWaiter = RunWaiter.REAL,
    ): SimulatedInputs =
        SimulatedInputs(
            location = location,
            monotonic = monotonic,
            clock = clock,
            waiter = waiter,
            steps =
                object : StepReadings {
                    override val available = false

                    override fun readings(): Flow<StepReading> = emptyFlow()
                },
            pressure =
                object : PressureReadings {
                    override val available = false

                    override fun readings(): Flow<PressureAltitude> = emptyFlow()
                },
            battery =
                object : BatteryLevels {
                    override fun levels(): Flow<Int> = battery
                },
            weather = WeatherUpdates.NONE,
            watch =
                object : WatchLiveData {
                    override fun samples(runId: RunId): Flow<WatchLiveSample> = emptyFlow()
                },
        )

    private companion object {
        // 위도 37.5665에서 경도 1도는 약 88.2km다.
        const val DEG_PER_METER_EAST = 1.0 / 88_200.0
    }
}
