package com.learnrun.feature.foundation.consent

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// T121과 같은 흐름을 ViewModel 단위로 확인한다(기기 테스트는 이 환경에서 못 돌린다).
@OptIn(ExperimentalCoroutinesApi::class)
class ConsentViewModelTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val sync = RecordingSync()
    private lateinit var consents: InMemoryConsentRepository

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        consents = InMemoryConsentRepository(owner, clock, SeededIdGenerator(3), ConsentKind.entries.associateWith { "v1" })
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun ConsentSettingsViewModel.item(kind: ConsentKind) = state.value.items.single { it.kind == kind }

    @Test
    fun `설정은 항목별 상태를 보여 주고 offline 철회는 바로 철회·동기화 대기로 바뀐다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.online = false
            val vm = ConsentSettingsViewModel(consents, sync)

            assertEquals(
                listOf(ConsentKind.AI_FEEDBACK, ConsentKind.TRAINING),
                vm.state.value.items
                    .map { it.kind },
            )
            assertEquals(ConsentStatus.GRANTED, vm.item(ConsentKind.AI_FEEDBACK).status)
            assertTrue(vm.item(ConsentKind.AI_FEEDBACK).canWithdraw)
            assertEquals(ConsentStatus.NOT_GRANTED, vm.item(ConsentKind.TRAINING).status)
            assertTrue(vm.item(ConsentKind.TRAINING).canAgree)

            vm.withdraw(ConsentKind.AI_FEEDBACK)

            val ai = vm.item(ConsentKind.AI_FEEDBACK)
            assertEquals(ConsentStatus.WITHDRAWN, ai.status)
            assertTrue(ai.awaitingSync)
            assertFalse(ai.canWithdraw)
            assertTrue(ai.canAgree)
            assertNull(consents.snapshotAtStart().aiConsentId)
            assertTrue(SyncReason.LOCAL_CHANGE in sync.requests)
        }

    @Test
    fun `철회한 항목에 다시 동의하면 새 동의로 기록한다`() =
        runTest {
            val first = consents.record(ConsentKind.AI_FEEDBACK, "v1")
            val vm = ConsentSettingsViewModel(consents, sync)
            vm.withdraw(ConsentKind.AI_FEEDBACK)
            clock.advance(Duration.ofMinutes(1))

            vm.agree(ConsentKind.AI_FEEDBACK)

            val ai = vm.item(ConsentKind.AI_FEEDBACK)
            assertEquals(ConsentStatus.GRANTED, ai.status)
            assertNotEquals(first.getOrNull()!!.id, ai.consentId)
            assertEquals(2, consents.records().size)
        }

    @Test
    fun `문구가 바뀐 항목은 설정에서도 새 문구로 다시 동의할 수 있다`() =
        runTest {
            consents.record(ConsentKind.TRAINING, "v1")
            consents.publishVersion(ConsentKind.TRAINING, "v2")
            val vm = ConsentSettingsViewModel(consents, sync)

            assertEquals(ConsentStatus.RECONSENT_REQUIRED, vm.item(ConsentKind.TRAINING).status)
            assertTrue(vm.item(ConsentKind.TRAINING).canAgree)
            // 시각이 같으면 id 순서로 최신을 고르므로(ConsentState) 동의 시각을 뒤로 둔다.
            clock.advance(Duration.ofMinutes(1))

            vm.agree(ConsentKind.TRAINING)

            assertEquals(ConsentStatus.GRANTED, vm.item(ConsentKind.TRAINING).status)
            assertEquals("v2", consents.records().last().textVersion)
        }

    @Test
    fun `앱 실행 때 문구가 바뀌었으면 재동의 항목이 보이고 동의하면 사라진다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")

            val vm = ReconsentViewModel(consents, sync).also { it.bind(owner) }

            val pending =
                vm.state.value.items
                    .single()
            assertEquals(ConsentKind.AI_FEEDBACK, pending.kind)
            assertEquals("v2", pending.textVersion)
            assertTrue(vm.state.value.visible)
            clock.advance(Duration.ofMinutes(1))

            vm.agree(ConsentKind.AI_FEEDBACK)

            assertFalse(vm.state.value.visible)
            assertEquals(ConsentStatus.GRANTED, consents.observeEffectiveNow(ConsentKind.AI_FEEDBACK))
        }

    @Test
    fun `재동의를 거절하면 철회로 처리하고 앱은 계속 쓸 수 있다`() =
        runTest {
            val old = consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
            val vm = ReconsentViewModel(consents, sync).also { it.bind(owner) }

            vm.decline(ConsentKind.AI_FEEDBACK)

            assertFalse(vm.state.value.visible)
            assertEquals(ConsentStatus.WITHDRAWN, consents.observeEffectiveNow(ConsentKind.AI_FEEDBACK))
            val withdrawn = consents.records().single()
            assertEquals(old.getOrNull()!!.id, withdrawn.id)
            assertTrue(withdrawn.withdrawn)
        }

    @Test
    fun `문구가 그대로거나 동의한 적 없는 항목은 재동의 화면을 띄우지 않는다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.TRAINING, "v2")

            val vm = ReconsentViewModel(consents, sync).also { it.bind(owner) }

            assertFalse(vm.state.value.visible)
            assertTrue(
                vm.state.value.items
                    .isEmpty(),
            )
        }

    @Test
    fun `문구를 확인하기 전에는 확인한 계정이 없고 재동의 항목도 내지 않는다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
            val slow = SlowConsents(consents)
            val vm = ReconsentViewModel(slow, sync)
            vm.bind(owner)

            assertNull(vm.state.value.account)
            assertFalse(vm.state.value.visible)

            slow.release.complete(Unit)

            assertEquals(owner, vm.state.value.account)
            assertTrue(vm.state.value.visible)
        }

    @Test
    fun `문구 확인이 제한 시간을 넘기면 마지막으로 받은 문구로 판단하고 앱을 연다`() =
        runTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            val vm = ReconsentViewModel(SlowConsents(consents), sync, checkTimeout = 3.seconds)
            vm.bind(owner)
            assertNull(vm.state.value.account)

            advanceTimeBy(3.seconds + 1.milliseconds)

            assertEquals(owner, vm.state.value.account)
            assertFalse(vm.state.value.visible)
        }

    @Test
    fun `확인을 마친 뒤 설정 화면이 새 문구를 받아도 재동의 화면을 띄우지 않는다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            val vm = ReconsentViewModel(consents, sync).also { it.bind(owner) }
            assertEquals(owner, vm.state.value.account)

            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")

            assertFalse(vm.state.value.visible)
        }

    @Test
    fun `계정이 바뀌면 건너뛴 항목을 비우고 문구를 다시 받는다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
            val counting = CountingConsents(consents)
            val vm = ReconsentViewModel(counting, sync).also { it.bind(owner) }
            counting.failWithdraw = true
            vm.decline(ConsentKind.AI_FEEDBACK)
            assertFalse(vm.state.value.visible)

            val other = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
            vm.bind(other)

            assertEquals(2, counting.refreshes)
            assertEquals(other, vm.state.value.account)
            assertTrue(vm.state.value.visible)
        }

    @Test
    fun `옛 문구라 지운 동의도 현재 문구로 묻고 거절하면 표시만 지운다`() =
        runTest {
            consents.dropStale(ConsentKind.AI_FEEDBACK, clock.now())
            val vm = ReconsentViewModel(consents, sync).also { it.bind(owner) }

            val item =
                vm.state.value.items
                    .single()
            assertNull(item.consentId)
            assertEquals("v1", item.textVersion)

            vm.decline(ConsentKind.AI_FEEDBACK)

            assertFalse(vm.state.value.visible)
            assertEquals(ConsentStatus.NOT_GRANTED, consents.observeEffectiveNow(ConsentKind.AI_FEEDBACK))
            assertTrue(consents.records().isEmpty())
        }

    @Test
    fun `옛 문구라 지운 동의에 다시 동의하면 현재 문구로 새로 기록한다`() =
        runTest {
            consents.dropStale(ConsentKind.TRAINING, clock.now())
            val vm = ReconsentViewModel(consents, sync).also { it.bind(owner) }

            vm.agree(ConsentKind.TRAINING)

            assertFalse(vm.state.value.visible)
            assertEquals(ConsentStatus.GRANTED, consents.observeEffectiveNow(ConsentKind.TRAINING))
            assertEquals("v1", consents.records().single().textVersion)
        }

    private suspend fun InMemoryConsentRepository.observeEffectiveNow(kind: ConsentKind): ConsentStatus =
        observeEffective().first().of(kind).status
}

/** [release]가 끝나야 문구 받기가 끝나는 저장소. */
private class SlowConsents(
    private val delegate: ConsentRepository,
) : ConsentRepository by delegate {
    val release = CompletableDeferred<Unit>()

    override suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>> {
        release.await()
        return delegate.refreshDocuments()
    }
}

private class CountingConsents(
    private val delegate: ConsentRepository,
) : ConsentRepository by delegate {
    var refreshes = 0
    var failWithdraw = false

    override suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>> {
        refreshes++
        return delegate.refreshDocuments()
    }

    override suspend fun withdraw(consentId: Id): DomainResult<ConsentRecord> =
        if (failWithdraw) DomainResult.Failure(DomainError.Unavailable()) else delegate.withdraw(consentId)
}

private class RecordingSync : SyncCoordinator {
    val requests = mutableListOf<SyncReason>()

    override fun requestSync(reason: SyncReason) {
        requests += reason
    }

    override fun observeStatus(): Flow<SyncStatus> = flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
}
