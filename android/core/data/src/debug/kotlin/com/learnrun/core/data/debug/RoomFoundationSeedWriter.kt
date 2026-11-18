package com.learnrun.core.data.debug

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.engagement.room.RunArrivalEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.FoundationSeedWriter
import java.time.Instant

/**
 * debug 샘플 주입용. port에 쓰기 메서드가 없는 동의·스테이지·예약·교체 이력·012 run 도착 시각을 Room에 그대로 넣고,
 * 일반 sync로 보내도록 같은 트랜잭션에 outbox를 만든다. 측정 결과는 saveAssessment로 먼저 넣어야 예약 FK가 맞는다.
 */
class RoomFoundationSeedWriter(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
) : FoundationSeedWriter {
    override suspend fun putConsents(records: List<ConsentRecord>) =
        seed { db, _ ->
            records.forEach { record ->
                db.consentRecordDao().upsert(record.toEntity())
                outbox.consentRecord(db, record)
                (record.withdrawalObservedAt ?: record.withdrawnAt)?.let { outbox.consentWithdraw(db, record, it) }
            }
        }

    override suspend fun putStage(
        state: StageState?,
        reservations: List<LadderReservation>,
        replacements: List<LadderReplacementHistory>,
        stageLadders: List<StageLadder>,
        weeklyRunGuides: List<WeeklyRunGuide>,
    ) = seed { db, userId ->
        val owners =
            listOfNotNull(state?.userId) + reservations.map { it.userId } + replacements.map { it.userId } +
                stageLadders.map { it.userId } + weeklyRunGuides.map { it.userId }
        require(owners.all { it == userId }) { "다른 계정의 스테이지 표본은 넣을 수 없다" }
        stageLadders.forEach { ladder ->
            require(ladder.validate().isSuccess) { "잘못된 사다리 표본" }
            val entity = ladder.toEntity()
            val existing = db.stageLadderDao().get(entity.id)
            require(existing == null || existing == entity) { "같은 id의 사다리는 덮어쓸 수 없다" }
            if (existing == null) db.stageLadderDao().insert(entity)
        }
        weeklyRunGuides.forEach { guide ->
            require(guide.validate().isSuccess) { "잘못된 주간 안내 표본" }
            db.weeklyRunGuideDao().merge(guide.toEntity())
        }
        val storedState =
            state?.let { current ->
                val guide = if (weeklyRunGuides.isEmpty()) null else db.weeklyRunGuideDao().get(userId.toString(), current.belongingWeek)
                if (guide == null) current else current.copy(weeklyCompletedRuns = guide.completedRuns)
            }
        val dao = db.stageDao()
        storedState?.let { dao.upsertStage(it.toEntity()) }
        dao.upsertReservations(reservations.map { it.toEntity() })
        dao.insertHistory(replacements.map { it.toEntity() })
        if (state != null || reservations.isNotEmpty() || replacements.isNotEmpty()) {
            outbox.foundation(
                db,
                userId,
                state?.ladderId ?: userId,
                stage = storedState,
                ladderReservations = reservations,
                ladderHistory = replacements,
            )
        }
    }

    // 스테이지 상태·예약·이력이 가리키는 여정을 먼저 넣고 같은 순서로 서버에 보낸다.
    override suspend fun putJourneys(journeys: List<Journey>) =
        seed { db, userId ->
            require(journeys.all { it.userId == userId }) { "다른 계정의 여정 표본은 넣을 수 없다" }
            require(journeys.all { it.validate().isSuccess }) { "잘못된 여정 표본" }
            db.journeyDao().upsertJourneys(journeys.map { it.toEntity() })
            if (journeys.isNotEmpty()) outbox.foundation(db, userId, journeys.first().id, journeys = journeys)
        }

    override suspend fun putGoalChangeReservations(reservations: List<GoalChangeReservation>) =
        seed { db, userId ->
            db.goalChangeReservationDao().upsertAll(reservations.map { it.toEntity() })
            if (reservations.isNotEmpty()) outbox.foundation(db, userId, reservations.first().id, goalChanges = reservations)
        }

    // 012 연속 기록 샘플이 과거 주 run을 제때 들어온 기록으로 판정받게 한다. 한 번 남긴 시각은 바꾸지 않는 012 규칙을 따른다.
    override suspend fun putRunArrivals(arrivals: Map<RunId, Instant>) =
        seed { db, _ ->
            arrivals.forEach { (runId, at) -> db.runArrivalDao().insertIfAbsent(RunArrivalEntity(runId.toString(), at)) }
        }

    /**
     * 015 시뮬레이터 테스트 저장 공간 전용. 온보딩 완료 행만 넣는다. 테스트 공간은 네트워크로 나가지 않으므로 outbox는 만들지 않는다.
     * 반영 모드(운영 계정)에서는 부르지 않는다.
     */
    suspend fun putOnboardingCompleted(at: Instant) =
        seed { db, userId ->
            val dao = db.onboardingProgressDao()
            val stored = dao.get(userId.toString())
            val done =
                OnboardingProgress
                    .start(userId, at)
                    .copy(lastSavedStep = OnboardingStep.COMPLETED, lastSavedAt = at, completedAt = at)
            dao.upsert(done.toEntity(stored))
        }

    private suspend fun seed(block: suspend (LearnRunDatabase, Id) -> Unit) {
        val result =
            databases.write { db, userId ->
                db.transact {
                    block(db, userId)
                    DomainResult.Success(Unit)
                }
            }
        check(result is DomainResult.Success) { "샘플 기반 상태를 넣지 못했다: $result" }
    }
}
