package com.learnrun.feature.records

import androidx.paging.PagingData
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.records.DurationAxisDetail
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordCalories
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordVerdictRule
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.records.WeightTrend
import com.learnrun.core.fixtures.records.RecordsFixture
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.YearMonth

internal fun fixture(scenario: RecordsScenario = RecordsScenario.DETAIL_EQUALS): RecordsFixture = RecordsScenarios.generate(scenario)

/** 이미 존재하는 quickstart fixture의 저장값을 화면 입력으로 옮긴다. data assembler 검증을 대신하지 않는다. */
internal fun detailOf(
    fixture: RecordsFixture,
    run: RunRecord = fixture.foundation.runs.last { it.kind.isStageRun },
): RecordDetail =
    RecordDetail(
        runId = run.id,
        startedAt = run.startedAt,
        kind = run.kind,
        startConditions = run.start,
        goalSnapshot = run.goalSnapshot,
        distanceMeters = run.tracking.distanceMeters,
        elapsedMs = run.tracking.elapsedMs,
        movingMs = run.tracking.movingMs,
        averagePaceSecPerKm = run.tracking.averagePaceSecPerKm,
        splits = run.tracking.splits,
        stepCount = run.tracking.stepCount,
        cadence = fixture.cadenceSummaries.find { it.runId == run.id },
        calories = RecordCalories(run.caloriesKcal, run.report?.calories?.weightSource ?: run.start.weightSource),
        durationAxis =
            if (run.start.axis ==
                Axis.DURATION
            ) {
                DurationAxisDetail(run.tracking.movingMs, run.tracking.maxContinuousMovingMs, run.tracking.durationGoalAchieved)
            } else {
                null
            },
        report = run.report,
        judgement = run.judgement,
        verdict =
            RecordVerdictRule.verdict(
                run.kind,
                run.judgement.status,
                run.report != null,
                run.report?.passed,
            ),
        targetDistance = if (run.start.axis == Axis.RECORD) TargetDistanceState.Calculating else null,
        feedback = fixture.feedback[run.id] ?: FeedbackView.Waiting,
        xpEntries = fixture.xpEntries[run.id].orEmpty(),
        assessment = null,
        notUploaded = true,
    )

internal fun listItem(detail: RecordDetail): RecordListItem =
    RecordListItem(
        detail.runId,
        detail.startedAt,
        detail.startConditions.localDate,
        detail.kind,
        detail.distanceMeters,
        detail.movingMs,
        true,
        detail.notUploaded,
        detail.assessment,
        detail.verdict,
        promoted = detail.judgement.promotionApplied,
        zoneId = detail.startConditions.zoneId,
    )

internal class UiRecordsRepository(
    initial: RecordDetail?,
) : RecordsReadRepository {
    val detail = MutableStateFlow(initial)
    val pages = MutableStateFlow(PagingData.from(initial?.let { listOf(listItem(it)) }.orEmpty()))

    override fun pagedList(): Flow<PagingData<RecordListItem>> = pages

    override fun observeDetail(runId: Id): Flow<RecordDetail?> = detail

    override fun observeWeeklySummary(): Flow<WeeklySummary> = error("US2 is outside this test")

    override fun observeGrowth(
        axis: Axis?,
        targetDistanceMeters: Double?,
        fixedDurationMs: Long?,
    ): Flow<GrowthView> = error("US3 is outside this test")

    override fun observeAlbumMonths(): Flow<List<YearMonth>> = error("US5 is outside this test")

    override fun observeAlbumPage(
        month: YearMonth,
        page: Int,
    ): Flow<AlbumPage> = error("US5 is outside this test")

    override fun observeWeightTrend(): Flow<WeightTrend> = error("US6 is outside this test")
}

internal class UiResultSeen(
    private val repository: UiRecordsRepository,
) : ResultSeenRepository {
    val calls = mutableListOf<Pair<Id, ViewOrigin>>()
    val ids = MutableStateFlow<Set<Id>>(emptySet())

    override suspend fun markSeen(
        runId: Id,
        origin: ViewOrigin,
    ): DomainResult<Unit> {
        calls += runId to origin
        ids.value += runId
        repository.detail.value?.let { repository.pages.value = PagingData.from(listOf(listItem(it).copy(isNewResult = false))) }
        return DomainResult.Success(Unit)
    }

    override fun observeNewResultIds(): Flow<Set<Id>> = ids
}
