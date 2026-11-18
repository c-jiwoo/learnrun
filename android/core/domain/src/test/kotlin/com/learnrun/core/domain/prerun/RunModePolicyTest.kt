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
        val selected = RunModePolicy.evaluate(owner, draft, WatchStatus.CONNECTED, false)
        assertEquals(RunMode.PHONE, selected.summary.mode)
        assertEquals(PhonePosition.HAND, selected.summary.phonePosition)
        assertFalse(selected.summary.expanded)
        assertEquals(
            PhonePosition.ARMBAND,
            RunModePolicy.evaluate(owner, draft.copy(phonePosition = null), WatchStatus.CONNECTED, false).summary.phonePosition,
        )
        val empty =
            RunModePolicy.evaluate(
                owner.copy(defaultPhonePosition = null),
                draft.copy(phonePosition = null),
                WatchStatus.CONNECTED,
                false,
            )
        assertNull(empty.summary.phonePosition)
        assertTrue(empty.summary.expanded)
    }

    @Test fun `미페어링은 PHONE 고정이고 위치를 임의로 채우지 않는다`() {
        val result = RunModePolicy.evaluate(profile.copy(defaultRunMode = RunMode.WATCH), null, WatchStatus.NOT_PAIRED, false)
        assertEquals(RunMode.PHONE, result.summary.mode)
        assertNull(result.summary.phonePosition)
        assertTrue(result.summary.expanded)
        assertEquals(listOf(RunMode.PHONE), result.options.filter { it.enabled }.map { it.mode })
    }

    @Test fun `연결된 워치의 두 방식은 선택 가능하고 저장 위치가 있으면 접힌다`() {
        for (mode in RunModePolicy.SELECTABLE) {
            val result =
                RunModePolicy.evaluate(
                    profile.copy(defaultRunMode = mode, defaultPhonePosition = PhonePosition.ARMBAND),
                    null,
                    WatchStatus.CONNECTED,
                    false,
                )
            assertEquals(RunModePolicy.SELECTABLE, result.options.map { it.mode })
            assertTrue(result.options.all { it.enabled })
            assertEquals(mode, result.summary.mode)
            assertFalse(result.summary.expanded)
            assertEquals(if (mode == RunMode.PHONE) PhonePosition.ARMBAND else null, result.summary.phonePosition)
        }
    }

    @Test fun `워치만은 선택지에 없다`() {
        for (watch in WatchStatus.entries) {
            for (assessment in listOf(false, true)) {
                val result = RunModePolicy.evaluate(profile, null, watch, assessment)
                assertEquals(listOf(RunMode.PHONE, RunMode.PHONE_WATCH), result.options.map { it.mode })
            }
        }
    }

    @Test fun `저장된 워치만 기본값은 워치가 연결돼 있으면 휴대폰+워치로 고른다`() {
        for (assessment in listOf(false, true)) {
            val result = RunModePolicy.evaluate(profile.copy(defaultRunMode = RunMode.WATCH), null, WatchStatus.CONNECTED, assessment)
            assertEquals(RunMode.PHONE_WATCH, result.summary.mode)
            assertNull(result.summary.phonePosition)
        }
    }

    @Test fun `저장된 워치만 기본값은 워치가 연결돼 있지 않으면 휴대폰만으로 고른다`() {
        for (watch in listOf(WatchStatus.NOT_PAIRED, WatchStatus.NO_PERMISSION, WatchStatus.DISCONNECTED)) {
            val result =
                RunModePolicy.evaluate(
                    profile.copy(defaultRunMode = RunMode.WATCH, defaultPhonePosition = PhonePosition.POCKET),
                    null,
                    watch,
                    false,
                )
            assertEquals(RunMode.PHONE, result.summary.mode, watch.toString())
            assertEquals(PhonePosition.POCKET, result.summary.phonePosition)
        }
    }

    @Test fun `권한 없음과 끊김은 휴대폰+워치를 잠그되 저장한 휴대폰+워치를 자동 대체하지 않는다`() {
        for ((watch, lock) in listOf(
            WatchStatus.NO_PERMISSION to RunModeLock.WATCH_PERMISSION,
            WatchStatus.DISCONNECTED to RunModeLock.WATCH_DISCONNECTED,
        )) {
            val result = RunModePolicy.evaluate(profile.copy(defaultRunMode = RunMode.PHONE_WATCH), null, watch, false)
            assertEquals(RunMode.PHONE_WATCH, result.summary.mode)
            assertTrue(result.summary.expanded)
            assertTrue(result.options.filter { it.mode != RunMode.PHONE }.all { !it.enabled && it.lockReason == lock })
        }
    }

    @Test fun `forNewRun은 워치만만 바꾸고 다른 방식은 그대로 둔다`() {
        assertEquals(RunMode.PHONE, RunModePolicy.forNewRun(RunMode.WATCH))
        assertEquals(RunMode.PHONE_WATCH, RunModePolicy.forNewRun(RunMode.WATCH, WatchStatus.CONNECTED))
        assertEquals(RunMode.PHONE, RunModePolicy.forNewRun(RunMode.WATCH, WatchStatus.DISCONNECTED))
        assertEquals(RunMode.PHONE, RunModePolicy.forNewRun(RunMode.PHONE, WatchStatus.CONNECTED))
        assertEquals(RunMode.PHONE_WATCH, RunModePolicy.forNewRun(RunMode.PHONE_WATCH))
    }
}
