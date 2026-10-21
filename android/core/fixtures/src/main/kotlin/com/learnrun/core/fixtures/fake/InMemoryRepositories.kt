package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.FoundationSeedWriter
import com.learnrun.core.fixtures.SampleRepositories

/** 한 계정의 InMemory repository 묶음. stage 판정은 같은 run 저장소에 쓴다. */
class InMemoryRepositories(
    owner: UserId,
    clock: Clock,
    idGenerator: IdGenerator,
    consentVersions: Map<ConsentKind, String>,
    ruleEngine: StageRuleEngine? = null,
) : FoundationSeedWriter {
    val run = InMemoryRunRepository(owner, clock, idGenerator)
    val profile = InMemoryProfileRepository(owner, clock, idGenerator)
    val stage = InMemoryStageRepository(owner, clock, run, ruleEngine, profile)
    val consent = InMemoryConsentRepository(owner, clock, idGenerator, consentVersions)

    fun asSampleRepositories(): SampleRepositories = SampleRepositories(profile, stage, run, consent, foundation = this)

    override suspend fun putConsents(records: List<ConsentRecord>) = consent.put(records)

    override suspend fun putStage(
        state: StageState?,
        reservations: List<LadderReservation>,
        replacements: List<LadderReplacementHistory>,
        stageLadders: List<StageLadder>,
        weeklyRunGuides: List<WeeklyRunGuide>,
    ) = stage.put(state, reservations, replacements, stageLadders, weeklyRunGuides)

    override suspend fun putGoalChangeReservations(reservations: List<GoalChangeReservation>) = profile.putReservations(reservations)
}
