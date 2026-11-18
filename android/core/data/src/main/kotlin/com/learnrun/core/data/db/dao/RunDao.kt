package com.learnrun.core.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.run.CheckInEntity
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunCalorieEstimateEntity
import com.learnrun.core.data.db.entity.run.RunElevationProfileEntity
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.entity.run.RunFatigueEvaluationEntity
import com.learnrun.core.data.db.entity.run.RunFixedTimeDistanceMeasurementEntity
import com.learnrun.core.data.db.entity.run.RunHeartRateSampleEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import com.learnrun.core.data.db.entity.run.RunRoutePointEntity
import com.learnrun.core.data.db.entity.run.RunSegmentEntity
import com.learnrun.core.data.db.entity.run.RunSignalEntity
import com.learnrun.core.data.db.entity.run.RunSplitEntity
import com.learnrun.core.data.db.entity.run.RunTargetDistanceMeasurementEntity
import com.learnrun.core.data.db.entity.run.RunVoiceLogEntity
import com.learnrun.core.data.db.entity.run.RunWeatherEntity
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

/**
 * run aggregate DAO. 본체 열만 바꿀 때는 [upsertRun], 하위 표까지 바꿀 때는 [upsertAggregate]를 쓴다.
 * outbox와 묶으려면 바깥에서 `withTransaction`으로 감싼다.
 */
@Dao
abstract class RunDao {
    // REPLACE는 행을 지웠다 다시 넣어 하위 표가 CASCADE로 지워지므로 upsert를 쓴다.
    @Upsert
    abstract suspend fun upsertRun(run: RunEntity)

    @Query("SELECT * FROM runs WHERE id = :id")
    abstract suspend fun getRun(id: String): RunEntity?

    /** 충돌 복구의 승급 근거만 읽는다. tracking·report 하위 표 전체는 불러오지 않는다. */
    @Query(
        """
        SELECT * FROM runs
        WHERE user_id = :userId AND start_ladder_id = :ladderId
          AND start_challenge_stage_number = :stageNumber AND finalized_at = :finalizedAt
        """,
    )
    abstract suspend fun promotionEvidence(
        userId: String,
        ladderId: String,
        stageNumber: Int,
        finalizedAt: Instant,
    ): List<RunEntity>

    @Transaction
    @Query("SELECT * FROM runs WHERE id = :id")
    abstract suspend fun getAggregate(id: String): RunAggregate?

    @Transaction
    @Query(
        """
        SELECT * FROM runs WHERE user_id = :userId AND kind = 'CHALLENGE'
          AND judgement_status = 'PASSED' AND ended_at <= :now
          AND (finalized_at IS NULL OR finalized_at <= :now)
        ORDER BY ended_at DESC, id DESC LIMIT 1
        """,
    )
    abstract suspend fun latestPassedChallenge(
        userId: String,
        now: Instant,
    ): RunAggregate?

    /**
     * 004 목표 변경 "해 본 고정값"(research §9) 후보. 끝난 기록 중 쉬지 않고 달린 시간이 가장 긴 것이다.
     * 연속 값을 저장하지 않은 기록은 전체 이동 시간으로 본다.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM runs WHERE user_id = :userId AND ended_at IS NOT NULL AND ended_at <= :now
          AND moving_ms > 0 AND distance_meters > 0
        ORDER BY COALESCE(max_continuous_moving_ms, moving_ms) DESC, id DESC LIMIT 1
        """,
    )
    abstract suspend fun longestContinuousTime(
        userId: String,
        now: Instant,
    ): RunAggregate?

    /** 같은 후보 중 쉬지 않고 달린 거리가 가장 긴 기록. 연속 거리가 없으면 연속 시간 비율로 나눈 전체 거리다. */
    @Transaction
    @Query(
        """
        SELECT * FROM runs WHERE user_id = :userId AND ended_at IS NOT NULL AND ended_at <= :now
          AND moving_ms > 0 AND distance_meters > 0
        ORDER BY COALESCE(
          max_continuous_distance_meters,
          distance_meters * COALESCE(max_continuous_moving_ms, moving_ms) / moving_ms
        ) DESC, id DESC LIMIT 1
        """,
    )
    abstract suspend fun longestContinuousDistance(
        userId: String,
        now: Instant,
    ): RunAggregate?

    /** 004 다음 목표 정하기 근거(FR-039). 여정 마지막 단계를 대상으로 통과해 승급까지 반영된 도전 중 가장 늦게 끝난 것이다. */
    @Transaction
    @Query(
        """
        SELECT * FROM runs WHERE user_id = :userId AND kind = 'CHALLENGE' AND start_ladder_id = :ladderId
          AND start_challenge_stage_number = :stageNumber AND judgement_status = 'PASSED' AND promotion_applied = 1
          AND ended_at IS NOT NULL
        ORDER BY ended_at DESC, id DESC LIMIT 1
        """,
    )
    abstract suspend fun clearedStage(
        userId: String,
        ladderId: String,
        stageNumber: Int,
    ): RunAggregate?

    /** 종료된 미확정 기록만 id 순서로 훑는다. report 대기 기록이 다음 페이지를 막지 않는다. */
    @Query(
        """
        SELECT id FROM runs
        WHERE user_id = :userId AND ended_at IS NOT NULL AND judgement_status = 'PENDING'
          AND (:afterId IS NULL OR id > :afterId)
        ORDER BY id LIMIT :limit
        """,
    )
    abstract suspend fun pendingJudgementIds(
        userId: String,
        afterId: String?,
        limit: Int,
    ): List<String>

    /**
     * 009 종료 처리가 끝나지 않은 기록. 종료됐는데 report가 로컬에도 서버에도 없다(report_rule_version·report_revision이 null).
     * 앱 시작 마무리(PendingReportStartup)가 종료 시각 순서로 다시 처리한다.
     */
    @Query(
        """
        SELECT id FROM runs
        WHERE user_id = :userId AND ended_at IS NOT NULL AND report_rule_version IS NULL AND report_revision IS NULL
        ORDER BY ended_at, id
        """,
    )
    abstract suspend fun endedWithoutReportIds(userId: String): List<String>

    @Transaction
    @Query("SELECT * FROM runs WHERE id = :id")
    abstract fun observeAggregate(id: String): Flow<RunAggregate?>

    /** startedAt 내림차순 keyset 페이지. localDate는 ISO TEXT라 문자열 비교로 범위를 거른다. */
    @Transaction
    @Query(
        """
        SELECT * FROM runs
        WHERE kind IN (:kinds)
          AND (:fromLocalDate IS NULL OR start_local_date >= :fromLocalDate)
          AND (:toLocalDate IS NULL OR start_local_date <= :toLocalDate)
          AND (:beforeStartedAt IS NULL OR started_at < :beforeStartedAt)
        ORDER BY started_at DESC, id DESC
        LIMIT :limit
        """,
    )
    abstract suspend fun loadPage(
        kinds: List<RunKind>,
        fromLocalDate: LocalDate?,
        toLocalDate: LocalDate?,
        beforeStartedAt: Instant?,
        limit: Int,
    ): List<RunAggregate>

    @Transaction
    @Query(
        """
        SELECT * FROM runs
        WHERE kind IN (:kinds)
          AND (:fromLocalDate IS NULL OR start_local_date >= :fromLocalDate)
          AND (:toLocalDate IS NULL OR start_local_date <= :toLocalDate)
          AND (:beforeStartedAt IS NULL OR started_at < :beforeStartedAt
            OR (started_at = :beforeStartedAt AND :beforeId IS NOT NULL AND id < :beforeId))
        ORDER BY started_at DESC, id DESC
        LIMIT :limit
        """,
    )
    abstract fun observePage(
        kinds: List<RunKind>,
        fromLocalDate: LocalDate?,
        toLocalDate: LocalDate?,
        beforeStartedAt: Instant?,
        limit: Int,
        beforeId: String? = null,
    ): Flow<List<RunAggregate>>

    // observePage와 같은 조건·순서에서 열쇠만 읽는다. @Relation 본문을 읽지 않는다.
    @Query(
        """
        SELECT id, started_at FROM runs
        WHERE kind IN (:kinds)
          AND (:fromLocalDate IS NULL OR start_local_date >= :fromLocalDate)
          AND (:toLocalDate IS NULL OR start_local_date <= :toLocalDate)
          AND (:beforeStartedAt IS NULL OR started_at < :beforeStartedAt
            OR (started_at = :beforeStartedAt AND :beforeId IS NOT NULL AND id < :beforeId))
        ORDER BY started_at DESC, id DESC
        LIMIT :limit
        """,
    )
    abstract fun observePageKeys(
        kinds: List<RunKind>,
        fromLocalDate: LocalDate?,
        toLocalDate: LocalDate?,
        beforeStartedAt: Instant?,
        limit: Int,
        beforeId: String? = null,
    ): Flow<List<RunKeyRow>>

    @Query("DELETE FROM runs WHERE id = :id")
    abstract suspend fun deleteRun(id: String)

    @Query("UPDATE runs SET sync_state = :state WHERE id = :id")
    abstract suspend fun updateSyncState(
        id: String,
        state: SyncState,
    )

    /**
     * run 영역 outbox 행은 모두 ack됐는데 등록 종류 행(010 반응)만 남아 PENDING에 묶인 run을 SYNCED로 되돌린다. 이전 버전의 ack 판정이
     * 등록 종류 행까지 세어 생긴 상태다. run 영역 행이 하나라도 남았거나 등록 종류 행이 없는 run은 건드리지 않는다.
     */
    @Query(
        "UPDATE runs SET sync_state = 'SYNCED' WHERE sync_state = 'PENDING' " +
            "AND NOT EXISTS (SELECT 1 FROM outbox o WHERE o.entity_id = runs.id AND o.kind = 'RUN') " +
            "AND EXISTS (SELECT 1 FROM outbox o WHERE o.entity_id = runs.id AND o.kind = 'REGISTERED')",
    )
    abstract suspend fun markSyncedWithoutRunOutbox(): Int

    /** 전송 중에 프로세스가 죽어 남은 SYNCING을 되돌린다(data-model 16절). */
    @Query("UPDATE runs SET sync_state = 'PENDING' WHERE sync_state = 'SYNCING'")
    abstract suspend fun recoverSyncing(): Int

    @Upsert
    abstract suspend fun upsertCheckIn(checkIn: CheckInEntity)

    @Query("DELETE FROM check_ins WHERE run_id = :runId")
    abstract suspend fun deleteCheckIn(runId: String)

    /** 본체와 하위 표를 aggregate 값으로 바꾼다. 빠진 하위 행은 지운다. */
    @Transaction
    open suspend fun upsertAggregate(aggregate: RunAggregate) {
        val runId = aggregate.run.id
        upsertRun(aggregate.run)
        deleteCheckIn(runId)
        aggregate.checkIn?.let { upsertCheckIn(it) }
        replaceTracking(aggregate)
        replaceSupplements(aggregate)
    }

    /** tracking 하위 표(시계열·신호·음성·1.1.0 구간·피로 판정)만 바꾼다. */
    @Transaction
    open suspend fun replaceTracking(aggregate: RunAggregate) {
        val runId = aggregate.run.id
        deleteRoutePoints(runId)
        insertRoutePoints(aggregate.routePoints)
        deleteSplits(runId)
        insertSplits(aggregate.splits)
        deleteCadenceSamples(runId)
        insertCadenceSamples(aggregate.cadenceSamples)
        deleteHeartRateSamples(runId)
        insertHeartRateSamples(aggregate.heartRateSamples)
        deletePauses(runId)
        insertPauses(aggregate.pauses)
        deleteWeather(runId)
        insertWeather(aggregate.weather)
        deleteSegments(runId)
        insertSegments(aggregate.segments)
        deleteSignals(runId)
        insertSignals(aggregate.signals)
        deleteVoiceLogs(runId)
        insertVoiceLogs(aggregate.voiceLogs)
        deleteFatigueEvaluation(runId)
        aggregate.fatigueEvaluation?.let { insertFatigueEvaluation(it) }
    }

    /**
     * 진행 중 tracking 추가 저장의 기준 aggregate(S15P31E104-296). 경로 점·케이던스·심박은 이번에 넣을 seq 범위와
     * 그 바로 앞뒤 행만 읽는다. 나머지 하위 표는 작아서 모두 읽는다. 범위가 null이면 그 시계열은 읽지 않는다.
     */
    @Transaction
    open suspend fun getAppendBase(
        id: String,
        routeSeqs: IntRange?,
        cadenceSeqs: IntRange?,
        heartRateSeqs: IntRange?,
    ): RunAggregate? {
        val run = getRun(id) ?: return null
        return RunAggregate(
            run = run,
            checkIn = getCheckIn(id),
            routePoints = routeSeqs?.let { routePointsAround(id, it.first, it.last) }.orEmpty(),
            splits = getSplits(id),
            cadenceSamples = cadenceSeqs?.let { cadenceSamplesAround(id, it.first, it.last) }.orEmpty(),
            heartRateSamples = heartRateSeqs?.let { heartRateSamplesAround(id, it.first, it.last) }.orEmpty(),
            pauses = getPauses(id),
            weather = getWeather(id),
            segments = getSegments(id),
            signals = getSignals(id),
            voiceLogs = getVoiceLogs(id),
            calorieEstimate = getCalorieEstimate(id),
            targetDistanceMeasurement = getTargetDistanceMeasurement(id),
            fixedTimeDistanceMeasurement = getFixedTimeDistanceMeasurement(id),
            fatigueEvaluation = getFatigueEvaluation(id),
            elevationProfile = getElevationProfile(id),
        )
    }

    /**
     * 진행 중 tracking patch를 저장한다. [aggregate]는 [getAppendBase]에 patch를 합친 값이다.
     * 경로 점·케이던스·심박은 든 행만 seq 기준으로 덮어쓰고, 나머지 tracking 하위 표는 통째로 바꾼다.
     * 저장 비용이 누적 점 수에 비례하지 않게 하려는 것이라 report 하위 표와 피로 판정은 건드리지 않는다.
     */
    @Transaction
    open suspend fun appendTracking(aggregate: RunAggregate) {
        val runId = aggregate.run.id
        upsertRun(aggregate.run)
        insertRoutePoints(aggregate.routePoints)
        insertCadenceSamples(aggregate.cadenceSamples)
        insertHeartRateSamples(aggregate.heartRateSamples)
        deleteSplits(runId)
        insertSplits(aggregate.splits)
        deletePauses(runId)
        insertPauses(aggregate.pauses)
        deleteWeather(runId)
        insertWeather(aggregate.weather)
        deleteSegments(runId)
        insertSegments(aggregate.segments)
        deleteSignals(runId)
        insertSignals(aggregate.signals)
        deleteVoiceLogs(runId)
        insertVoiceLogs(aggregate.voiceLogs)
    }

    // 범위 앞뒤 한 행까지 읽어 seq 순서 검증이 저장된 이웃과도 이어지게 한다.
    @Query(
        """
        SELECT * FROM run_route_points WHERE run_id = :runId
          AND seq >= IFNULL((SELECT MAX(seq) FROM run_route_points WHERE run_id = :runId AND seq < :from), :from)
          AND seq <= IFNULL((SELECT MIN(seq) FROM run_route_points WHERE run_id = :runId AND seq > :to), :to)
        """,
    )
    abstract suspend fun routePointsAround(
        runId: String,
        from: Int,
        to: Int,
    ): List<RunRoutePointEntity>

    @Query(
        """
        SELECT * FROM run_cadence_samples WHERE run_id = :runId
          AND seq >= IFNULL((SELECT MAX(seq) FROM run_cadence_samples WHERE run_id = :runId AND seq < :from), :from)
          AND seq <= IFNULL((SELECT MIN(seq) FROM run_cadence_samples WHERE run_id = :runId AND seq > :to), :to)
        """,
    )
    abstract suspend fun cadenceSamplesAround(
        runId: String,
        from: Int,
        to: Int,
    ): List<RunCadenceSampleEntity>

    @Query(
        """
        SELECT * FROM run_heart_rate_samples WHERE run_id = :runId
          AND seq >= IFNULL((SELECT MAX(seq) FROM run_heart_rate_samples WHERE run_id = :runId AND seq < :from), :from)
          AND seq <= IFNULL((SELECT MIN(seq) FROM run_heart_rate_samples WHERE run_id = :runId AND seq > :to), :to)
        """,
    )
    abstract suspend fun heartRateSamplesAround(
        runId: String,
        from: Int,
        to: Int,
    ): List<RunHeartRateSampleEntity>

    @Query("SELECT * FROM check_ins WHERE run_id = :runId")
    abstract suspend fun getCheckIn(runId: String): CheckInEntity?

    @Query("SELECT * FROM run_splits WHERE run_id = :runId")
    abstract suspend fun getSplits(runId: String): List<RunSplitEntity>

    @Query("SELECT * FROM run_pauses WHERE run_id = :runId")
    abstract suspend fun getPauses(runId: String): List<RunPauseEntity>

    @Query("SELECT * FROM run_weather WHERE run_id = :runId")
    abstract suspend fun getWeather(runId: String): List<RunWeatherEntity>

    @Query("SELECT * FROM run_segments WHERE run_id = :runId")
    abstract suspend fun getSegments(runId: String): List<RunSegmentEntity>

    @Query("SELECT * FROM run_signals WHERE run_id = :runId")
    abstract suspend fun getSignals(runId: String): List<RunSignalEntity>

    @Query("SELECT * FROM run_voice_logs WHERE run_id = :runId")
    abstract suspend fun getVoiceLogs(runId: String): List<RunVoiceLogEntity>

    @Query("SELECT * FROM run_calorie_estimates WHERE run_id = :runId")
    abstract suspend fun getCalorieEstimate(runId: String): RunCalorieEstimateEntity?

    @Query("SELECT * FROM run_target_distance_measurements WHERE run_id = :runId")
    abstract suspend fun getTargetDistanceMeasurement(runId: String): RunTargetDistanceMeasurementEntity?

    @Query("SELECT * FROM run_fixed_time_distance_measurements WHERE run_id = :runId")
    abstract suspend fun getFixedTimeDistanceMeasurement(runId: String): RunFixedTimeDistanceMeasurementEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertFixedTimeDistanceMeasurement(row: RunFixedTimeDistanceMeasurementEntity)

    @Query("DELETE FROM run_fixed_time_distance_measurements WHERE run_id = :runId")
    abstract suspend fun deleteFixedTimeDistanceMeasurement(runId: String)

    @Query("SELECT * FROM run_fatigue_evaluations WHERE run_id = :runId")
    abstract suspend fun getFatigueEvaluation(runId: String): RunFatigueEvaluationEntity?

    @Query("SELECT * FROM run_elevation_profiles WHERE run_id = :runId")
    abstract suspend fun getElevationProfile(runId: String): RunElevationProfileEntity?

    /** report 하위 표(칼로리·목표 거리 실측·1.1.0 고도 프로필)만 바꾼다. */
    @Transaction
    open suspend fun replaceSupplements(aggregate: RunAggregate) {
        val runId = aggregate.run.id
        deleteCalorieEstimate(runId)
        aggregate.calorieEstimate?.let { insertCalorieEstimate(it) }
        deleteTargetDistanceMeasurement(runId)
        aggregate.targetDistanceMeasurement?.let { insertTargetDistanceMeasurement(it) }
        deleteFixedTimeDistanceMeasurement(runId)
        aggregate.fixedTimeDistanceMeasurement?.let { insertFixedTimeDistanceMeasurement(it) }
        deleteElevationProfile(runId)
        aggregate.elevationProfile?.let { insertElevationProfile(it) }
    }

    // 시계열(T034)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertRoutePoints(rows: List<RunRoutePointEntity>)

    @Query("DELETE FROM run_route_points WHERE run_id = :runId")
    abstract suspend fun deleteRoutePoints(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertSplits(rows: List<RunSplitEntity>)

    @Query("DELETE FROM run_splits WHERE run_id = :runId")
    abstract suspend fun deleteSplits(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertCadenceSamples(rows: List<RunCadenceSampleEntity>)

    @Query("DELETE FROM run_cadence_samples WHERE run_id = :runId")
    abstract suspend fun deleteCadenceSamples(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertHeartRateSamples(rows: List<RunHeartRateSampleEntity>)

    @Query("DELETE FROM run_heart_rate_samples WHERE run_id = :runId")
    abstract suspend fun deleteHeartRateSamples(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertPauses(rows: List<RunPauseEntity>)

    @Query("DELETE FROM run_pauses WHERE run_id = :runId")
    abstract suspend fun deletePauses(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertWeather(rows: List<RunWeatherEntity>)

    @Query("DELETE FROM run_weather WHERE run_id = :runId")
    abstract suspend fun deleteWeather(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertSegments(rows: List<RunSegmentEntity>)

    @Query("DELETE FROM run_segments WHERE run_id = :runId")
    abstract suspend fun deleteSegments(runId: String)

    // 신호·보충(T035)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertSignals(rows: List<RunSignalEntity>)

    @Query("DELETE FROM run_signals WHERE run_id = :runId")
    abstract suspend fun deleteSignals(runId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertVoiceLogs(rows: List<RunVoiceLogEntity>)

    @Query("DELETE FROM run_voice_logs WHERE run_id = :runId")
    abstract suspend fun deleteVoiceLogs(runId: String)

    @Upsert
    abstract suspend fun insertCalorieEstimate(row: RunCalorieEstimateEntity)

    @Query("DELETE FROM run_calorie_estimates WHERE run_id = :runId")
    abstract suspend fun deleteCalorieEstimate(runId: String)

    @Upsert
    abstract suspend fun insertTargetDistanceMeasurement(row: RunTargetDistanceMeasurementEntity)

    @Query("DELETE FROM run_target_distance_measurements WHERE run_id = :runId")
    abstract suspend fun deleteTargetDistanceMeasurement(runId: String)

    @Upsert
    abstract suspend fun insertFatigueEvaluation(row: RunFatigueEvaluationEntity)

    @Query("DELETE FROM run_fatigue_evaluations WHERE run_id = :runId")
    abstract suspend fun deleteFatigueEvaluation(runId: String)

    @Upsert
    abstract suspend fun insertElevationProfile(row: RunElevationProfileEntity)

    @Query("DELETE FROM run_elevation_profiles WHERE run_id = :runId")
    abstract suspend fun deleteElevationProfile(runId: String)
}

data class RunKeyRow(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
)
