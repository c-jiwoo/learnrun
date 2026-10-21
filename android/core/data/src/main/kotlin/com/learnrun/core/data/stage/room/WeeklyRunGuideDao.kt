package com.learnrun.core.data.stage.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.TypeConverters
import com.learnrun.core.data.db.Converters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

/** 첫 주간 설정은 보존하고 인정 run은 합집합으로만 병합한다. outbox는 호출 측 트랜잭션에 묶는다. */
@Dao
@TypeConverters(Converters::class, WeeklyRunGuideConverters::class)
abstract class WeeklyRunGuideDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertIfAbsent(guide: WeeklyRunGuideEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertRuns(rows: List<WeeklyRunGuideRunEntity>)

    /** 설정·생성 시각·시간대는 갱신 대상에 넣지 않는다. 제안 노출 시각도 지우지 않는다. */
    @Query(
        """
        UPDATE weekly_run_guides
        SET lower_stage_suggested_at = COALESCE(lower_stage_suggested_at, :suggestedAt),
            revision = MAX(revision, :revision), updated_at = MAX(updated_at, :updatedAt)
        WHERE user_id = :userId AND week_start = :weekStart
        """,
    )
    protected abstract suspend fun mergeMetadata(
        userId: String,
        weekStart: LocalDate,
        suggestedAt: Instant?,
        revision: Long,
        updatedAt: Instant,
    )

    @Transaction
    open suspend fun merge(aggregate: WeeklyRunGuideAggregate) {
        val guide = aggregate.guide
        insertIfAbsent(guide)
        addRecognizedRuns(guide.userId, guide.weekStart, aggregate.recognizedRunIds)
        mergeMetadata(guide.userId, guide.weekStart, guide.lowerStageSuggestedAt, guide.revision, guide.updatedAt)
    }

    @Transaction
    open suspend fun addRecognizedRuns(
        userId: String,
        weekStart: LocalDate,
        runIds: Set<String>,
    ) {
        insertRuns(runIds.map { WeeklyRunGuideRunEntity(userId, weekStart, it) })
    }

    @Query(
        """
        UPDATE weekly_run_guides SET lower_stage_suggested_at = :suggestedAt
        WHERE user_id = :userId AND week_start = :weekStart AND lower_stage_suggested_at IS NULL
        """,
    )
    abstract suspend fun markLowerStageSuggested(
        userId: String,
        weekStart: LocalDate,
        suggestedAt: Instant,
    ): Int

    @Transaction
    @Query(WEEK_ROWS_QUERY)
    protected abstract suspend fun getRows(
        userId: String,
        weekStart: LocalDate,
    ): List<WeeklyRunGuideRow>

    @Transaction
    @Query(WEEK_ROWS_QUERY)
    protected abstract fun observeRows(
        userId: String,
        weekStart: LocalDate,
    ): Flow<List<WeeklyRunGuideRow>>

    @Transaction
    @Query(RANGE_ROWS_QUERY)
    protected abstract fun observeRangeRows(
        userId: String,
        from: LocalDate,
        to: LocalDate,
    ): Flow<List<WeeklyRunGuideRow>>

    suspend fun get(
        userId: String,
        weekStart: LocalDate,
    ): WeeklyRunGuideAggregate? =
        getRows(userId, weekStart)
            .toAggregates()
            .singleOrNull()

    fun observe(
        userId: String,
        weekStart: LocalDate,
    ): Flow<WeeklyRunGuideAggregate?> =
        observeRows(userId, weekStart).map {
            it
                .toAggregates()
                .singleOrNull()
        }

    fun observeRange(
        userId: String,
        from: LocalDate,
        to: LocalDate,
    ): Flow<List<WeeklyRunGuideAggregate>> = observeRangeRows(userId, from, to).map { it.toAggregates() }
}

private fun List<WeeklyRunGuideRow>.toAggregates(): List<WeeklyRunGuideAggregate> =
    groupBy { it.guide }
        .map { (guide, rows) ->
            WeeklyRunGuideAggregate(
                guide,
                rows
                    .mapNotNull { it.recognizedRunId }
                    .toSet(),
            )
        }

// Room @Relation은 단일 열로 연결하므로 사용자·주 복합 키는 한 SELECT에서 함께 조인한다.
private const val GUIDE_ROWS_QUERY = """
    SELECT g.*, r.run_id AS recognized_run_id FROM weekly_run_guides AS g
    LEFT JOIN weekly_run_guide_runs AS r ON r.user_id = g.user_id AND r.week_start = g.week_start
"""

private const val WEEK_ROWS_QUERY =
    GUIDE_ROWS_QUERY + """
    WHERE g.user_id = :userId AND g.week_start = :weekStart ORDER BY r.run_id
"""

private const val RANGE_ROWS_QUERY =
    GUIDE_ROWS_QUERY + """
    WHERE g.user_id = :userId AND g.week_start >= :from AND g.week_start <= :to
    ORDER BY g.week_start, r.run_id
"""
