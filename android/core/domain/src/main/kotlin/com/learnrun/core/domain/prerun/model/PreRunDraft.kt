package com.learnrun.core.domain.prerun.model

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.PainArea
import java.time.Instant

/**
 * 한 번의 달리기 준비에서 사용자가 고른 임시 값이다.
 *
 * 사용자당 하나만 로컬에 저장하며 서버에는 동기화하지 않는다. 실제 달리기 목표와 시작 조건은
 * 출발할 때 다른 spec의 값과 함께 해석하므로 이 모델에는 저장하지 않는다.
 */
data class PreRunDraft(
    val userId: Id,
    val draftId: Id,
    val mode: PreRunMode,
    val assessmentType: MeasurementType?,
    val selectionKind: RunKind?,
    val selectionLowerStage: Int?,
    val pain: Boolean?,
    val painAreas: Set<PainArea>,
    val fatigue: Int?,
    val checkInCompletedAt: Instant?,
    val runMode: RunMode?,
    val phonePosition: PhonePosition?,
    val painNoticeShownAt: Instant?,
    val windNoticeShownAt: Instant?,
    val gpsJumpNoticeShownAt: Instant?,
    val createdAt: Instant,
    val updatedAt: Instant,
    // 홈에서 고른 기록 도전 단계(004 FR-019). [selectionKind]가 기록 도전일 때만 읽고, null이면 바로 다음 단계 도전이다.
    val selectionChallengeTarget: Int? = null,
)

enum class PreRunMode {
    STAGE,
    ASSESSMENT,
}
