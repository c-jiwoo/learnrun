package com.learnrun.feature.engagement

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderPreview
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.feature.engagement.settings.ALL_DAYS
import com.learnrun.feature.engagement.settings.NotificationSettingsUiState
import com.learnrun.feature.engagement.settings.NotificationSettingsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalTime
import java.time.ZonedDateTime

/** 설정의 선택 상태·권한 요청 신호와 저장 요청을 함께 검증한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationSettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = SettingsRepository()
    private val scheduler =
        object : ReminderScheduler {
            override suspend fun reschedule(reason: RescheduleReason) = Unit

            override suspend fun cancelAll() = Unit
        }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `꺼진 알림에서 요일을 고르면 켜고 권한 요청은 최초 켜질 때만 한다`() =
        runTest(dispatcher) {
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertTrue(model.toggleDay(2))
            assertTrue(model.state.value.enabled)
            assertEquals(setOf(2), model.state.value.days)
            runCurrent()
            assertFalse(model.toggleDay(4))
            advanceUntilIdle()
            assertEquals(listOf(setOf(2), setOf(2, 4)), repository.saves.map { it.days })
            assertTrue(repository.saves.all { it.enabled })
            assertEquals(setOf(2, 4), model.state.value.days)
        }

    @Test
    fun `매일을 고르면 모든 요일을 선택하고 알림을 켠다`() =
        runTest(dispatcher) {
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertTrue(model.selectEveryDay())
            advanceUntilIdle()
            assertEquals(ALL_DAYS, model.state.value.days)
            assertTrue(repository.saves.single().enabled)
            assertFalse(model.selectEveryDay())
        }

    @Test
    fun `마지막 요일을 해제하면 끄고 재활성화에 쓸 시간과 요일은 보존한다`() =
        runTest(dispatcher) {
            repository.view.value = view(enabled = true, days = setOf(2), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertFalse(model.toggleDay(2))
            advanceUntilIdle()
            assertFalse(model.state.value.enabled)
            assertEquals(setOf(2), model.state.value.days)
            assertFalse(model.state.value.daysRequired)
            assertEquals(LocalTime.of(19, 0), model.state.value.time)
            assertEquals(Saved(false, LocalTime.of(19, 0), setOf(2)), repository.saves.single())
        }

    @Test
    fun `스위치로 끈 뒤 재진입하고 다시 켜도 기존 요일과 시간을 유지한다`() =
        runTest(dispatcher) {
            repository.view.value = view(enabled = true, days = setOf(2, 4), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertFalse(model.setEnabled(false))
            assertEquals(setOf(2, 4), model.state.value.days)
            advanceUntilIdle()
            val reopened = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertEquals(setOf(2, 4), reopened.state.value.days)
            assertEquals(LocalTime.of(19, 0), reopened.state.value.time)
            assertTrue(reopened.setEnabled(true))
            advanceUntilIdle()
            assertEquals(Saved(true, LocalTime.of(19, 0), setOf(2, 4)), repository.saves.last())
        }

    @Test
    fun `꺼진 상태의 첫 요일 탭은 선택 여부에 관계없이 기존 설정만 켠다`() =
        runTest(dispatcher) {
            repository.view.value = view(enabled = false, days = setOf(2, 4), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertTrue(model.toggleDay(2))
            advanceUntilIdle()
            assertEquals(setOf(2, 4), model.state.value.days)
            model.setEnabled(false)
            assertTrue(model.toggleDay(6))
            advanceUntilIdle()
            assertEquals(setOf(2, 4), model.state.value.days)
            assertEquals(Saved(true, LocalTime.of(19, 0), setOf(2, 4)), repository.saves.last())
            assertFalse(model.toggleDay(6))
            advanceUntilIdle()
            assertEquals(setOf(2, 4, 6), model.state.value.days)
        }

    @Test
    fun `꺼진 상태에서 매일을 누르면 모든 요일로 켠다`() =
        runTest(dispatcher) {
            repository.view.value = view(enabled = false, days = setOf(2), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertTrue(model.selectEveryDay())
            advanceUntilIdle()
            assertEquals(Saved(true, LocalTime.of(19, 0), ALL_DAYS), repository.saves.single())
        }

    @Test
    fun `기존 설정을 켜다가 저장에 실패하면 꺼짐과 기존 선택으로 복구한다`() =
        runTest(dispatcher) {
            repository.view.value = view(enabled = false, days = setOf(2, 4), time = LocalTime.of(19, 0))
            repository.fail = true
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            advanceUntilIdle()
            assertFalse(model.state.value.enabled)
            assertEquals(setOf(2, 4), model.state.value.days)
            assertTrue(model.state.value.saveFailed)
        }

    @Test
    fun `꺼진 채 시간만 변경하면 켜지지 않고 기존 설정의 시간만 갱신한다`() =
        runTest(dispatcher) {
            repository.view.value = view(enabled = false, days = setOf(2), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.setTime(LocalTime.of(20, 30))
            advanceUntilIdle()
            assertFalse(model.state.value.enabled)
            assertEquals(setOf(2), model.state.value.days)
            assertEquals(Saved(false, LocalTime.of(20, 30), setOf(2)), repository.saves.single())
        }

    @Test
    fun `요일 없이 스위치로 켜면 요일 선택을 안내하고 저장하지 않는다`() =
        runTest(dispatcher) {
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertFalse(model.setEnabled(true))
            advanceUntilIdle()
            assertTrue(model.state.value.daysRequired)
            assertFalse(model.state.value.enabled)
            assertTrue(repository.saves.isEmpty())
        }

    @Test
    fun `권한이 없어도 사용자 선택은 저장하고 권한 안내 상태를 유지한다`() =
        runTest(dispatcher) {
            repository.view.value = view().copy(blockedReason = ReminderBlockedReason.NO_PERMISSION)
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertTrue(model.toggleDay(2))
            advanceUntilIdle()
            assertTrue(model.state.value.enabled)
            assertEquals(ReminderBlockedReason.NO_PERMISSION, model.state.value.blockedReason)
        }

    @Test
    fun `이전 저장이 지연돼도 빠르게 고른 최신 요일을 유지하고 순서대로 저장한다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            repository.firstSaveGate = gate
            repository.view.value = view(enabled = true, days = setOf(1), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            runCurrent()
            model.toggleDay(4)
            runCurrent()
            assertEquals(1, repository.saves.size)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf(setOf(1, 2), setOf(1, 2, 4)), repository.saves.map { it.days })
            assertEquals(setOf(1, 2, 4), model.state.value.days)
            assertTrue(model.state.value.enabled)
        }

    @Test
    fun `저장 실패하면 마지막 저장 상태로 되돌리고 실패를 알린다`() =
        runTest(dispatcher) {
            repository.fail = true
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            advanceUntilIdle()
            assertTrue(model.state.value.saveFailed)
            assertFalse(model.state.value.enabled)
            assertTrue(
                model.state.value.days
                    .isEmpty(),
            )
        }

    @Test
    fun `같은 시간을 다시 저장해 관찰값이 방출되지 않아도 다음 알림과 미리보기를 복원한다`() =
        runTest(dispatcher) {
            val nextAt = ZonedDateTime.parse("2026-11-16T19:00:00+09:00[Asia/Seoul]")
            val preview = ReminderPreview(nextAt.toLocalDate(), nextAt.toLocalTime(), "달리러 가요", null)
            repository.view.value =
                view(enabled = true, days = setOf(1), time = nextAt.toLocalTime()).copy(nextAt = nextAt, preview = preview)
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.setTime(nextAt.toLocalTime())
            advanceUntilIdle()
            assertEquals(1, repository.saves.size)
            assertEquals(nextAt, model.state.value.nextAt)
            assertEquals(preview, model.state.value.preview)
            assertFalse(model.state.value.saveFailed)
        }

    @Test
    fun `요일 저장과 재예약을 기다리는 동안 기존 안내를 유지하고 새 예정으로 교체한다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            repository.firstSaveGate = gate
            val nextAt = ZonedDateTime.parse("2026-11-17T19:00:00+09:00[Asia/Seoul]")
            val preview = ReminderPreview(nextAt.toLocalDate(), nextAt.toLocalTime(), "달리러 가요", null)
            repository.view.value =
                view(enabled = true, days = setOf(2, 4), time = nextAt.toLocalTime()).copy(nextAt = nextAt, preview = preview)
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            runCurrent()
            assertEquals(setOf(4), model.state.value.days)
            assertEquals(nextAt, model.state.value.nextAt)
            assertEquals(preview, model.state.value.preview)
            gate.complete(Unit)
            advanceUntilIdle()
            val updatedAt = nextAt.plusDays(2)
            val updatedPreview = preview.copy(fireDate = updatedAt.toLocalDate())
            repository.view.value = repository.view.value.copy(nextAt = updatedAt, preview = updatedPreview)
            advanceUntilIdle()
            assertEquals(updatedAt, model.state.value.nextAt)
            assertEquals(updatedPreview, model.state.value.preview)
        }

    @Test
    fun `알림을 끄면 저장을 기다리지 않고 예정과 미리보기를 숨긴다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            repository.firstSaveGate = gate
            val nextAt = ZonedDateTime.parse("2026-11-17T19:00:00+09:00[Asia/Seoul]")
            repository.view.value =
                view(enabled = true, days = setOf(2), time = nextAt.toLocalTime()).copy(
                    nextAt = nextAt,
                    preview = ReminderPreview(nextAt.toLocalDate(), nextAt.toLocalTime(), "달리러 가요", null),
                )
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.setEnabled(false)
            runCurrent()
            assertFalse(model.state.value.enabled)
            assertEquals(null, model.state.value.nextAt)
            assertEquals(null, model.state.value.preview)
            gate.complete(Unit)
            advanceUntilIdle()
        }

    @Test
    fun `첫 관찰 전에 저장이 실패하면 초기 상태로 복구하고 실패를 알린다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            repository.firstObservationGate = gate
            repository.fail = true
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            runCurrent()
            assertEquals(NotificationSettingsUiState.initial().copy(saveFailed = true), model.state.value)
            gate.complete(Unit)
            advanceUntilIdle()
            assertFalse(model.state.value.enabled)
            assertTrue(
                model.state.value.days
                    .isEmpty(),
            )
        }

    @Test
    fun `저장 성공 뒤 조회값이 요청과 달라도 대기를 풀고 외부 설정 변경을 받는다`() =
        runTest(dispatcher) {
            repository.publishAfterSave = false
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            advanceUntilIdle()
            assertFalse(model.state.value.enabled)
            assertFalse(model.state.value.activationPending)
            assertTrue(
                model.state.value.days
                    .isEmpty(),
            )
            repository.view.value = view(enabled = true, days = setOf(6), time = LocalTime.of(20, 0))
            advanceUntilIdle()
            assertEquals(setOf(6), model.state.value.days)
            assertEquals(LocalTime.of(20, 0), model.state.value.time)
        }

    @Test
    fun `켜는 중간 관찰값은 숨기고 재예약 완료 정보로 한 번에 활성화한다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            val nextAt = ZonedDateTime.parse("2026-11-17T19:00:00+09:00[Asia/Seoul]")
            val preview = ReminderPreview(nextAt.toLocalDate(), nextAt.toLocalTime(), "달리러 가요", null)
            repository.view.value = view(enabled = false, days = setOf(2), time = nextAt.toLocalTime())
            repository.afterWriteGate = gate
            repository.completedView =
                view(enabled = true, days = setOf(2), time = nextAt.toLocalTime()).copy(nextAt = nextAt, preview = preview)
            val model = NotificationSettingsViewModel(repository, scheduler)
            val visibleEnabledStates = mutableListOf<NotificationSettingsUiState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                model.state.collect { if (it.enabled && !it.activationPending) visibleEnabledStates += it }
            }
            runCurrent()
            assertTrue(model.setEnabled(true))
            runCurrent()
            assertTrue(repository.view.value.enabled)
            assertTrue(model.state.value.activationPending)
            assertTrue(visibleEnabledStates.isEmpty())
            gate.complete(Unit)
            advanceUntilIdle()
            assertFalse(model.state.value.activationPending)
            assertEquals(nextAt, model.state.value.nextAt)
            assertEquals(preview, model.state.value.preview)
            assertTrue(visibleEnabledStates.isNotEmpty())
            assertTrue(visibleEnabledStates.all { it.nextAt == nextAt && it.preview == preview })
        }

    @Test
    fun `활성화를 기다리다 끄면 이전 저장 완료가 다시 켜지 않게 한다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            repository.view.value = view(enabled = false, days = setOf(2), time = LocalTime.of(19, 0))
            repository.firstSaveGate = gate
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.setEnabled(true)
            runCurrent()
            model.setEnabled(false)
            assertFalse(model.state.value.enabled)
            assertFalse(model.state.value.activationPending)
            gate.complete(Unit)
            advanceUntilIdle()
            assertFalse(model.state.value.enabled)
            assertFalse(model.state.value.activationPending)
            assertEquals(listOf(true, false), repository.saves.map { it.enabled })
        }

    @Test
    fun `활성화 대기 중 요일과 매일을 다시 눌러도 기존 선택을 해제하지 않는다`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            repository.firstSaveGate = gate
            repository.view.value = view(enabled = false, days = setOf(2, 4), time = LocalTime.of(19, 0))
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            assertTrue(model.setEnabled(true))
            runCurrent()
            assertTrue(model.state.value.activationPending)
            assertFalse(model.toggleDay(2))
            assertFalse(model.toggleDay(6))
            assertFalse(model.selectEveryDay())
            assertEquals(setOf(2, 4), model.state.value.days)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf(Saved(true, LocalTime.of(19, 0), setOf(2, 4))), repository.saves)
            assertTrue(model.state.value.enabled)
            assertFalse(model.state.value.activationPending)
        }

    @Test
    fun `활성화 완료 시 정규화된 조회값을 화면 전체에 반영하고 대기를 끝낸다`() =
        runTest(dispatcher) {
            val next = ZonedDateTime.parse("2026-11-20T20:00:00+09:00[Asia/Seoul]")
            repository.completedView =
                view(enabled = true, days = setOf(5), time = next.toLocalTime()).copy(
                    nextAt = next,
                    preview = ReminderPreview(next.toLocalDate(), next.toLocalTime(), "달리러 가요", null),
                )
            val model = NotificationSettingsViewModel(repository, scheduler)
            runCurrent()
            model.toggleDay(2)
            advanceUntilIdle()
            assertTrue(model.state.value.enabled)
            assertFalse(model.state.value.activationPending)
            assertEquals(setOf(5), model.state.value.days)
            assertEquals(next.toLocalTime(), model.state.value.time)
            assertEquals(next, model.state.value.nextAt)
            assertEquals(repository.completedView!!.preview, model.state.value.preview)
        }

    private data class Saved(
        val enabled: Boolean,
        val time: LocalTime?,
        val days: Set<Int>,
    )

    private class SettingsRepository : NotificationSettingsRepository {
        val view = MutableStateFlow(view())
        val saves = mutableListOf<Saved>()
        var firstSaveGate: CompletableDeferred<Unit>? = null
        var firstObservationGate: CompletableDeferred<Unit>? = null
        var fail = false
        var publishAfterSave = true
        var afterWriteGate: CompletableDeferred<Unit>? = null
        var completedView: NotificationSettingsView? = null

        override fun observe() =
            flow {
                firstObservationGate?.await()
                emitAll(view)
            }

        override suspend fun save(
            enabled: Boolean,
            time: LocalTime?,
            days: Set<Int>,
        ): DomainResult<Unit> {
            saves += Saved(enabled, time, days)
            if (saves.size == 1) firstSaveGate?.await()
            if (fail) return DomainResult.Failure(DomainError.Unavailable())
            if (publishAfterSave) view.value = view.value.copy(enabled = enabled, time = time, days = days)
            afterWriteGate?.await()
            completedView?.let { view.value = it }
            return DomainResult.Success(Unit)
        }

        override suspend fun refreshFromServer(): DomainResult<Unit> = DomainResult.Success(Unit)
    }

    private companion object {
        fun view(
            enabled: Boolean = false,
            days: Set<Int> = emptySet(),
            time: LocalTime? = null,
        ) = NotificationSettingsView(
            enabled = enabled,
            time = time,
            days = days,
            isThisDeviceNotificationDevice = true,
            nextAt = null,
            blockedReason = null,
            exactAlarmAllowed = true,
            preview = null,
        )
    }
}
