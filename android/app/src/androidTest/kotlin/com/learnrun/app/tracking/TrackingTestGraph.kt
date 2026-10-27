package com.learnrun.app.tracking

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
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

            override fun bootCount(): Int = 0
        }
    lateinit var profile: UserProfile
        private set

    /** 권한을 주고 계정 DB를 새로 열어 스테이지 상태를 넣은 뒤 가상 위치를 설치한다. */
    suspend fun open() {
        grantRunPermissions()
        context.deleteDatabase(UserDatabaseProvider.fileName(owner))
        graph.databases().openNow(owner)
        seedStage()
        SwitchableTrackingInputs.clear()
        SwitchableTrackingInputs.install(inputs())
    }

    /** 남은 run을 닫고 입력을 실제로 되돌린 뒤 계정 DB를 지운다. */
    suspend fun close() {
        graph.runSessionController().finish(com.learnrun.core.domain.tracking.FinishReason.USER)
        withTimeoutOrNull(10_000) { graph.runSessionReader().snapshot.first { it == null } }
        SwitchableTrackingInputs.clear()
        graph.databases().delete(owner)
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

    suspend fun startStageRun(): RunId =
        when (val started = graph.runSessionController().start(stageStartRequest())) {
            is DomainResult.Success -> started.value
            is DomainResult.Failure -> error("시작 실패: ${started.error}")
        }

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
    private fun grantRunPermissions() {
        val pkg = context.packageName
        listOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.ACTIVITY_RECOGNITION",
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

    private fun inputs(): SimulatedInputs =
        SimulatedInputs(
            location = location,
            monotonic = monotonic,
            clock = SystemClock,
            waiter = RunWaiter.REAL,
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
}
