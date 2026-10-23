package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RunModePolicyTest {
    private val profile = UserProfile.initial(SeededIdGenerator(5028).newId())

    @Test
    fun `초안의 방식과 위치가 기본값보다 우선하며 둘 다 비었을 때만 미선택이다`() {
        val now = java.time.Instant.parse("2026-10-22T00:00:00Z")
        val draft =
            PreRunDraft(
                profile.userId,
                SeededIdGenerator(50281).newId(),
                PreRunMode.STAGE,
                null,
                null,
                null,
                false,
                emptySet(),
                2,
                now,
                RunMode.PHONE,
                PhonePosition.HAND,
                null,
                null,
                null,
                now,
                now,
            )
        val owner = profile.copy(defaultRunMode = RunMode.WATCH, defaultPhonePosition = PhonePosition.ARMBAND)
        val selected = RunModePolicy.evaluate(owner, draft, WatchStatus.CONNECTED, false, false)
        assertEquals(RunMode.PHONE, selected.summary.mode)
        assertEquals(PhonePosition.HAND, selected.summary.phonePosition)
        assertFalse(selected.summary.expanded)
        assertEquals(
            PhonePosition.ARMBAND,
            RunModePolicy.evaluate(owner, draft.copy(phonePosition = null), WatchStatus.CONNECTED, false, false).summary.phonePosition,
        )
        val empty =
            RunModePolicy.evaluate(
                owner.copy(defaultPhonePosition = null),
                draft.copy(phonePosition = null),
                WatchStatus.CONNECTED,
                false,
                false,
            )
        assertNull(empty.summary.phonePosition)
        assertTrue(empty.summary.expanded)
    }

    @Test fun `미페어링은 PHONE 고정이고 위치를 임의로 채우지 않는다`() {
        val result = RunModePolicy.evaluate(profile.copy(defaultRunMode = RunMode.WATCH), null, WatchStatus.NOT_PAIRED, false, false)
        assertEquals(RunMode.PHONE, result.summary.mode)
        assertNull(result.summary.phonePosition)
        assertTrue(result.summary.expanded)
        assertEquals(listOf(RunMode.PHONE), result.options.filter { it.enabled }.map { it.mode })
    }

    @Test fun `연결된 워치의 세 방식은 선택 가능하고 저장 위치가 있으면 접힌다`() {
        for (mode in RunMode.entries) {
            val result =
                RunModePolicy.evaluate(
                    profile.copy(defaultRunMode = mode, defaultPhonePosition = PhonePosition.ARMBAND),
                    null,
                    WatchStatus.CONNECTED,
                    false,
                    false,
                )
            assertTrue(result.options.all { it.enabled })
            assertEquals(mode, result.summary.mode)
            assertFalse(result.summary.expanded)
            assertEquals(if (mode == RunMode.PHONE) PhonePosition.ARMBAND else null, result.summary.phonePosition)
        }
    }

    @Test fun `권한 없음과 끊김은 두 워치 방식을 잠그되 저장 WATCH를 자동 대체하지 않는다`() {
        for ((watch, lock) in listOf(
            WatchStatus.NO_PERMISSION to RunModeLock.WATCH_PERMISSION,
            WatchStatus.DISCONNECTED to RunModeLock.WATCH_DISCONNECTED,
        )) {
            val result = RunModePolicy.evaluate(profile.copy(defaultRunMode = RunMode.WATCH), null, watch, false, false)
            assertEquals(RunMode.WATCH, result.summary.mode)
            assertTrue(result.summary.expanded)
            assertTrue(result.options.filter { it.mode != RunMode.PHONE }.all { !it.enabled && it.lockReason == lock })
        }
    }

    @Test fun `측정과 인터벌은 WATCH만 잠그고 다시 선택하도록 펼친다`() {
        for ((assessment, lock) in listOf(true to RunModeLock.ASSESSMENT_NEEDS_PHONE, false to RunModeLock.INTERVAL_NEEDS_PHONE)) {
            val result =
                RunModePolicy.evaluate(
                    profile.copy(defaultRunMode = RunMode.WATCH),
                    null,
                    WatchStatus.CONNECTED,
                    assessment,
                    !assessment,
                )
            assertTrue(result.summary.expanded)
            assertEquals(RunMode.WATCH, result.summary.mode)
            assertEquals(lock, result.options.single { it.mode == RunMode.WATCH }.lockReason)
            assertTrue(result.options.single { it.mode == RunMode.PHONE_WATCH }.enabled)
        }
    }
}
