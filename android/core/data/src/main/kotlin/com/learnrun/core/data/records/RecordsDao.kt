package com.learnrun.core.data.records

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Transaction
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordListItem
import kotlinx.coroutines.flow.Flow

/** 측정은 run_id unique, 예약은 단일값 하위 query여서 run당 한 행을 유지한다. */
internal const val RECORD_LIST_QUERY = """
    SELECT r.*, NOT EXISTS (SELECT 1 FROM run_result_views v WHERE v.run_id = r.id) AS is_new_result,
        m.type AS measurement_type, m.valid AS measurement_valid, m.invalid_reason AS measurement_invalid_reason,
        m.perceived_exertion AS measurement_perceived_exertion,
        (SELECT lr.choice FROM ladder_reservations lr
         WHERE lr.measurement_id = m.id AND lr.user_id = r.user_id
         ORDER BY lr.selected_at DESC, lr.id DESC LIMIT 1) AS ladder_choice
    FROM completed_records r
    LEFT JOIN measurement_results m ON m.run_id = r.id AND m.user_id = r.user_id
    WHERE r.user_id = :userId
"""

data class RecordListRow(
    @Embedded val run: RunEntity,
    @ColumnInfo(name = "is_new_result") val isNewResult: Boolean,
    @ColumnInfo(name = "measurement_type") val measurementType: MeasurementType?,
    @ColumnInfo(name = "measurement_valid") val measurementValid: Boolean?,
    @ColumnInfo(name = "measurement_invalid_reason") val measurementInvalidReason: String?,
    @ColumnInfo(name = "ladder_choice") val ladderChoice: LadderChoice?,
    @ColumnInfo(name = "measurement_perceived_exertion") val measurementPerceivedExertion: Int?,
) {
    fun assessment(): RecordAssessment? =
        if (run.kind == RunKind.ASSESSMENT && measurementType != null && measurementValid != null) {
            RecordAssessment(measurementType, measurementValid, measurementInvalidReason, ladderChoice, measurementPerceivedExertion)
        } else {
            null
        }

    fun toDomain(): RecordListItem =
        RecordListItem(
            run.id.toId(),
            run.startedAt,
            run.start.localDate,
            run.kind,
            run.tracking.distanceMeters,
            run.tracking.movingMs,
            isNewResult,
            run.syncState != SyncState.SYNCED,
            assessment(),
            run.judgement.status,
        )
}

@Dao
interface RecordsDao {
    @Query(RECORD_LIST_QUERY + " ORDER BY r.started_at DESC, r.id DESC")
    fun pagedList(userId: String): PagingSource<Int, RecordListRow>

    @Query(RECORD_LIST_QUERY + " AND r.id = :runId")
    suspend fun getItem(
        userId: String,
        runId: String,
    ): RecordListRow?

    @Transaction
    @Query("SELECT * FROM runs WHERE user_id = :userId AND id = :runId AND ended_at IS NOT NULL")
    fun observeDetail(
        userId: String,
        runId: String,
    ): Flow<RunAggregate?>
}
