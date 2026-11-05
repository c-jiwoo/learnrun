package com.learnrun.core.data.prerun.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import java.time.Instant
import java.util.UUID

/** 서버에 동기화하지 않는 계정별 달리기 준비 초안이다. */
@Entity(tableName = "prerun_drafts")
@TypeConverters(PreRunRoomConverters::class)
data class PreRunDraftEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "draft_id") val draftId: String,
    val mode: PreRunMode,
    @ColumnInfo(name = "assessment_type") val assessmentType: MeasurementType?,
    @ColumnInfo(name = "selection_kind") val selectionKind: RunKind?,
    @ColumnInfo(name = "selection_lower_stage") val selectionLowerStage: Int?,
    // 홈에서 고른 기록 도전 단계(004 FR-019). null이면 바로 다음 단계 도전이거나 도전이 아니다.
    @ColumnInfo(name = "selection_challenge_target") val selectionChallengeTarget: Int? = null,
    val pain: Boolean?,
    @ColumnInfo(name = "pain_areas") val painAreas: Set<PainArea>,
    val fatigue: Int?,
    @ColumnInfo(name = "check_in_completed_at") val checkInCompletedAt: Instant?,
    @ColumnInfo(name = "run_mode") val runMode: RunMode?,
    @ColumnInfo(name = "phone_position") val phonePosition: PhonePosition?,
    @ColumnInfo(name = "pain_notice_shown_at") val painNoticeShownAt: Instant?,
    @ColumnInfo(name = "wind_notice_shown_at") val windNoticeShownAt: Instant?,
    @ColumnInfo(name = "gps_jump_notice_shown_at") val gpsJumpNoticeShownAt: Instant?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
) {
    fun toDomain(): PreRunDraft =
        PreRunDraft(
            userId = Id(UUID.fromString(userId)),
            draftId = Id(UUID.fromString(draftId)),
            mode = mode,
            assessmentType = assessmentType,
            selectionKind = selectionKind,
            selectionLowerStage = selectionLowerStage,
            selectionChallengeTarget = selectionChallengeTarget,
            pain = pain,
            painAreas = painAreas,
            fatigue = fatigue,
            checkInCompletedAt = checkInCompletedAt,
            runMode = runMode,
            phonePosition = phonePosition,
            painNoticeShownAt = painNoticeShownAt,
            windNoticeShownAt = windNoticeShownAt,
            gpsJumpNoticeShownAt = gpsJumpNoticeShownAt,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
}

fun PreRunDraft.toEntity(): PreRunDraftEntity =
    PreRunDraftEntity(
        userId = userId.toString(),
        draftId = draftId.toString(),
        mode = mode,
        assessmentType = assessmentType,
        selectionKind = selectionKind,
        selectionLowerStage = selectionLowerStage,
        selectionChallengeTarget = selectionChallengeTarget,
        pain = pain,
        painAreas = painAreas,
        fatigue = fatigue,
        checkInCompletedAt = checkInCompletedAt,
        runMode = runMode,
        phonePosition = phonePosition,
        painNoticeShownAt = painNoticeShownAt,
        windNoticeShownAt = windNoticeShownAt,
        gpsJumpNoticeShownAt = gpsJumpNoticeShownAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
