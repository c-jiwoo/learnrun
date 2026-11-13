package com.learnrun.core.domain.report.card

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserId
import java.time.Instant

/** 기록당 [AUTO]·[PHOTO] 각 1개까지 둔다(data-model 3절). 앨범은 [PHOTO]가 있으면 그것을 보인다. */
enum class CardKind {
    PHOTO,
    AUTO,
}

/**
 * 카드에 얹는 값(FR-029·FR-030). 좌표·경로·닉네임·사진 EXIF를 담는 칸을 두지 않는다(FR-031).
 * 문구 조립은 화면이 `strings.xml`로 한다.
 */
data class CardContent(
    // 시작 조건의 선택 단계. 측정은 null.
    val stageNumber: Int?,
    // 달린 시간 표시값.
    val elapsedMs: Long,
    // "목표보다 느려지지 않은 시간 N%"의 N(내림). null이면 그 줄을 뺀다.
    val inRangeRatioPercent: Int?,
    // 011 RC-07 문구. 사용자가 켰을 때만.
    val comparisonText: String?,
)

/**
 * 기록 카드 메타데이터(data-model 3절). Room `record_cards`에만 두고 서버로 보내지 않는다.
 * [imagePath]는 앱 내부 저장소 상대 경로(예: `cards/{id}.png`)다.
 */
data class RecordCard(
    val id: Id,
    val runId: RunId,
    val userId: UserId,
    val kind: CardKind,
    val content: CardContent,
    val imagePath: String,
    val createdAt: Instant,
    // 공유 시트를 연 마지막 시각.
    val sharedAt: Instant?,
) {
    fun validate(): DomainResult<RecordCard> =
        validated {
            atLeast(content.stageNumber, 1, "content.stageNumber")
            atLeast(content.elapsedMs, 0, "content.elapsedMs")
            inRange(content.inRangeRatioPercent, 0..100, "content.inRangeRatioPercent")
            content.comparisonText?.let { check(it.isNotBlank(), "content.comparisonText", ValidationCodes.INVALID_FORMAT) }
            check(isInternalPath(imagePath), "imagePath", ValidationCodes.INVALID_FORMAT)
            notBefore(createdAt, sharedAt, "sharedAt")
        }

    private companion object {
        // 앱 내부 저장소 상대 경로만 받는다. 절대 경로·URI·상위 디렉터리 이동은 막는다.
        fun isInternalPath(path: String): Boolean =
            path.isNotBlank() && !path.startsWith("/") && !path.contains(':') && path.split('/').none { it == ".." || it.isEmpty() }
    }
}
