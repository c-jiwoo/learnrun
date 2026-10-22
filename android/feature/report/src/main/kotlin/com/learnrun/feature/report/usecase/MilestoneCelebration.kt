package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.feature.report.navigation.ReportEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant
import javax.inject.Inject

/** 011 누적 거리 이정표 한 줄(011 contracts/android-records.md `MilestoneForRun`). */
data class MilestoneForRun(
    val targetKey: String,
    val targetName: String,
    val distanceMeters: Double,
    val celebratedAt: Instant?,
)

/**
 * 011 이정표 port 중 009가 쓰는 부분(011 contracts/android-records.md). 011 T005가 `core/domain/records`에 만들면 그쪽으로 바꾼다.
 * 이정표 행은 011이 `RunCompleted`(`LOCAL_FINISH`·`WATCH_TRANSFER`)를 받아 만들고, 009는 `celebratedAt`만 채운다.
 * [markCelebrated]는 011 sync(`MARK_CELEBRATED`)로 서버에 보낸다.
 */
interface DistanceMilestoneRepository {
    fun observeForRun(runId: RunId): Flow<List<MilestoneForRun>>

    suspend fun markCelebrated(
        runId: RunId,
        targetKey: String,
    ): DomainResult<Unit>
}

/** 결과 화면에 보일 축하. [shown]을 보이고, [targetKeys]는 보인 뒤 모두 축하 처리할 대상이다. */
data class Celebration(
    val shown: MilestoneForRun,
    val targetKeys: List<String>,
)

/**
 * 비교 대상 축하(FR-033, research 10절). 009 전용 축하 이력·API는 두지 않고 011 이정표의 `celebratedAt`만 쓴다.
 * - 011 기록 목록에서 다시 연 결과(`RECORDS`)는 축하하지 않는다. 종료 직후와 결과 알림("워치만" 첫 열람)만 본다.
 * - `celebratedAt`이 null인 행만 대상이다. 여러 개면 가장 먼 대상 하나를 보인다.
 * - 화면에 보인 직후 [markShown]으로 보이지 않은 대상까지 모두 축하 처리해 다시 뜨지 않게 한다.
 */
class MilestoneCelebration
    @Inject
    constructor(
        private val milestones: DistanceMilestoneRepository,
    ) {
        suspend fun find(
            runId: RunId,
            entry: ReportEntry,
        ): Celebration? {
            if (entry == ReportEntry.RECORDS) return null
            val pending = milestones.observeForRun(runId).first().filter { it.celebratedAt == null }
            val shown = pending.maxByOrNull { it.distanceMeters } ?: return null
            return Celebration(shown, pending.map { it.targetKey })
        }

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
