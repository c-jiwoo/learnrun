package com.learnrun.core.data.report

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import java.time.Instant
import java.util.UUID

/**
 * 009 기록 카드(data-model 3절). 기록당 `AUTO`·`PHOTO` 각 1개라 (run_id, kind)가 unique다.
 * 서버로 보내지 않고 run 행이 지워지면 같이 지워진다. 좌표·경로·닉네임 열은 두지 않는다(FR-031).
 */
@Entity(
    tableName = "record_cards",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["run_id", "kind"], unique = true)],
)
data class RecordCardEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "kind") val kind: CardKind,
    @ColumnInfo(name = "stage_number") val stageNumber: Int?,
    @ColumnInfo(name = "elapsed_ms") val elapsedMs: Long,
    @ColumnInfo(name = "in_range_ratio_percent") val inRangeRatioPercent: Int?,
    @ColumnInfo(name = "comparison_text") val comparisonText: String?,
    @ColumnInfo(name = "image_path") val imagePath: String,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "shared_at") val sharedAt: Instant?,
) {
    fun toDomain(): RecordCard =
        RecordCard(
            id = Id(UUID.fromString(id)),
            runId = Id(UUID.fromString(runId)),
            userId = Id(UUID.fromString(userId)),
            kind = kind,
            content =
                CardContent(
                    stageNumber = stageNumber,
                    elapsedMs = elapsedMs,
                    inRangeRatioPercent = inRangeRatioPercent,
                    comparisonText = comparisonText,
                ),
            imagePath = imagePath,
            createdAt = createdAt,
            sharedAt = sharedAt,
        )
}

fun RecordCard.toEntity(): RecordCardEntity =
    RecordCardEntity(
        id = id.toString(),
        runId = runId.toString(),
        userId = userId.toString(),
        kind = kind,
        stageNumber = content.stageNumber,
        elapsedMs = content.elapsedMs,
        inRangeRatioPercent = content.inRangeRatioPercent,
        comparisonText = content.comparisonText,
        imagePath = imagePath,
        createdAt = createdAt,
        sharedAt = sharedAt,
    )
