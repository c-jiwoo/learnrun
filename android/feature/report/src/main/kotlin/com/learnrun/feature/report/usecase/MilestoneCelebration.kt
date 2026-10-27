package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.feature.report.navigation.ReportEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

typealias DistanceMilestoneRepository = com.learnrun.core.domain.records.DistanceMilestoneRepository

typealias MilestoneForRun = com.learnrun.core.domain.records.MilestoneForRun

typealias CumulativeDistanceCard = com.learnrun.core.domain.records.CumulativeDistanceCard

typealias ComparisonPhrase = com.learnrun.core.domain.records.ComparisonPhrase

/** 결과 화면에 보일 축하. [shown]을 보이고, [targetKeys]는 보인 뒤 모두 축하 처리할 대상이다. */
data class Celebration(
    val shown: MilestoneForRun,
    val targetKeys: List<String>,
)

/**
 * 비교 대상 축하(FR-011, research 10절). 009 전용 축하 이력·API는 두지 않고 011 이정표의 `celebratedAt`만 쓴다.
 * - 011 기록 목록에서 다시 연 결과(`RECORDS`)는 축하하지 않는다. 종료 직후와 결과 알림("워치만" 첫 열람)만 본다.
 * - `celebratedAt`이 null인 행만 대상이다. 여러 개면 가장 먼 대상 하나를 보인다.
 * - 화면에 보인 직후 [markShown]으로 보이지 않은 대상까지 모두 축하 처리해 다시 뜨지 않게 한다.
 */
class MilestoneCelebration
    @Inject
    constructor(
        private val milestones: DistanceMilestoneRepository,
    ) {
        fun observePending(
            runId: RunId,
            entry: ReportEntry,
        ): Flow<Celebration?> {
            if (entry == ReportEntry.RECORDS) return flowOf(null)
            return milestones.observeForRun(runId).map { rows ->
                val pending = rows.filter { it.celebratedAt == null }
                pending.maxByOrNull { it.distanceMeters }?.let { shown ->
                    Celebration(shown, pending.map { it.targetKey })
                }
            }
        }

        suspend fun find(
            runId: RunId,
            entry: ReportEntry,
        ): Celebration? = observePending(runId, entry).first()

        /** 대상마다 `markCelebrated`를 부른다. 중간에 실패하면 멈추고 그 실패를 돌려준다. */
        suspend fun markShown(
            runId: RunId,
            celebration: Celebration,
        ): DomainResult<Unit> {
            celebration.targetKeys.forEach { key ->
                val marked = milestones.markCelebrated(runId, key)
                if (marked is DomainResult.Failure) return marked
            }
            return DomainResult.Success(Unit)
        }
    }
