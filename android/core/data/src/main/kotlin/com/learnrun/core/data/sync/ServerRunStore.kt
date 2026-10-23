package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.CompletionOrigin

// 서버 run → Room 저장(로그인 뒤 전체 복원·변경분 수신 공용). 바깥 Room 트랜잭션 안에서 부른다.

/** 서버 revision을 Room 동기화 열로 옮긴다. 로컬 revision 열은 [local] 값을 지킨다. */
internal fun RunDto.toSyncColumns(local: RunSyncColumns?): RunSyncColumns =
    (local ?: RunSyncColumns.NEW).copy(
        contractVersion = contractVersion,
        revision = revision,
        updatedAt = updatedAt,
        startRevision = sectionRevisions.start,
        trackingRevision = sectionRevisions.tracking,
        reportRevision = sectionRevisions.report,
        judgementRevision = sectionRevisions.judgement,
    )

internal fun RunDto.sectionRevision(section: RunSection): Long =
    when (section) {
        RunSection.START -> sectionRevisions.start
        RunSection.TRACKING -> sectionRevisions.tracking
        RunSection.REPORT -> sectionRevisions.report
        RunSection.JUDGEMENT -> sectionRevisions.judgement
    }

/** Room이 아는 서버 영역 revision. 아직 서버 값을 받은 적이 없으면 0이다. */
internal fun RunSyncColumns.serverRevision(section: RunSection): Long =
    when (section) {
        RunSection.START -> startRevision
        RunSection.TRACKING -> trackingRevision
        RunSection.REPORT -> reportRevision
        RunSection.JUDGEMENT -> judgementRevision
    } ?: 0

/**
 * [record]를 [sync]와 함께 저장한다. 보충 묶음 적용 여부는 openapi Run에 없어 [previous]의 값을 지킨다.
 * 완료된 run을 이 기기에 처음 저장했으면 true다. 커밋 뒤 RunCompleted(SYNC_RESTORE)를 내는 데 쓴다.
 */
internal suspend fun LearnRunDatabase.saveServerRun(
    record: RunRecord,
    sync: RunSyncColumns,
    previous: RunAggregate?,
    syncState: SyncState = SyncState.SYNCED,
): Boolean {
    val groups = record.supplementedGroups + previous?.run?.supplementedGroups.orEmpty()
    var aggregate = record.copy(syncState = syncState, supplementedGroups = groups).toAggregate(sync)
    // report가 없을 때 열에만 남겨 둔 gapSource(RunRepositoryImpl)는 지운다고 보지 않는다.
    val keptGapSource = previous?.run?.report?.gapSource
    if (record.report == null && keptGapSource != null) {
        aggregate = aggregate.copy(run = aggregate.run.copy(report = aggregate.run.report.copy(gapSource = keptGapSource)))
    }
    runDao().upsertAggregate(aggregate)
    val wasCompleted = previous?.run?.tracking?.endedAt != null
    if (!wasCompleted && !record.inProgress) {
        runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(record.id.toString(), CompletionOrigin.SYNC_RESTORE))
    }
    return !wasCompleted && !record.inProgress
}
