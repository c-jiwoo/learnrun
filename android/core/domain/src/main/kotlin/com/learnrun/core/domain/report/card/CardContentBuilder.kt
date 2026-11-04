package com.learnrun.core.domain.report.card

import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.judge.InRangeRatioCalculator

/**
 * 기록 카드에 얹을 값(T071, FR-029~FR-031, research 10절). 스테이지·달린 시간·"목표 페이스를 지킨 시간 N%"·선택한 비교 문구만 꺼낸다.
 * 경로·위치·닉네임은 읽지 않는다. 비율은 결과 화면과 같은 내림 규칙([InRangeRatioCalculator.displayPercent])을 쓴다.
 */
object CardContentBuilder {
    /**
     * [comparisonText]는 011 `DistanceMilestoneRepository.phrasesFor`에서 사용자가 켠 문구 하나다. 끄면 null을 넘긴다.
     * 인터벌·측정·리포트 전 기록은 비율이 없어 그 줄을 뺀다.
     */
    fun build(
        run: RunRecord,
        comparisonText: String?,
    ): CardContent =
        CardContent(
            stageNumber = run.start.selectedStageNumber,
            elapsedMs = run.tracking.elapsedMs,
            inRangeRatioPercent = run.report?.inRangeTimeRatio?.let(InRangeRatioCalculator::displayPercent),
            comparisonText = comparisonText?.trim()?.takeIf { it.isNotEmpty() },
        )
}
