package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.RunRepositoryPerceivedExertionWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

/** 실제 domain port를 쓴다. 화면 모듈·Room·서버에는 의존하지 않는다. */
class FakeRecordsDependencies(
    fixture: RecordsFixture,
    runs: RunRepository,
) {
    val weekly = FakeRecordsWeeklyGuideRepository(fixture.foundation.owner, fixture.foundation.weeklyRunGuides)
    val cards =
        FakeRecordsCardRepository(
            fixture.foundation.owner,
            fixture.foundation.runs
                .map { it.id }
                .toSet(),
            fixture.cards,
        )
    val perceivedExertion = RunRepositoryPerceivedExertionWriter(runs)
    val feedback = FakeRecordsFeedbackRepository(fixture.feedback)
    val rewards = FakeRecordsRewards(fixture.rewardSummary, fixture.xpEntries)
    val navigation = FakeRecordsNavigation()

    /** 018 주간 리포트. 카드는 표본의 첫 run·마지막 run을 가리킨다. 표본 run이 없으면 비어 있다. */
    val weeklyReports =
        FakeWeeklyReportRepository(
            fixture.foundation.runs
                .takeIf { it.isNotEmpty() }
                ?.let { runs -> WeeklyReportScenarios.all(best = runs.first().id, worst = runs.last().id) }
                .orEmpty(),
        )
}

class FakeRecordsWeeklyGuideRepository(
    private val owner: UserId,
    initial: List<WeeklyRunGuide> = emptyList(),
) : WeeklyRunGuideRepository {
    private val guides = MutableStateFlow(initial.filter { it.userId == owner }.associateBy { it.weekStart })

    override fun observe(weekStart: LocalDate): Flow<WeeklyRunGuide?> =
        guides.map { it[RunCalendar.belongingWeekOf(weekStart)] }.distinctUntilChanged()

    override fun observeWeeklyGuide(week: LocalDate): Flow<WeeklyRunGuide?> = observe(week)

    override fun observeRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<List<WeeklyRunGuide>> =
        guides
            .map { map ->
                map.values
                    .filter { it.weekStart >= RunCalendar.belongingWeekOf(from) && it.weekStart <= RunCalendar.belongingWeekOf(to) }
                    .sortedBy { it.weekStart }
            }.distinctUntilChanged()

    override suspend fun merge(guide: WeeklyRunGuide): DomainResult<WeeklyRunGuide> {
        if (guide.userId != owner) return validationFailure(ValidationCodes.MISMATCH, "userId")
        val valid = guide.validate()
        if (valid is DomainResult.Failure) return valid
        val saved = guides.value[guide.weekStart]?.let { it.copy(recognizedRunIds = it.recognizedRunIds + guide.recognizedRunIds) } ?: guide
        guides.value = guides.value + (saved.weekStart to saved)
        return DomainResult.Success(saved)
    }

    override suspend fun addRecognizedRuns(
        weekStart: LocalDate,
        runIds: Set<Id>,
    ): DomainResult<WeeklyRunGuide> {
        val guide = guides.value[RunCalendar.belongingWeekOf(weekStart)] ?: return validationFailure(ValidationCodes.REQUIRED, "weekStart")
        return merge(guide.copy(recognizedRunIds = guide.recognizedRunIds + runIds))
    }
}

class FakeRecordsCardRepository(
    private val owner: UserId,
    private val runIds: Set<RunId>,
    initial: List<RecordCard> = emptyList(),
) : RecordCardRepository {
    private val cards = MutableStateFlow(initial.filter { it.userId == owner && it.runId in runIds }.associateBy { it.runId to it.kind })

    override fun observe(runId: RunId): Flow<List<RecordCard>> =
        cards.map { map -> map.values.filter { it.runId == runId }.sortedBy { it.kind.ordinal } }.distinctUntilChanged()

    /** 011이 필요한 batch 읽기. 009의 실제 observe(runId)와 같은 저장 상태를 쓴다. */
    fun observeCards(runIds: List<RunId>): Flow<Map<RunId, CardKind>> =
        cards
            .map { map ->
                runIds
                    .mapNotNull { id ->
                        map.values
                            .filter { it.runId == id }
                            .minByOrNull { it.kind.ordinal }
                            ?.let { id to it.kind }
                    }.toMap()
            }.distinctUntilChanged()

    override suspend fun get(
        runId: RunId,
        kind: CardKind,
    ): DomainResult<RecordCard?> = DomainResult.Success(cards.value[runId to kind])

    override suspend fun save(card: RecordCard): DomainResult<RecordCard?> {
        if (card.userId != owner) return validationFailure(ValidationCodes.MISMATCH, "userId")
        if (card.runId !in runIds) return validationFailure(ValidationCodes.REQUIRED, "runId")
        val valid = card.validate()
        if (valid is DomainResult.Failure) return valid
        val key = card.runId to card.kind
        val previous = cards.value[key]
        cards.value = cards.value + (key to card)
        return DomainResult.Success(previous)
    }

    override suspend fun markShared(
        id: Id,
        sharedAt: Instant,
    ): DomainResult<Unit> {
        val card = cards.value.values.singleOrNull { it.id == id } ?: return validationFailure(ValidationCodes.REQUIRED, "id")
        val result = save(card.copy(sharedAt = sharedAt))
        return if (result is DomainResult.Failure) result else DomainResult.Success(Unit)
    }
}

/** 012 domain port가 아직 없어 둔 조회 전용 임시 port. T096에서 XpRepository·StreakRepository로 교체한다. */
interface TemporaryRecordsRewardsPort {
    fun observeSummary(): Flow<RecordsRewardSummary>

    fun observeRunEntries(runId: RunId): Flow<List<RecordXpEntry>>
}

data class RecordsRewardSummary(
    val totalXp: Int,
    val currentStreak: Int,
    val bestStreak: Int,
)

class FakeRecordsRewards(
    summary: RecordsRewardSummary,
    entries: Map<RunId, List<RecordXpEntry>>,
) : TemporaryRecordsRewardsPort {
    private val summaryState = MutableStateFlow(summary)
    private val entryState = MutableStateFlow(entries.toMap())

    override fun observeSummary(): Flow<RecordsRewardSummary> = summaryState

    override fun observeRunEntries(runId: RunId): Flow<List<RecordXpEntry>> = entryState.map { it[runId].orEmpty() }.distinctUntilChanged()

    fun put(
        summary: RecordsRewardSummary,
        entries: Map<RunId, List<RecordXpEntry>>,
    ) {
        summaryState.value = summary
        entryState.value = entries.toMap()
    }
}

/** feature destination을 fixtures에서 가져올 수 없어 이동 인자만 남긴다. T096 앱 조립부에서 실제 경로로 바꾼다. */
interface TemporaryRecordsNavigationPort {
    fun openGraph(runId: RunId)

    fun resumeLadderSelection(reservationId: Id)
}

sealed interface RecordsNavigationRequest {
    data class ReportGraphDestination(
        val runId: RunId,
    ) : RecordsNavigationRequest

    data class LadderSelectionDestination(
        val reservationId: Id,
    ) : RecordsNavigationRequest
}

class FakeRecordsNavigation : TemporaryRecordsNavigationPort {
    private val recorded = mutableListOf<RecordsNavigationRequest>()
    val requests: List<RecordsNavigationRequest> get() = recorded.toList()

    override fun openGraph(runId: RunId) {
        recorded += RecordsNavigationRequest.ReportGraphDestination(runId)
    }

    override fun resumeLadderSelection(reservationId: Id) {
        recorded += RecordsNavigationRequest.LadderSelectionDestination(reservationId)
    }
}
