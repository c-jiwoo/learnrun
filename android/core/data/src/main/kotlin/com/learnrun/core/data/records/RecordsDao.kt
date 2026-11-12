package com.learnrun.core.data.records

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.entity.run.RunSplitEntity
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordVerdictRule
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

internal const val ALBUM_RUNS_QUERY = """
    SELECT id, start_local_date AS localDate, started_at AS startedAt FROM completed_records
    WHERE user_id = :userId AND start_local_date IN (
        SELECT DISTINCT start_local_date FROM completed_records
        WHERE user_id = :userId AND start_local_date >= :from AND start_local_date < :until
        ORDER BY start_local_date DESC LIMIT 16 OFFSET :offset
    ) ORDER BY start_local_date DESC, started_at ASC, id ASC
"""

data class AlbumRunRow(
    val id: String,
    val localDate: LocalDate,
    val startedAt: Instant,
)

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
            RecordVerdictRule.verdict(
                kind = run.kind,
                judgementStatus = run.judgement.status,
                reportPresent = run.report.ruleVersion != null,
                reportPassed = run.report.passed,
            ),
            promoted = run.judgement.promotionApplied,
            journeyKind = run.start.journeyKind,
            stageNumber = run.start.selectedStageNumber ?: run.start.currentStageNumber,
            zoneId = run.start.zoneId,
        )
}

data class WeeklyCaloriesRow(
    val kcal: Double,
    val missingCount: Int,
    val defaultWeightUsed: Boolean,
)

@Dao
interface RecordsDao {
    @Query(
        """
        SELECT COALESCE(SUM(c.calories_kcal), 0.0) AS kcal,
            COUNT(*) - COUNT(c.calories_kcal) AS missingCount,
            COALESCE(MAX(CASE WHEN c.weight_source = 'DEFAULT' THEN 1 ELSE 0 END), 0) AS defaultWeightUsed
        FROM completed_records r LEFT JOIN run_calorie_estimates c ON c.run_id = r.id
        WHERE r.user_id = :userId AND r.start_belonging_week = :weekStart
    """,
    )
    fun observeWeeklyCalories(
        userId: String,
        weekStart: LocalDate,
    ): Flow<WeeklyCaloriesRow>

    @Query(
        "SELECT DISTINCT substr(start_local_date, 1, 7) FROM completed_records WHERE user_id = :userId ORDER BY substr(start_local_date, 1, 7) DESC",
    )
    fun observeAlbumMonths(userId: String): Flow<List<String>>

    @Query(
        "SELECT DISTINCT start_local_date FROM completed_records WHERE user_id = :userId AND start_local_date >= :from AND start_local_date < :until ORDER BY start_local_date DESC LIMIT 16 OFFSET :offset",
    )
    fun observeAlbumDates(
        userId: String,
        from: LocalDate,
        until: LocalDate,
        offset: Int,
    ): Flow<List<LocalDate>>

    @Query(ALBUM_RUNS_QUERY)
    fun observeAlbumRuns(
        userId: String,
        from: LocalDate,
        until: LocalDate,
        offset: Int,
    ): Flow<List<AlbumRunRow>>

    @Query(ALBUM_RUNS_QUERY)
    suspend fun getAlbumRuns(
        userId: String,
        from: LocalDate,
        until: LocalDate,
        offset: Int,
    ): List<AlbumRunRow>

    @Query(
        "SELECT COUNT(DISTINCT start_local_date) FROM completed_records WHERE user_id = :userId AND start_local_date >= :from AND start_local_date < :until",
    )
    suspend fun countAlbumDays(
        userId: String,
        from: LocalDate,
        until: LocalDate,
    ): Int

    @Transaction
    @Query(
        "SELECT * FROM runs WHERE user_id = :userId AND ended_at IS NOT NULL AND kind IN ('ASSESSMENT', 'CHALLENGE') ORDER BY started_at, id",
    )
    fun observeGrowthRuns(userId: String): Flow<List<GrowthRunRow>>

    @Transaction
    @Query(
        "SELECT * FROM runs WHERE user_id = :userId AND ended_at IS NOT NULL AND start_local_date BETWEEN :from AND :to ORDER BY started_at, id",
    )
    fun observeSevenDayRuns(
        userId: String,
        from: LocalDate,
        to: LocalDate,
    ): Flow<List<SevenDayRunRow>>

    @Transaction
    @Query(
        "SELECT * FROM runs WHERE user_id = :userId AND ended_at IS NOT NULL AND start_local_date BETWEEN :from AND :to ORDER BY started_at, id",
    )
    suspend fun getSevenDayRuns(
        userId: String,
        from: LocalDate,
        to: LocalDate,
    ): List<SevenDayRunRow>

    @Query(
        "SELECT start_local_date AS date, SUM(distance_meters) AS meters FROM completed_records WHERE user_id = :userId AND start_belonging_week = :weekStart GROUP BY start_local_date ORDER BY start_local_date",
    )
    fun observeWeeklyDistances(
        userId: String,
        weekStart: LocalDate,
    ): Flow<List<com.learnrun.core.domain.records.DailyDistance>>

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

/** 요약에서 경로 점·심박·음성 기록은 불러오지 않는다. */
data class SevenDayRunRow(
    @Embedded val run: RunEntity,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val splits: List<RunSplitEntity>,
)

/** 성장세는 경로·센서 표본을 읽지 않고 저장된 목표 거리 실측값과 고정 시간 안 거리(1.6.0)만 추가로 읽는다. */
data class GrowthRunRow(
    @Embedded val run: RunEntity,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val targetDistanceMeasurement: com.learnrun.core.data.db.entity.run.RunTargetDistanceMeasurementEntity?,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val fixedTimeDistanceMeasurement: com.learnrun.core.data.db.entity.run.RunFixedTimeDistanceMeasurementEntity? = null,
)
