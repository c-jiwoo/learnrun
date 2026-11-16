package com.learnrun.feature.engagement.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunLabeledText
import com.learnrun.core.designsystem.component.LearnRunLabeledTexts
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.feature.engagement.R

object PlacementSummaryCardTestTags {
    const val CARD = "engagement_placement_card"
}

/**
 * 004 스테이지 1 시트 안의 첫 측정 배치 요약(018 US8, FR-047). 상태 알약 "AI 요약"과 제목 아래 세 칸을 "측정 결과 / 이렇게 정했어요 / 스테이지 1은"으로 보인다.
 * 흰 시트 위라 카드 대신 들어간 바탕(`surfaceSunken`)에 그린다. 닫기는 없다. 첫 기록 유지·기록 도전 러닝 전까지만 보인다(보일 조건은 [PlacementSummaryViewModel]).
 */
@Composable
fun PlacementSummaryCard(
    sections: ReportSections,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = spacing.lg)
            .clip(LearnRunTheme.shapes.inset)
            .background(LearnRunTheme.colors.surfaceSunken)
            .padding(spacing.lg)
            .testTag(PlacementSummaryCardTestTags.CARD),
    ) {
        LearnRunStatusPill(
            text = stringResource(R.string.engagement_placement_card_cap),
            tone = LearnRunStatusPillTone.BLUE,
        )
        Text(
            text = stringResource(R.string.engagement_placement_card_title),
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(top = spacing.xs).semantics { heading() },
        )
        Column(Modifier.padding(top = spacing.sm)) {
            LearnRunLabeledTexts(
                listOf(
                    LearnRunLabeledText(stringResource(R.string.engagement_placement_section_measured), sections.good),
                    LearnRunLabeledText(stringResource(R.string.engagement_placement_section_placement), sections.shortfall),
                    LearnRunLabeledText(stringResource(R.string.engagement_placement_section_stage1), sections.next),
                ),
            )
        }
    }
}

private val PREVIEW_SECTIONS =
    ReportSections(
        "쉬지 않고 15분 동안 2.07km를 달렸어요.",
        "이 페이스면 30분에 3.99km쯤 갈 수 있어서, 조금 여유를 두고 3.59km부터 시작해요.",
        "1단계는 1km당 8분 06초~8분 36초로 30분을 채워 봐요.",
    )

@Preview(name = "배치 요약")
@Composable
private fun PlacementSummaryCardPreview() {
    LearnRunTheme(darkTheme = false) { PlacementSummaryCard(PREVIEW_SECTIONS) }
}

@Preview(name = "배치 요약 다크")
@Composable
private fun PlacementSummaryCardDarkPreview() {
    LearnRunTheme(darkTheme = true) { PlacementSummaryCard(PREVIEW_SECTIONS) }
}

@Preview(name = "칸당 최대 길이")
@Composable
private fun PlacementSummaryCardLongPreview() {
    val long = "달리기를 ".repeat(18).take(90)
    LearnRunTheme(darkTheme = false) { PlacementSummaryCard(ReportSections(long, long, long)) }
}
