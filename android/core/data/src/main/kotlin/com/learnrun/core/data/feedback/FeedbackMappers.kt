package com.learnrun.core.data.feedback

import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.RecommendationReasonText
import com.learnrun.core.domain.port.ReportSections

/** 서버가 더 바꾸지 않는 상태. polling은 이 상태를 받으면 멈춘다. */
internal val FINAL_STATUSES =
    setOf(
        FeedbackStatusCode.GENERATED,
        FeedbackStatusCode.FAILED,
        FeedbackStatusCode.TIMED_OUT,
        FeedbackStatusCode.REJECTED,
        FeedbackStatusCode.NO_CONSENT,
        FeedbackStatusCode.PAUSED,
        FeedbackStatusCode.HIDDEN,
    )

/** 알 수 없는 상태·형식 값은 저장하지 않는다(NetworkJson 규칙: 도메인으로 바꿀 때만 거절). */
internal fun FeedbackViewDto.toEntity(): FeedbackEntity? {
    val code = FeedbackStatusCode.entries.firstOrNull { it.name == status } ?: return null
    val format = FeedbackFormatCode.entries.firstOrNull { it.name == formatVersion } ?: return null
    val generated = code == FeedbackStatusCode.GENERATED
    return FeedbackEntity(
        runId = runId.toString(),
        status = code,
        // HIDDEN이면 문장을 지운다(US4-4). 세 칸 결과는 서버가 문장을 비워 보낸다.
        sentences = if (generated) sentences else emptyList(),
        displayOnResult = displayOnResult,
        requestedAt = requestedAt,
        generatedAt = generatedAt,
        revision = revision,
        updatedAt = updatedAt,
        formatVersion = format,
        // 018: 세 칸은 SECTIONS_V1이고 GENERATED일 때만 둔다.
        sections =
            sections
                ?.takeIf { generated && format == FeedbackFormatCode.SECTIONS_V1 }
                ?.let { ReportSections(it.good, it.shortfall, it.next) },
        // 018 US7: 이유는 GENERATED이고 basis 종류를 아는 값일 때만 둔다.
        recommendationReason = recommendationReason?.takeIf { generated && knownKind(it.basis.kind) }?.text,
        recommendationBasisKind = recommendationReason?.takeIf { generated && knownKind(it.basis.kind) }?.basis?.kind,
        recommendationBasisReasons =
            recommendationReason
                ?.takeIf { generated && knownKind(it.basis.kind) }
                ?.basis
                ?.reasons
                ?.joinToString(","),
        recommendationBasisLevelStage =
            recommendationReason
                ?.takeIf { generated && knownKind(it.basis.kind) }
                ?.basis
                ?.levelStageNumber,
        // 018 US8: 배치 요약 표시는 세 칸이 있을 때만 의미가 있다.
        placement = placement && generated && format == FeedbackFormatCode.SECTIONS_V1,
    )
}

private fun knownKind(kind: String): Boolean = kind == RecommendationKind.MAINTENANCE.name || kind == RecommendationKind.CHALLENGE.name

private fun FeedbackEntity.reasonText(): RecommendationReasonText? {
    val text = recommendationReason ?: return null
    val kind = RecommendationKind.entries.firstOrNull { it.name == recommendationBasisKind } ?: return null
    val reasons =
        recommendationBasisReasons
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            .orEmpty()
    return RecommendationReasonText(text, kind, reasons, recommendationBasisLevelStage)
}

/** Room 결과와 반응을 화면 상태로 바꾼다(010 android-interfaces FeedbackView). 행이 없으면 Waiting. */
internal fun toView(
    result: FeedbackEntity?,
    reaction: FeedbackReactionEntity?,
): FeedbackView =
    when (result?.status) {
        null, FeedbackStatusCode.PENDING, FeedbackStatusCode.REQUESTING -> {
            FeedbackView.Waiting
        }

        FeedbackStatusCode.GENERATED -> {
            FeedbackView.Ready(
                sentences = result.sentences,
                displayOnResult = result.displayOnResult,
                generatedAt = result.generatedAt ?: result.updatedAt,
                helpful = reaction?.helpfulAt != null,
                shownOnResultAt = reaction?.shownOnResultAt,
                sections = result.sections,
                recommendationReason = result.reasonText(),
                placement = result.placement,
            )
        }

        FeedbackStatusCode.NO_CONSENT -> {
            FeedbackView.ConsentOff
        }

        FeedbackStatusCode.FAILED -> {
            FeedbackView.Empty(FeedbackEmptyReason.FAILED)
        }

        FeedbackStatusCode.TIMED_OUT -> {
            FeedbackView.Empty(FeedbackEmptyReason.TIMED_OUT)
        }

        FeedbackStatusCode.REJECTED -> {
            FeedbackView.Empty(FeedbackEmptyReason.REJECTED)
        }

        FeedbackStatusCode.PAUSED -> {
            FeedbackView.Empty(FeedbackEmptyReason.PAUSED)
        }

        FeedbackStatusCode.HIDDEN -> {
            FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)
        }
    }
