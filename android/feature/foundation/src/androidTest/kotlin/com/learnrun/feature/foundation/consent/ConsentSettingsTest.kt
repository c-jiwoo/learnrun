package com.learnrun.feature.foundation.consent

import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T121. 설정 "개인정보·동의" 화면과 앱 실행 때 재동의 안내.
@RunWith(AndroidJUnit4::class)
class ConsentSettingsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val sync = NoopSync()
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private lateinit var consents: InMemoryConsentRepository

    @Before
    fun setUp() {
        consents =
            InMemoryConsentRepository(
                owner,
                clock,
                SeededIdGenerator(5),
                ConsentKind.entries.associateWith { "v1" },
            )
        runBlocking { consents.record(ConsentKind.AI_FEEDBACK, "v1") }
    }

    private fun status(kind: ConsentKind): ConsentStatus =
        runBlocking {
            consents
                .observeEffective()
                .first()
                .of(kind)
                .status
        }

    // content를 새로 만들 때마다 늘어난다. 재동의 화면이 NavHost를 걷어 내지 않는지 본다.
    private var contentCreations = 0

    private fun setGate() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ReconsentGate(userId = owner, consents = consents, sync = sync) {
                    remember { contentCreations++ }
                    Text(text = "app", modifier = Modifier.testTag(APP_CONTENT))
                }
            }
        }
    }

    @Test
    fun settingsWithdrawShowsAwaitingSyncThenReconsent() {
        consents.online = false
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ConsentSettingsRoute(consents = consents, sync = sync)
            }
        }

        composeRule.onNodeWithTag(ConsentTestTags.withdraw(ConsentKind.AI_FEEDBACK)).performScrollTo().performClick()
        composeRule.onNodeWithTag(ConsentTestTags.CONFIRM_WITHDRAW).performClick()

        composeRule.onNodeWithTag(ConsentTestTags.awaitingSync(ConsentKind.AI_FEEDBACK)).assertIsDisplayed()
        assertEquals(ConsentStatus.WITHDRAWN, status(ConsentKind.AI_FEEDBACK))
        // 시각이 같으면 id 순서로 최신을 고르므로(ConsentState) 재동의 시각을 뒤로 둔다.
        clock.advance(Duration.ofMinutes(1))

        composeRule.onNodeWithTag(ConsentTestTags.agree(ConsentKind.AI_FEEDBACK)).performScrollTo().performClick()

        composeRule.onNodeWithTag(ConsentTestTags.withdraw(ConsentKind.AI_FEEDBACK)).assertIsDisplayed()
        assertEquals(ConsentStatus.GRANTED, status(ConsentKind.AI_FEEDBACK))
    }

    @Test
    fun settingsAgreesOptionalTraining() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ConsentSettingsRoute(consents = consents, sync = sync)
            }
        }

        composeRule.onNodeWithTag(ConsentTestTags.agree(ConsentKind.TRAINING)).performScrollTo().performClick()

        assertEquals(ConsentStatus.GRANTED, status(ConsentKind.TRAINING))
    }

    @Test
    fun changedTextShowsReconsentOnLaunchAndAgreeOpensApp() {
        consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
        clock.advance(Duration.ofMinutes(1))
        setGate()

        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_SCREEN).assertIsDisplayed()
        composeRule.onNodeWithTag(APP_CONTENT).assertDoesNotExist()

        composeRule.onNodeWithTag(ConsentTestTags.reconsentAgree(ConsentKind.AI_FEEDBACK)).performScrollTo().performClick()

        composeRule.onNodeWithTag(APP_CONTENT).assertIsDisplayed()
        assertEquals(ConsentStatus.GRANTED, status(ConsentKind.AI_FEEDBACK))
        assertEquals(1, contentCreations)
    }

    @Test
    fun droppedStaleConsentAsksAgainOverKeptContent() {
        consents.dropStale(ConsentKind.TRAINING, clock.now())
        setGate()

        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_SCREEN).assertIsDisplayed()
        composeRule.onNodeWithTag(ConsentTestTags.reconsentDecline(ConsentKind.TRAINING)).performScrollTo().performClick()

        composeRule.onNodeWithTag(APP_CONTENT).assertIsDisplayed()
        assertEquals(ConsentStatus.NOT_GRANTED, status(ConsentKind.TRAINING))
        assertEquals(1, contentCreations)
    }

    @Test
    fun declineReconsentStillOpensApp() {
        consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
        setGate()

        composeRule.onNodeWithTag(ConsentTestTags.reconsentDecline(ConsentKind.AI_FEEDBACK)).performScrollTo().performClick()

        composeRule.onNodeWithTag(APP_CONTENT).assertIsDisplayed()
        assertEquals(ConsentStatus.WITHDRAWN, status(ConsentKind.AI_FEEDBACK))
    }

    @Test
    fun unchangedTextOpensAppDirectly() {
        setGate()

        composeRule.onNodeWithTag(APP_CONTENT).assertIsDisplayed()
        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_SCREEN).assertDoesNotExist()
    }

    private companion object {
        const val APP_CONTENT = "app_content"
    }
}

private class NoopSync : SyncCoordinator {
    override fun requestSync(reason: SyncReason) = Unit

    override fun observeStatus(): Flow<SyncStatus> = flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
}
