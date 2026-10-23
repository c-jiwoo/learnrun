package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.PreRunPlans
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** UI 제어와 별개로 요청 생성 경계에서 GPS·PHONE 위치·체크인을 다시 검증한다. */
class StartGateTest {
    private val ids = SeededIdGenerator(5038)
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, ids.newId())
    private val profile = bundle.profile.copy(defaultPhonePosition = null)
    private val draft =
        PreRunDraft(
            profile.userId,
            ids.newId(),
            PreRunMode.STAGE,
            null,
            null,
            null,
            false,
            emptySet(),
            2,
            clock.now(),
            null,
            null,
            null,
            null,
            null,
            clock.now(),
            clock.now(),
        )
    private val state =
        PreRunState(
            PreRunScreenMode.STAGE,
            todayPlan = PreRunPlans.ready(bundle),
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            gps = GpsStatus.READY,
        )
    private val factory = PreRunStartRequestFactory()

    @Test fun `PHONE과 PHONE_WATCH는 READY 외 모든 GPS 상태에서 요청을 만들지 않는다`() {
        for (mode in listOf(RunMode.PHONE, RunMode.PHONE_WATCH)) {
            for (gps in GpsStatus.entries.filter { it != GpsStatus.READY }) {
                val result = factory.create(draft.copy(runMode = mode, phonePosition = PhonePosition.HAND), state.copy(gps = gps), profile)
                assertTrue(result is DomainResult.Failure, "$mode / $gps")
            }
        }
    }

    @Test fun `READY여도 PHONE 위치가 없으면 막고 선택한 세 위치는 보존한다`() {
        assertTrue(factory.create(draft, state, profile) is DomainResult.Failure)
        for (position in PhonePosition.entries) {
            val result = factory.create(draft.copy(phonePosition = position), state, profile).getOrNull()
            assertEquals(position, result?.start?.phonePosition)
        }
        val watch = factory.create(draft.copy(runMode = RunMode.PHONE_WATCH), state, profile).getOrNull()
        assertEquals(RunMode.PHONE_WATCH, watch?.start?.mode)
        assertEquals(null, watch?.start?.phonePosition)
    }

    @Test fun `위치와 GPS가 준비되어도 체크인 미완료면 시작하지 못한다`() {
        val selected = draft.copy(phonePosition = PhonePosition.POCKET)
        for (incomplete in listOf(selected.copy(pain = null), selected.copy(fatigue = null), selected.copy(checkInCompletedAt = null))) {
            assertTrue(factory.create(incomplete, state, profile) is DomainResult.Failure)
        }
    }
}
