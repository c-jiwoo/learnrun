package com.learnrun.feature.foundation.consent

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.component.LocalScreenCovered
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// S15P31E104-430: 재동의 게이트가 덮는 동안 content에 LocalScreenCovered=true를 넘겨, 아래 홈이 "봤다"를 기록하지 않게 한다(012 FR-025).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReconsentGateCoveredTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private lateinit var consents: InMemoryConsentRepository

    // content가 마지막으로 읽은 LocalScreenCovered 값
    private var covered: Boolean? = null

    @Before
    fun setUp() {
        consents = InMemoryConsentRepository(owner, clock, SeededIdGenerator(5), ConsentKind.entries.associateWith { "v1" })
        runBlocking { consents.record(ConsentKind.AI_FEEDBACK, "v1") }
    }

    private fun setGate(repository: ConsentRepository) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ReconsentGate(userId = owner, consents = repository, sync = NoopSync()) {
                    covered = LocalScreenCovered.current
                }
            }
        }
    }

    @Test
    fun `문구를 확인하는 동안에는 덮인 것으로 넘기고 확인이 끝나 걷히면 false로 넘긴다`() {
        val slow = HeldConsents(consents)
        setGate(slow)

        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_CHECKING).assertExists()
        assertEquals(true, covered)

        slow.release.complete(Unit)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_CHECKING).assertDoesNotExist()
        assertEquals(false, covered)
    }

    @Test
    fun `재동의 화면이 떠 있는 동안에는 덮인 것으로 넘기고 답하면 false로 넘긴다`() {
        consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
        clock.advance(Duration.ofMinutes(1))
        setGate(consents)

        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_SCREEN).assertExists()
        assertEquals(true, covered)

        composeRule.onNodeWithTag(ConsentTestTags.reconsentAgree(ConsentKind.AI_FEEDBACK)).performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ConsentTestTags.RECONSENT_SCREEN).assertDoesNotExist()
        assertEquals(false, covered)
    }
}

// 확인 결과(observeEffective)를 [release] 전까지 내지 않아 확인 중 화면에 머물게 한다.
private class HeldConsents(
    private val delegate: ConsentRepository,
) : ConsentRepository by delegate {
    val release = CompletableDeferred<Unit>()

    override fun observeEffective(): Flow<ConsentState> =
        flow {
            release.await()
            emitAll(delegate.observeEffective())
        }
}

private class NoopSync : SyncCoordinator {
    override fun requestSync(reason: SyncReason) = Unit

    override fun observeStatus(): Flow<SyncStatus> = flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
}
