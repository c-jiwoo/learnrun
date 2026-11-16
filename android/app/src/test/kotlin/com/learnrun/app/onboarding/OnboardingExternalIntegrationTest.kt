package com.learnrun.app.onboarding

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.R
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.app.navigation.LearnRunRoutes
import com.learnrun.app.navigation.OnboardingGraph
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.engagement.DefaultNotificationSettingsRepository
import com.learnrun.core.data.engagement.EngagementApi
import com.learnrun.core.data.engagement.reminder.ReminderEnvironment
import com.learnrun.core.data.onboarding.OnboardingRepositoryImpl
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.records.WeightRecordRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.engagement.LookbackItem
import com.learnrun.core.domain.engagement.NotificationSettings
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.ReminderLog
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.feature.engagement.onboarding.RunReminderPrompt
import com.learnrun.feature.engagement.onboarding.RunReminderPromptTestTags
import com.learnrun.feature.engagement.onboarding.RunReminderPromptViewModel
import com.learnrun.feature.onboarding.OnboardingRoutes
import com.learnrun.feature.onboarding.reminder.ReminderRoute
import com.learnrun.feature.onboarding.reminder.ReminderStepViewModel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalTime

/** 실제 002·012 저장소와 Room을 앱 알림 slot으로 연결한다. OS 권한·알람·네트워크만 대역이다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class OnboardingExternalIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val user = Id(java.util.UUID.fromString("00000000-0000-0000-0000-000000000286"))
    private lateinit var databases: UserDatabaseProvider
    private lateinit var onboarding: OnboardingRepositoryImpl
    private lateinit var notifications: NotificationSettingsRepository
    private lateinit var nav: NavHostController
    private var saves = 0
    private var permissionRequests = 0
    private var syncRequests = 0
    private var permissionGranted = true

    @Before fun setUp() =
        runBlocking {
            databases =
                UserDatabaseProvider(ApplicationProvider.getApplicationContext()) { context, _ ->
                    Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).allowMainThreadQueries().build()
                }
            databases.open(user)
            val outbox = OutboxWriter(RandomIdGenerator)
            onboarding =
                OnboardingRepositoryImpl(
                    databases,
                    outbox,
                    proxy<OnboardingApi> { error("로컬 단계 저장은 네트워크를 기다리지 않는다") },
                    SystemClock,
                    WeightRecordRepositoryImpl(databases, outbox, SystemClock, RandomIdGenerator),
                )
            listOf(
                OnboardingStepInput.ExperienceAnswer(Experience.PAST),
                OnboardingStepInput.RunAnswer(RunAnswerChoice.FROM_5_TO_10),
                OnboardingStepInput.GoalAnswer(
                    Axis.DURATION,
                    ProfilePatch(axis = Patch.Set(Axis.DURATION), goal = Patch.Set(Goal(Axis.DURATION, durationMs = 1_800_000))),
                    currentWeightKg = null,
                    recommendedAxis = Axis.DURATION,
                ),
                OnboardingStepInput.WeeklyFrequencyAnswer(2, recommended = 2),
            ).forEach { assertTrue(onboarding.saveStep(it) is DomainResult.Success) }
            val repository =
                DefaultNotificationSettingsRepository(
                    databases,
                    proxy<EngagementApi> { error("알림 저장은 네트워크를 기다리지 않는다") },
                    object : ReminderScheduler {
                        override suspend fun reschedule(reason: RescheduleReason) = Unit

                        override suspend fun cancelAll() = Unit
                    },
                    object : ReminderEnvironment {
                        override suspend fun settings(): NotificationSettings? = null

                        override suspend fun deviceId(): Id = user

                        override suspend fun notificationsAllowed() = true

                        override suspend fun hasStage() = false

                        override suspend fun weekProgress(): Pair<Int, Int?> = 0 to null

                        override suspend fun ranOn(date: LocalDate) = false

                        override suspend fun kindOf(date: LocalDate): RunKindOfDay? = null

                        override suspend fun lookback(date: LocalDate): LookbackItem? = null

                        override suspend fun record(log: ReminderLog) = Unit
                    },
                    object : SyncCoordinator {
                        override fun requestSync(reason: SyncReason) {
                            syncRequests++
                        }

                        override fun observeStatus() = emptyFlow<SyncStatus>()
                    },
                    { true },
                )
            notifications =
                object : NotificationSettingsRepository by repository {
                    override suspend fun save(
                        enabled: Boolean,
                        time: LocalTime?,
                        days: Set<Int>,
                    ): DomainResult<Unit> {
                        saves++
                        return repository.save(enabled, time, days)
                    }
                }
        }

    @After fun tearDown() = runBlocking { databases.lock() }

    private fun show() {
        val step = ReminderStepViewModel(onboarding)
        val prompt = RunReminderPromptViewModel(notifications)
        // 012 기본 시간은 오전 7시다(RunReminderPromptTest `제목은 spec 문구이고 처음에는 꺼짐 요일 미선택 오전 7시다`).
        // 기본값과 다른 시간이 그대로 저장되는지 보려고 ViewModel에 19시를 미리 넣는다. 시간 선택 대화상자는 거치지 않는다.
        prompt.setTime(LocalTime.of(19, 0))
        val completed = onboarding.observeCompleted()
        val graph: OnboardingGraph = { _, content, completed ->
            navigation(
                startDestination = OnboardingRoutes.step(com.learnrun.core.domain.onboarding.OnboardingStep.REMINDER),
                route = OnboardingRoutes.GRAPH,
            ) {
                composable(OnboardingRoutes.step(com.learnrun.core.domain.onboarding.OnboardingStep.REMINDER)) {
                    ReminderRoute(step, content, completed)
                }
            }
        }
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    navController = nav,
                    onboardingCompleted = completed,
                    onboardingGraph = graph,
                    onboardingReminder = { done, skip, frame ->
                        RunReminderPrompt(prompt, done, skip, requestNotificationPermission = { result ->
                            permissionRequests++
                            result(permissionGranted)
                        }, frame = frame)
                    },
                )
            }
        }
    }

    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    // 다음·건너뛰기는 002 화면 틀의 내용 끝에 붙는 CTA라 스크롤해서 터치한다(S15P31E104-627).
    // 로그인 상태로 시작하면 온보딩 게이트가 STAGE에서 온보딩으로 보낸다. 앱을 켤 때는 이어 하기라 "온보딩을 마쳐요"를
    // 띄우지 않는다(S15P31E104-591).
    // 건너뛰기 링크 폭이 4px로 잡히는 건 Robolectric 글꼴에 한글 글리프 폭이 거의 0이라서이고(다른 한글 텍스트도 같다), 터치는 중앙을 눌러 상관없다.
    private fun clickCta(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun assertNoGateMessageAtLaunch() {
        compose.onNodeWithText(compose.activity.getString(R.string.onboarding_gate_message)).assertDoesNotExist()
    }

    private fun awaitCompletion() {
        // Room의 IO 작업 뒤 ViewModel이 받는 Android main looper 콜백까지 처리한다.
        compose.waitUntil(timeoutMillis = 10_000) {
            org.robolectric.Shadows
                .shadowOf(android.os.Looper.getMainLooper())
                .idle()
            nav.currentDestination?.route == LearnRunRoutes.PERMISSION
        }
    }

    @Test fun `알림을 켜고 매일을 골라 다음을 누르면 ViewModel 시간 그대로 실제 저장소에 한 번 쓰고 온보딩을 마친다`() {
        // 범위는 실제 저장과 002 완료 연결이다. 시간은 show()에서 ViewModel에 19시로 넣었고 시간 선택 UI는 거치지 않는다.
        // 012 기본 시간(오전 7시)은 feature/engagement RunReminderPromptTest가 본다.
        permissionGranted = false
        show()
        click(RunReminderPromptTestTags.TOGGLE)
        click(RunReminderPromptTestTags.EVERY_DAY)
        clickCta(RunReminderPromptTestTags.NEXT)
        awaitCompletion()
        runBlocking {
            val profile = databases.require().userProfileDao().get(user.toString())!!
            assertEquals(LocalTime.of(19, 0), profile.notificationTime)
            assertEquals((1..7).toSet(), profile.notificationDays)
            assertTrue(
                databases
                    .require()
                    .notificationSettingsDao()
                    .get(user.toString())!!
                    .enabled,
            )
            assertEquals(ReminderOutcome.ENABLED, onboarding.observe().first().reminderOutcome)
            assertTrue(onboarding.observeCompleted().first())
        }
        assertEquals(1, saves)
        assertEquals(1, syncRequests)
        assertEquals(1, permissionRequests)
        assertEquals(LearnRunRoutes.PERMISSION, nav.currentDestination?.route)
    }

    @Test fun `건너뛰기는 알림 저장과 권한 요청 없이 완료한다`() {
        show()
        // 앱을 켤 때 온보딩으로 돌려도 안내 스낵바 없이 바로 건너뛰기를 누를 수 있다(S15P31E104-591).
        assertNoGateMessageAtLaunch()
        // 012 알림 안내도 질문 1~4와 같은 002 화면 틀(진행 막대)에 들어간다(S15P31E104-627).
        compose.onNodeWithText("질문 5 / 5").assertExists()
        clickCta(RunReminderPromptTestTags.SKIP)
        awaitCompletion()
        runBlocking {
            assertNull(databases.require().notificationSettingsDao().get(user.toString()))
            assertNull(
                databases
                    .require()
                    .userProfileDao()
                    .get(user.toString())!!
                    .notificationTime,
            )
            assertEquals(ReminderOutcome.SKIPPED, onboarding.observe().first().reminderOutcome)
            assertTrue(onboarding.observeCompleted().first())
        }
        assertEquals(0, saves)
        assertEquals(0, syncRequests)
        assertEquals(0, permissionRequests)
        assertEquals(LearnRunRoutes.PERMISSION, nav.currentDestination?.route)
    }

    @Test fun `요일이 없으면 저장하지 않고 알림 단계에 머문다`() {
        show()
        click(RunReminderPromptTestTags.TOGGLE)
        clickCta(RunReminderPromptTestTags.NEXT)
        compose.waitForIdle()
        assertEquals(0, saves)
        runBlocking { assertFalse(onboarding.observeCompleted().first()) }
    }

    private inline fun <reified T> proxy(crossinline result: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> result(method.name) } as T
}
