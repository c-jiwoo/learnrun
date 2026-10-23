package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.prerun.PreRunDraftRepository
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
import java.time.Instant
import java.time.ZoneId

/** U2의 UI·요청·소비 경계 테스트가 같은 준비값을 쓴다. */
internal class RunModeFixture {
    val ids = SeededIdGenerator(5030)
    val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, ids.newId())
    val profile = bundle.profile.copy(defaultPhonePosition = PhonePosition.ARMBAND)
    val draft =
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
    val state =
        PreRunState(
            PreRunScreenMode.STAGE,
            todayPlan = PreRunPlans.ready(bundle),
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            gps = GpsStatus.READY,
        )
    val drafts = Drafts(draft)

    class Drafts(
        var value: PreRunDraft?,
    ) : PreRunDraftRepository {
        override suspend fun get() = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit() = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
