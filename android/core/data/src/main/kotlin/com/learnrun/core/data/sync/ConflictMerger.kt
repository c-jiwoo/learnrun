package com.learnrun.core.data.sync

import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.watch.WatchCadenceMerge
import com.learnrun.core.domain.watch.WatchSampleMerge

/** 병합 결과와 서버에 다시 보내야 하는 영역. */
internal data class MergedRun(
    val record: RunRecord,
    val resend: Set<RunSection>,
)

/**
 * 같은 run을 다른 기기가 먼저 바꿨을 때 로컬 원문과 최신 서버 값을 영역별로 합친다(data-model 16절, FR-020·FR-025).
 * - start: 처음 만든 시작 조건이 서버에 있으므로 서버 값을 쓴다.
 * - tracking: 확정 측정값과 최초 피로 평가는 서버 값을 쓰고, 로컬 보충과 심박 기반 재계산만 얹는다.
 * - report: 서버에 있는 값은 확정으로 두고 서버가 비워 둔 필드만 로컬 값으로 채운다(미확정 보충만 허용).
 * - judgement: 서버가 확정했으면 서버 값, 서버가 미확정이고 로컬이 확정했으면 로컬 값이다.
 */
internal object ConflictMerger {
    /**
     * [merge] 영역은 합치고, [keepLocal] 영역은 아직 안 보낸 로컬 값을 그대로 두고, 나머지는 서버 값을 쓴다.
     * 보충 묶음 적용 여부는 로컬 값을 지킨다.
     */
    fun merge(
        local: RunRecord,
        server: RunRecord,
        merge: Set<RunSection>,
        keepLocal: Set<RunSection> = emptySet(),
    ): MergedRun {
        var record = server.copy(supplementedGroups = local.supplementedGroups, syncState = local.syncState)
        val resend = mutableSetOf<RunSection>()
        keepLocal.forEach { record = record.with(it, local) }

        if (RunSection.TRACKING in merge) {
            val (tracking, changed) = mergeTracking(local, server)
            record = record.copy(tracking = tracking)
            if (changed) resend += RunSection.TRACKING
        }
        if (RunSection.REPORT in merge) {
            val report = mergeReport(local.report, server.report)
            record = record.copy(report = report)
            if (report != server.report) resend += RunSection.REPORT
        }
        if (RunSection.JUDGEMENT in merge) {
            val localWins = server.judgement.status == JudgementStatus.PENDING && local.judgement.status != JudgementStatus.PENDING
            record = record.copy(judgement = if (localWins) local.judgement else server.judgement)
            if (localWins) resend += RunSection.JUDGEMENT
        }
        // start는 서버 값을 그대로 둔다.
        return MergedRun(record, resend)
    }

    private fun mergeTracking(
        local: RunRecord,
        server: RunRecord,
    ): Pair<Tracking, Boolean> {
        val mine = local.tracking
        val theirs = server.tracking
        return when {
            // 서버가 아직 진행 중이면 로컬 값을 보낸다. 로컬도 진행 중이면 종료 뒤에 나간다.
            theirs.inProgress -> mine to true

            // 다른 기기가 먼저 끝냈으면 그 값이 확정이다.
            mine.inProgress -> theirs to false

            else -> overlaySupplements(local, theirs)
        }
    }

    private fun overlaySupplements(
        local: RunRecord,
        theirs: Tracking,
    ): Pair<Tracking, Boolean> {
        val mine = local.tracking
        var merged = theirs
        if (TrackingSupplementGroup.GAP in local.supplementedGroups && theirs.gapSplits.isEmpty() && mine.gapSplits.isNotEmpty()) {
            merged = merged.copy(gapSplits = mine.gapSplits)
        }
        // FATIGUE 평가는 보충 전까지 비어 있다. 서버에 평가가 있으면 다른 기기가 먼저 보충한 것이라 서버는 다시 받지 않는다.
        if (TrackingSupplementGroup.FATIGUE in local.supplementedGroups && theirs.fatigueEvaluation == null &&
            mine.fatigueEvaluation != null
        ) {
            merged = merged.copy(fatigueSignals = mine.fatigueSignals, fatigueEvaluation = mine.fatigueEvaluation)
        }
        // 심박 보충은 기기마다 따로 더할 수 있어 양쪽 표본을 합친다. 서버에 없는 표본이 있으면 다시 보낸다.
        val mineHeartRates = mine.heartRateSamples
        if (TrackingSupplementGroup.HEART_RATE in local.supplementedGroups && mineHeartRates != null) {
            merged = merged.copy(heartRateSamples = WatchSampleMerge.union(theirs.heartRateSamples.orEmpty(), mineHeartRates))
            merged = merged.copy(intervals = withLocalHeartRateRatios(theirs.intervals, mine.intervals))
        }
        // 케이던스 보충도 기기마다 따로 더할 수 있어 양쪽 표본을 합친다.
        if (TrackingSupplementGroup.CADENCE in local.supplementedGroups) {
            merged = merged.copy(cadenceSamples = WatchCadenceMerge.union(theirs.cadenceSamples, mine.cadenceSamples))
        }
        val serverEvaluation = theirs.fatigueEvaluation
        val localEvaluation = mine.fatigueEvaluation
        // 411: 같은 최초 평가·심박 집합으로 계산한 결과만 보존한다. 다른 기기 표본이 추가됐다면 오래된 재계산을 얹지 않는다.
        if (TrackingSupplementGroup.HEART_RATE in local.supplementedGroups &&
            serverEvaluation != null && localEvaluation != null && !mineHeartRates.isNullOrEmpty() &&
            serverEvaluation.withHeartRateFrom(localEvaluation) == localEvaluation &&
            merged.heartRateSamples == WatchSampleMerge.union(emptyList(), mineHeartRates) &&
            theirs.fatigueSignals.filterNot { it.kind == FatigueSignalKind.DRIFT } ==
            mine.fatigueSignals.filterNot { it.kind == FatigueSignalKind.DRIFT }
        ) {
            merged =
                merged.copy(
                    fatigueEvaluation = localEvaluation,
                    fatigueSignals = if (serverEvaluation.evaluated) mine.fatigueSignals else theirs.fatigueSignals,
                )
        }
        return merged to (merged != theirs)
    }

    /**
     * 007이 이 기기에서 다시 계산한 구간 심박 비율. 서버 구간과 비율 밖의 값이 같고 서버 비율이 비어 있을 때만 로컬 값을 얹는다.
     * 구간이 맞지 않으면 서버 값을 그대로 둔다.
     */
    private fun withLocalHeartRateRatios(
        theirs: List<Interval>?,
        mine: List<Interval>?,
    ): List<Interval>? {
        if (theirs == null || mine == null || theirs.size != mine.size) return theirs
        return theirs.zip(mine).map { (server, local) ->
            val sameInterval = server.copy(inHeartRateRangeRatio = null) == local.copy(inHeartRateRangeRatio = null)
            if (sameInterval && server.inHeartRateRangeRatio == null && local.inHeartRateRangeRatio != null) local else server
        }
    }

    @Suppress("DEPRECATION")
    private fun mergeReport(
        local: Report?,
        server: Report?,
    ): Report? {
        if (server == null || local == null) return server ?: local
        return server.copy(
            perceivedExertion = server.perceivedExertion ?: local.perceivedExertion,
            inRangeTimeRatio = server.inRangeTimeRatio ?: local.inRangeTimeRatio,
            splitPaceVariationSecPerKm = server.splitPaceVariationSecPerKm ?: local.splitPaceVariationSecPerKm,
            splitPaceCv = server.splitPaceCv ?: local.splitPaceCv,
            passed = server.passed ?: local.passed,
            calories = server.calories ?: local.calories,
            targetDistanceMeasurement = server.targetDistanceMeasurement ?: local.targetDistanceMeasurement,
            recommendation = server.recommendation ?: local.recommendation,
            improvement = server.improvement ?: local.improvement,
            gapSource = server.gapSource ?: local.gapSource,
            elevationProfile = server.elevationProfile ?: local.elevationProfile,
        )
    }

    private fun RunRecord.with(
        section: RunSection,
        from: RunRecord,
    ): RunRecord =
        when (section) {
            RunSection.START -> {
                copy(
                    kind = from.kind,
                    goalSnapshot = from.goalSnapshot,
                    mode = from.mode,
                    startedAt = from.startedAt,
                    start = from.start,
                    phonePosition = from.phonePosition,
                    checkIn = from.checkIn,
                )
            }

            RunSection.TRACKING -> {
                copy(tracking = from.tracking)
            }

            RunSection.REPORT -> {
                copy(report = from.report)
            }

            RunSection.JUDGEMENT -> {
                copy(judgement = from.judgement)
            }
        }
}
