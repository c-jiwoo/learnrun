package com.learnrun.feature.engagement.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunLabeledText
import com.learnrun.core.designsystem.component.LearnRunLabeledTexts
import com.learnrun.core.designsystem.component.LearnRunSmallRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.feature.engagement.R
import com.learnrun.core.designsystem.R as DesignR

object PlacementSummaryCardTestTags {
    const val CARD = "engagement_placement_card"
    const val DISMISS = "engagement_placement_card_dismiss"
}

/**
 * 홈 첫 측정 배치 요약 카드(018 US8, FR-047). 세 칸을 "측정 결과 / 이렇게 정했어요 / 1단계는"으로 보이고, 닫으면 [onDismiss]를 부른다.
 * 모양은 이번 주 목표 달성 카드([WeeklyGoalCard])처럼 상태 알약·닫기 아래 제목과 칸을 둔다.
 */
@Composable
fun PlacementSummaryCard(
    sections: ReportSections,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier = modifier.fillMaxWidth().testTag(PlacementSummaryCardTestTags.CARD),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.section),
    ) {
        Box(Modifier.fillMaxWidth()) {
            LearnRunStatusPill(
                text = stringResource(R.string.engagement_placement_card_cap),
                tone = LearnRunStatusPillTone.BLUE,
            )
            LearnRunSmallRoundIconButton(
                icon = DesignR.drawable.ic_lucide_x,
                contentDescription = stringResource(R.string.engagement_placement_card_dismiss),
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).testTag(PlacementSummaryCardTestTags.DISMISS),
            )
        }
        Text(
            text = stringResource(R.string.engagement_placement_card_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(top = spacing.xs).semantics { heading() },
        )
        Column(Modifier.padding(top = spacing.md)) {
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
        "쉬지 않고 20분 동안 3km를 달렸어요.",
        "이 페이스면 30분에 4.4km쯤 갈 수 있어요. 처음이라 조금 여유를 두고 3.97km로 시작해요.",
        "1km당 7분 33초 안팎으로 30분을 채워 봐요.",
    )

@Preview(name = "배치 요약")
@Composable
private fun PlacementSummaryCardPreview() {
    LearnRunTheme(darkTheme = false) { PlacementSummaryCard(PREVIEW_SECTIONS, onDismiss = {}) }
}

@Preview(name = "배치 요약 다크")
@Composable
private fun PlacementSummaryCardDarkPreview() {
    LearnRunTheme(darkTheme = true) { PlacementSummaryCard(PREVIEW_SECTIONS, onDismiss = {}) }
}

@Preview(name = "칸당 최대 길이")
@Composable
private fun PlacementSummaryCardLongPreview() {
    val long = "달리기를 ".repeat(18).take(90)
    LearnRunTheme(darkTheme = false) { PlacementSummaryCard(ReportSections(long, long, long), onDismiss = {}) }
}
