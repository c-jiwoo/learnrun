package com.learnrun.feature.foundation.consent

import com.learnrun.core.domain.common.getOrNull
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

            vm.agree(ConsentKind.TRAINING)

            assertEquals(ConsentStatus.GRANTED, vm.item(ConsentKind.TRAINING).status)
            assertEquals("v2", consents.records().last().textVersion)
        }

    @Test
    fun `앱 실행 때 문구가 바뀌었으면 재동의 항목이 보이고 동의하면 사라진다`() =
        runTest {
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")

            val vm = ReconsentViewModel(consents, sync)

            val pending =
                vm.state.value.items
                    .single()
            assertEquals(ConsentKind.AI_FEEDBACK, pending.kind)
            assertEquals("v2", pending.textVersion)
            assertTrue(vm.state.value.visible)

            vm.agree(ConsentKind.AI_FEEDBACK)

            assertFalse(vm.state.value.visible)
            assertEquals(ConsentStatus.GRANTED, consents.observeEffectiveNow(ConsentKind.AI_FEEDBACK))
        }

    @Test
    fun `재동의를 거절하면 철회로 처리하고 앱은 계속 쓸 수 있다`() =
        runTest {
            val old = consents.record(ConsentKind.AI_FEEDBACK, "v1")
            consents.publishVersion(ConsentKind.AI_FEEDBACK, "v2")
            val vm = ReconsentViewModel(consents, sync)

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

            val vm = ReconsentViewModel(consents, sync)

            assertFalse(vm.state.value.visible)
            assertTrue(
                vm.state.value.items
                    .isEmpty(),
            )
        }

    private suspend fun InMemoryConsentRepository.observeEffectiveNow(kind: ConsentKind): ConsentStatus =
        observeEffective().first().of(kind).status
}

private class RecordingSync : SyncCoordinator {
    val requests = mutableListOf<SyncReason>()

    override fun requestSync(reason: SyncReason) {
        requests += reason
    }

    override fun observeStatus(): Flow<SyncStatus> = flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
}
