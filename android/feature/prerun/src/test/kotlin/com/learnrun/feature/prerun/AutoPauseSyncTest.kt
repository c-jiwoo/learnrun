package com.learnrun.feature.prerun

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.settings.AutoPauseSetting
import com.learnrun.feature.prerun.settings.AutoPauseSettingTags
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.StartRun
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * 설정 화면과 시작 화면이 같은 001 프로필 값을 보고, 시작 화면에서 바꾼 값이 이번 시작 요청 `autoPause`에 들어간다(US5-1~3, FR-029~031).
 * 두 화면을 한 화면에 같이 띄워 같은 저장소를 공유하게 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoPauseSyncTest {
    @get:Rule val composeRule = createComposeRule()
    private val ids = SeededIdGenerator(5058)
    private val owner = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-23T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val profiles = Profiles(bundle.profile.copy(defaultRunMode = RunMode.PHONE, defaultPhonePosition = PhonePosition.HAND))
    private val controller = FakeRunSessionController(ids)

    private fun show() {
        val drafts = Drafts()
        val viewModel =
            PreRunViewModel(
                PreRunRoute.stage(),
                ObservePreRunState(FakeTodayRunPlanReader(PreRunPlans.ready(bundle)), profiles = profiles.observe()),
                PreRunDraftSession(owner, PreRunRoute.stage(), drafts, clock, ids),
                StartRun(controller, drafts),
                profiles.observe(),
                flowOf(GpsStatus.READY),
                profileRepository = profiles,
            )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Column {
                    AutoPauseSetting(profiles)
                    PreRunDestination(
                        viewModel,
                        PreRunSlots({ _, selected, _ -> Text("선택 ${selected.kind}") }, { }, { }),
                        {},
                        Modifier,
                    )
                }
            }
        }
        this.viewModel = viewModel
    }

    private lateinit var viewModel: PreRunViewModel

    @Test
    fun `신규 설치는 자동 일시정지가 켜져 있다`() {
        assertTrue(UserProfile.initial(owner).autoPause)
        show()
        composeRule.onNodeWithTag(AutoPauseSettingTags.TOGGLE).assertIsOn()
        composeRule.onNodeWithText("자동 일시정지 켜짐", substring = true).performScrollTo()
    }

    @Test
    fun `설정에서 끄면 시작 화면도 꺼진다`() {
        show()
        composeRule.onNodeWithTag(AutoPauseSettingTags.TOGGLE).performClick()

        composeRule.onNodeWithTag(AutoPauseSettingTags.TOGGLE).assertIsOff()
        composeRule.onNodeWithText("자동 일시정지 꺼짐", substring = true).performScrollTo()
        assertEquals(false, profiles.current.autoPause)
    }

    @Test
    fun `시작 화면에서 켜면 설정도 켜지고 시작 요청 autoPause가 true다`() {
        profiles.current = profiles.current.copy(autoPause = false)
        show()
        composeRule.onNodeWithTag("prerun_mode_summary").performScrollTo().performClick()
        composeRule
            .onNodeWithTag(PreRunTestTags.AUTO_PAUSE)
            .performScrollTo()
            .assertIsOff()
            .performClick()

        composeRule.onNodeWithTag(PreRunTestTags.AUTO_PAUSE).assertIsOn()
        composeRule.onNodeWithTag(AutoPauseSettingTags.TOGGLE).assertIsOn()

        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).performClick()
        composeRule.waitForIdle()

        assertEquals(
            true,
            controller.startRequests
                .single()
                .start.autoPause,
        )
    }

    @Test
    fun `설정 저장 실패를 안내하고 기존 값 유지 후 재시도할 수 있다`() {
        profiles.failure = DomainError.Offline
        show()
        composeRule
            .onNodeWithTag(AutoPauseSettingTags.TOGGLE)
            .performClick()
            .assertIsOn()
            .assertIsEnabled()
        composeRule.onNodeWithTag(AutoPauseSettingTags.ERROR).assertIsDisplayed()
        assertTrue(profiles.current.autoPause)

        profiles.failure = null
        composeRule.onNodeWithTag(AutoPauseSettingTags.TOGGLE).performClick().assertIsOff()
        composeRule.onNodeWithTag(AutoPauseSettingTags.ERROR).assertDoesNotExist()
    }

    @Test
    fun `시작 화면 저장 실패는 오류로 노출되고 기존 값을 유지한다`() {
        profiles.failure = DomainError.Offline
        show()
        composeRule.onNodeWithTag("prerun_mode_summary").performScrollTo().performClick()
        composeRule
            .onNodeWithTag(PreRunTestTags.AUTO_PAUSE)
            .performScrollTo()
            .performClick()
            .assertIsOn()
            .assertIsEnabled()
        composeRule.runOnIdle { assertEquals(DomainError.Offline, viewModel.state.value?.error) }
        assertTrue(profiles.current.autoPause)

        profiles.failure = null
        composeRule
            .onNodeWithTag(PreRunTestTags.AUTO_PAUSE)
            .performScrollTo()
            .performClick()
            .assertIsOff()
        composeRule.runOnIdle { assertEquals(null, viewModel.state.value?.error) }
    }

    @Test
    fun `설정 저장 중 반복 탭은 무시하고 저장 후 다시 켤 수 있다`() {
        val pending = CompletableDeferred<Unit>()
        profiles.pending = pending
        show()
        composeRule
            .onNodeWithTag(AutoPauseSettingTags.TOGGLE)
            .performClick()
            .assertIsNotEnabled()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(false), profiles.requests)
            pending.complete(Unit)
        }
        composeRule
            .onNodeWithTag(AutoPauseSettingTags.TOGGLE)
            .assertIsOff()
            .assertIsEnabled()
            .performClick()
            .assertIsOn()
        composeRule.runOnIdle { assertEquals(listOf(false, true), profiles.requests) }
    }

    @Test
    fun `설정 저장이 끝나도 프로필 관찰이 갱신되기 전에는 토글을 잠근다`() {
        profiles.deferObservation = true
        show()
        composeRule
            .onNodeWithTag(AutoPauseSettingTags.TOGGLE)
            .performClick()
            .assertIsOn()
            .assertIsNotEnabled()
        composeRule.runOnIdle {
            assertEquals(listOf(false), profiles.requests)
            profiles.publishSaved()
        }
        composeRule.onNodeWithTag(AutoPauseSettingTags.TOGGLE).assertIsOff().assertIsEnabled()
    }

    @Test
    fun `시작 화면 저장 중 토글과 출발을 막고 저장된 값으로 출발한다`() {
        show()
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        composeRule.onNodeWithTag("prerun_mode_summary").performScrollTo().performClick()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsEnabled()
        val pending = CompletableDeferred<Unit>()
        profiles.pending = pending
        composeRule
            .onNodeWithTag(PreRunTestTags.AUTO_PAUSE)
            .performScrollTo()
            .performClick()
            .assertIsNotEnabled()
            .performClick()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsNotEnabled()
        composeRule.runOnIdle {
            viewModel.onAutoPause(true)
            viewModel.start()
            assertEquals(listOf(false), profiles.requests)
            assertTrue(controller.startRequests.isEmpty())
            pending.complete(Unit)
        }
        composeRule.onNodeWithTag(PreRunTestTags.AUTO_PAUSE).assertIsOff().assertIsEnabled()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertIsEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals(
                false,
                controller.startRequests
                    .single()
                    .start.autoPause,
            )
        }
    }

    private class Profiles(
        initial: UserProfile,
    ) : ProfileRepository {
        private val state = MutableStateFlow(initial)
        var failure: DomainError? = null
        var pending: CompletableDeferred<Unit>? = null
        val requests = mutableListOf<Boolean>()
        var deferObservation = false
        private var saved: UserProfile? = null

        fun publishSaved() {
            state.value = checkNotNull(saved)
            saved = null
        }

        var current: UserProfile
            get() = state.value
            set(value) {
                state.value = value
            }

        override fun observe(): Flow<UserProfile> = state

        override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
            (patch.autoPause as? Patch.Set)?.let {
                requests += it.value
                pending?.await()
                failure?.let { error -> return DomainResult.Failure(error) }
                val updated = state.value.copy(autoPause = it.value)
                if (deferObservation) {
                    saved = updated
                    return DomainResult.Success(updated)
                }
                state.value = updated
            }
            return DomainResult.Success(state.value)
        }

        override suspend fun reserveChange(input: GoalChangeInput): DomainResult<GoalChangeReservation> = error("not used")

        override suspend fun cancelChange(id: Id): DomainResult<Unit> = error("not used")
    }

    private class Drafts : PreRunDraftRepository {
        private var value: PreRunDraft? = null

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
