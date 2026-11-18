package com.learnrun.core.data.report

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.LevelBasis
import com.learnrun.core.domain.report.LevelBasisKind
import com.learnrun.core.domain.report.ReportDetail
import java.time.Instant
import java.util.UUID

/** 009 기기 보조값(data-model 1절). run 1:1이고 서버로 보내지 않는다. run 행이 지워지면 같이 지워진다. */
@Entity(
    tableName = "run_report_details",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunReportDetailEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "judgement_skipped_reason") val judgementSkippedReason: JudgementSkippedReason?,
    @ColumnInfo(name = "in_range_ms") val inRangeMs: Long?,
    @ColumnInfo(name = "judged_ms") val judgedMs: Long?,
    @ColumnInfo(name = "fast_out_ms") val fastOutMs: Long?,
    @ColumnInfo(name = "slow_out_ms") val slowOutMs: Long?,
    @ColumnInfo(name = "duration_goal_achieved") val durationGoalAchieved: Boolean?,
    @ColumnInfo(name = "finalized_at") val finalizedAt: Instant,
    @ColumnInfo(name = "recommendation_closed_at") val recommendationClosedAt: Instant?,
    // 009 T122가 도메인 값과 연결한다. 기존 보고서는 null이다.
    @ColumnInfo(name = "level_basis_kind") val levelBasisKind: String? = null,
    @ColumnInfo(name = "level_basis_value") val levelBasisValue: Double? = null,
) {
    fun toDomain(): ReportDetail =
        ReportDetail(
            runId = Id(UUID.fromString(runId)),
            judgementSkippedReason = judgementSkippedReason,
            inRangeMs = inRangeMs,
            judgedMs = judgedMs,
            fastOutMs = fastOutMs,
            slowOutMs = slowOutMs,
            durationGoalAchieved = durationGoalAchieved,
            finalizedAt = finalizedAt,
            recommendationClosedAt = recommendationClosedAt,
            levelBasis =
                levelBasisValue?.let { value ->
                    LevelBasisKind.entries.firstOrNull { it.name == levelBasisKind }?.let { LevelBasis(it, value) }
                },
        )
}

fun ReportDetail.toEntity(): RunReportDetailEntity =
    RunReportDetailEntity(
        runId = runId.toString(),
        judgementSkippedReason = judgementSkippedReason,
        inRangeMs = inRangeMs,
        judgedMs = judgedMs,
        fastOutMs = fastOutMs,
        slowOutMs = slowOutMs,
        durationGoalAchieved = durationGoalAchieved,
        finalizedAt = finalizedAt,
        recommendationClosedAt = recommendationClosedAt,
        levelBasisKind = levelBasis?.kind?.name,
        levelBasisValue = levelBasis?.value,
    )
