package com.learnrun.feature.records.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.invalidReasonText
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.paceText

object MeasurementResultTestTags {
    const val CARD = "record_measurement_result"
}

/**
 * 기록 상세(결과 화면 상세 모드)에서 측정 기록의 판정 자리에 두는 측정 결과 카드(2026-11-16).
 * 003 측정 결과와 같은 값(버틴 시간·거리·편한 페이스·체감 강도, 거리 고정이면 예상 기록)을 저장된 측정 결과에서 그대로 읽는다.
 * 무효 측정은 사유를 제목 옆에 두고 체감 강도·편한 페이스 없이 버틴 시간과 거리만 보인다. 측정 결과가 없으면 한 줄만 둔다.
 */
@Composable
fun MeasurementResultCard(
    measurement: MeasurementResult?,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier.fillMaxWidth().testTag(MeasurementResultTestTags.CARD),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (measurement == null) {
            RecordsCardTitle("측정 결과")
            // 첫 조회가 끝나기 전에는 "찾을 수 없어요" 대신 불러오는 중이라고 쓴다.
            RecordsMessage(if (loading) "측정 결과를 불러오고 있어요" else "측정 기록을 찾을 수 없어요")
            return@LearnRunCard
        }
        val type = if (measurement.type == MeasurementType.FIRST) "첫 측정" else "재측정"
        RecordsCardTitle("측정 결과", trailing = type)
        if (!measurement.valid) {
            Text(
                "무효 · ${invalidReasonText(measurement.invalidReason)}",
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.cautionText,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            RecordStat(durationText(measurement.sustainedMs), "버틴 시간", Modifier.weight(1f))
            RecordStat(distanceText(measurement.distanceMeters), "거리", Modifier.weight(1f))
        }
        if (measurement.valid) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                RecordStat(measurement.comfortablePaceSecPerKm?.let(::paceText) ?: EMPTY_VALUE, "편한 페이스", Modifier.weight(1f))
                RecordStat(exertionText(measurement.perceivedExertion), "체감 강도", Modifier.weight(1f))
            }
            measurement.estimatedTargetTimeMs?.let { RecordStat(durationText(it), "예상 기록") }
        }
    }
}

/** 003 체감 강도 다섯 단계와 같은 말. */
internal fun exertionText(level: Int?): String =
    when (level) {
        1 -> "1 · 거뜬해요"
        2 -> "2 · 괜찮아요"
        3 -> "3 · 적당해요"
        4 -> "4 · 힘들어요"
        5 -> "5 · 한계예요"
        else -> EMPTY_VALUE
    }

// 값이 없는 칸.
private const val EMPTY_VALUE = "-"
