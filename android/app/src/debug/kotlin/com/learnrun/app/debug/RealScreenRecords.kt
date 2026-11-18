package com.learnrun.app.debug

import androidx.paging.PagingData
import com.learnrun.app.R
import com.learnrun.app.navigation.TopLevelDestination
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.records.ComparisonPhraseFormatter
import com.learnrun.core.domain.records.ComparisonTargetCatalog
import com.learnrun.core.domain.records.CumulativeDistanceCard
import com.learnrun.core.domain.records.DailyDistance
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.RecordCalories
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordVerdict
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RecordXpReason
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.SplitPaceAverage
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.album.AlbumScreen
import com.learnrun.feature.records.album.AlbumSelection
import com.learnrun.feature.records.album.AlbumState
import com.learnrun.feature.records.detail.RecordDetailScreen
import com.learnrun.feature.records.detail.RecordDetailState
import com.learnrun.feature.records.distance.CumulativeDistanceState
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsHeaderState
import com.learnrun.feature.records.list.RecordsListScreen
import com.learnrun.feature.records.list.RecordsListState
import com.learnrun.feature.records.summary.SummaryState
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

// 011 기록 탭. 값은 시안(241·243·245·246:2)의 10월 셋째 주 5단계 강변 기록에 맞춘 가짜 값이다.

internal fun recordsGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_records,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_records_home,
                    figmaNodes = listOf("241:2", "246:2"),
                    states =
                        listOf(
                            screenState("5단계 · 기록 있음 (241:2)", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(
                                        RecordsEntry(StageReadiness.READY, currentStageNumber = 5),
                                        RecordsHeaderState(2, 3),
                                    ),
                                    flowOf(PagingData.from(sampleRows())),
                                    summary = SummaryState(sampleSummary()),
                                    cumulativeDistance = CumulativeDistanceState(sampleCumulative(86_400.0)),
                                    onOpenAlbum = {},
                                    onOpenGrowth = {},
                                    onOpenWeight = {},
                                    modifier = modifier,
                                )
                            },
                            screenState("누적 37.42km · 섬 2", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(
                                        RecordsEntry(StageReadiness.READY, currentStageNumber = 5),
                                        RecordsHeaderState(2, 3),
                                    ),
                                    flowOf(PagingData.from(sampleRows())),
                                    summary = SummaryState(sampleSummary()),
                                    cumulativeDistance = CumulativeDistanceState(sampleCumulative(37_420.0), runFromMeters = null),
                                    onOpenAlbum = {},
                                    onOpenGrowth = {},
                                    onOpenWeight = {},
                                    modifier = modifier,
                                )
                            },
                            screenState("누적 9,800km · 설원 섬", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(
                                        RecordsEntry(StageReadiness.READY, currentStageNumber = 5),
                                        RecordsHeaderState(2, 3),
                                    ),
                                    flowOf(PagingData.from(sampleRows())),
                                    summary = SummaryState(sampleSummary()),
                                    cumulativeDistance = CumulativeDistanceState(sampleCumulative(9_800_000.0), runFromMeters = null),
                                    onOpenAlbum = {},
                                    onOpenGrowth = {},
                                    onOpenWeight = {},
                                    modifier = modifier,
                                )
                            },
                            screenState("누적 38,000km · 우주 비행", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(
                                        RecordsEntry(StageReadiness.READY, currentStageNumber = 5),
                                        RecordsHeaderState(2, 3),
                                    ),
                                    flowOf(PagingData.from(sampleRows())),
                                    summary = SummaryState(sampleSummary()),
                                    cumulativeDistance = CumulativeDistanceState(sampleCumulative(38_000_000.0), runFromMeters = null),
                                    onOpenAlbum = {},
                                    onOpenGrowth = {},
                                    onOpenWeight = {},
                                    modifier = modifier,
                                )
                            },
                            screenState("새 대상 지남 76→84km (파나마 운하)", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(
                                        RecordsEntry(StageReadiness.READY, currentStageNumber = 5),
                                        RecordsHeaderState(2, 3),
                                    ),
                                    flowOf(PagingData.from(sampleRows())),
                                    summary = SummaryState(sampleSummary()),
                                    cumulativeDistance = CumulativeDistanceState(sampleCumulative(84_000.0), runFromMeters = 76_000.0),
                                    onOpenAlbum = {},
                                    onOpenGrowth = {},
                                    onOpenWeight = {},
                                    modifier = modifier,
                                )
                            },
                            screenState("첫 측정 전 (246:2)", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(RecordsEntry(StageReadiness.NEEDS_FIRST_ASSESSMENT)),
                                    flowOf(PagingData.empty()),
                                    summary = SummaryState(sampleSummary().copy(runCount = 0, splitPaces = emptyList())),
                                    modifier = modifier,
                                )
                            },
                            screenState("첫 측정 전 · 누적 0km 안내", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(RecordsEntry(StageReadiness.NEEDS_FIRST_ASSESSMENT)),
                                    flowOf(PagingData.empty()),
                                    summary = SummaryState(sampleSummary().copy(runCount = 0, splitPaces = emptyList())),
                                    cumulativeDistance = CumulativeDistanceState(CumulativeDistanceCard(0.0, emptyList(), true)),
                                    modifier = modifier,
                                )
                            },
                            screenState("온보딩 전", TopLevelDestination.RECORDS) { modifier ->
                                RecordsListScreen(
                                    RecordsListState(RecordsEntry(StageReadiness.NEEDS_ONBOARDING)),
                                    flowOf(PagingData.empty()),
                                    modifier = modifier,
                                )
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_records_detail,
                    figmaNodes = listOf("243:2"),
                    states =
                        listOf(
                            screenState("기록 유지 통과 · 체감 3 (243:2)") { modifier ->
                                RecordDetailScreen(
                                    RecordDetailState(sampleDetail(), loading = false),
                                    {},
                                    {},
                                    {},
                                    {},
                                    {},
                                    modifier = modifier,
                                )
                            },
                            screenState("불러오는 중") { modifier ->
                                RecordDetailScreen(RecordDetailState(), {}, {}, {}, {}, {}, modifier = modifier)
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_records_album,
                    figmaNodes = listOf("245:2"),
                    states =
                        listOf(
                            screenState("10월 · 11일 (245:2)") { modifier ->
                                AlbumScreen(sampleAlbum(), {}, {}, {}, {}, modifier = modifier)
                            },
                            screenState("기록 없는 달") { modifier ->
                                val month = YearMonth.of(2026, 11)
                                AlbumScreen(
                                    AlbumState(
                                        AlbumSelection(month),
                                        AlbumMonth(month, emptyList()),
                                        canGoNext = false,
                                        latestMonth = month.minusMonths(1),
                                    ),
                                    {},
                                    {},
                                    {},
                                    {},
                                    modifier = modifier,
                                )
                            },
                        ),
                ),
            ),
    )

private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))

private fun sampleRows(): List<RecordListItem> {
    val rows =
        listOf(
            Triple(LocalDate.of(2026, 10, 20), RunKind.MAINTENANCE, RecordVerdict.PASSED) to (2_560.0 to 1_204_000L),
            Triple(LocalDate.of(2026, 10, 19), RunKind.MAINTENANCE, RecordVerdict.PASSED) to (2_530.0 to 1_202_000L),
            Triple(LocalDate.of(2026, 10, 17), RunKind.CHALLENGE, RecordVerdict.PASSED) to (2_550.0 to 1_206_000L),
        )
    return rows.mapIndexed { index, (meta, values) ->
        val (date, kind, judgement) = meta
        RecordListItem(
            runId = id(index + 1),
            startedAt = date.atTime(7, 12).atZone(SEOUL).toInstant(),
            localDate = date,
            kind = kind,
            distanceMeters = values.first,
            movingMs = values.second,
            isNewResult = false,
            notUploaded = false,
            assessment = null,
            verdict = judgement,
            promoted = kind == RunKind.CHALLENGE && judgement == RecordVerdict.PASSED,
            zoneId = SEOUL,
        )
    }
}

private val SEOUL = ZoneId.of("Asia/Seoul")
private val WEEK = LocalDate.of(2026, 10, 19)

private fun sampleSummary() =
    WeeklySummary(
        window = LocalDateRange(WEEK.minusDays(5), WEEK.plusDays(1)),
        runCount = 4,
        avgDistanceMeters = 2_480.0,
        avgMovingMs = 1_173_000.0,
        aggregatePaceSecPerKm = 470.0,
        weightedCadenceSpm = 166.0,
        cadenceValidMs = 4_000_000,
        splitPaces = listOf(SplitPaceAverage(0, 472.0, 4), SplitPaceAverage(1, 469.0, 4), SplitPaceAverage(2, 483.0, 2)),
        weekStart = WEEK,
        dailyDistances = (0L..6L).map { DailyDistance(WEEK.plusDays(it), listOf(2_530.0, 2_560.0).getOrElse(it.toInt()) { 0.0 }) },
        weeklyCompleted = 2,
        weeklyTarget = 3,
        weeklyCaloriesKcal = 336.0,
        caloriesMissingCount = 0,
        defaultWeightUsed = false,
    )

private fun sampleCumulative(meters: Double): CumulativeDistanceCard {
    val trench = ComparisonTargetCatalog.find("MARIANA_TRENCH")!!
    val everest = ComparisonTargetCatalog.find("EVEREST")!!
    return CumulativeDistanceCard(meters, listOf(trench, everest).map { ComparisonPhraseFormatter.format(meters, it) }, false)
}

private fun sampleDetail(): RecordDetail {
    val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
    val run = fixture.foundation.runs.last { it.kind.isStageRun }
    val date = LocalDate.of(2026, 10, 20)
    return RecordDetail(
        runId = run.id,
        startedAt = date.atTime(7, 12).atZone(SEOUL).toInstant(),
        kind = RunKind.MAINTENANCE,
        startConditions =
            run.start.copy(
                currentStageNumber = 5,
                selectedStageNumber = 5,
                challengeStageNumber = null,
                challengeGoal = null,
                targetPace = PaceRange(455.0, 485.0),
                localDate = date,
            ),
        goalSnapshot = run.goalSnapshot,
        distanceMeters = 2_560.0,
        elapsedMs = 1_204_000,
        movingMs = 1_204_000,
        averagePaceSecPerKm = 470.0,
        splits = listOf(Split(0, 1_000.0, 472_000, 472.0), Split(1, 1_000.0, 469_000, 469.0), Split(2, 560.0, 265_000, 478.0)),
        stepCount = 3_330,
        cadence = RunCadenceSummary(run.id, 166.0, 1_200_000, 1),
        calories = RecordCalories(168.0, run.start.weightSource),
        durationAxis = null,
        report = run.report?.copy(perceivedExertion = 3),
        judgement = run.judgement.copy(status = JudgementStatus.NOT_APPLICABLE, promotionApplied = false),
        verdict = RecordVerdict.PASSED,
        targetDistance = null,
        feedback =
            FeedbackView.Ready(
                listOf("세 구간 모두 범위 안이었어요. 마지막 구간에서 조금 느려졌으니, 다음엔 2km 지점부터 보폭을 짧게 가져가 보세요."),
                displayOnResult = true,
                generatedAt = date.atTime(7, 40).atZone(SEOUL).toInstant(),
                helpful = false,
            ),
        xpEntries = listOf(RecordXpEntry(RecordXpReason.MAINTENANCE_COMPLETE, 10)),
        assessment = null,
        notUploaded = true,
    )
}

private fun sampleAlbum(): AlbumState {
    val month = YearMonth.of(2026, 10)
    val days = listOf(20, 19, 17, 15, 13, 10, 8, 6, 3, 1)
    val cells =
        days.mapIndexed { index, day ->
            AlbumDayCell(
                month = month,
                localDate = month.atDay(day),
                runIds = if (day == 3) listOf(id(100 + index), id(200 + index)) else listOf(id(100 + index)),
                cardKind = if (day >= 10) AlbumCardKind.PHOTO else AlbumCardKind.AUTO,
                isToday = day == 20,
                stageNumber = 1 + index % 9,
                distanceMeters = 1_800.0 + index * 120,
            )
        }
    return AlbumState(AlbumSelection(month), AlbumMonth(month, cells, photoCards = days.count { it >= 10 }))
}
