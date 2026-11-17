package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** [LearnRunAiReportSections] 칸 이름 알약의 색. 잘한 점은 초록, 아쉬운 점은 노랑, 다음엔은 파랑, 그 밖의 칸은 회색이다. */
enum class LearnRunAiSectionTone {
    GOOD,
    SHORTFALL,
    NEXT,
    NEUTRAL,
}

/**
 * AI 글 칸 하나. [label]이 null이면 이름 알약 없이 본문만 그린다(010 문장형 결과).
 * [emphasized]면 본문을 `title` 글자로 써서 다른 칸보다 눈에 띄게 한다(018 "다음엔").
 */
data class LearnRunAiSection(
    val label: String?,
    val text: String,
    val tone: LearnRunAiSectionTone = LearnRunAiSectionTone.NEUTRAL,
    val emphasized: Boolean = false,
)

/**
 * AI가 쓴 글을 담는 옅은 보라 패널(018 결과 화면 "코치 한마디", 011 기록 상세 AI 피드백).
 * 바탕 `selectedSurface`, 모양 `shapes.inset`, 안쪽 여백 `spacing.md`이고, [title]이 있으면 머리에 흰 아이콘 타일(`stepBadge`, lip `focusLip`)·
 * 제목(`label`·`accentText`)과 그 아래 줄 짧은 안내([caption], `micro`·`accentText`)를 둔다. 높이를 고정하지 않으므로 고정 높이 자리는 [content] 안에서 잰다.
 */
@Composable
fun LearnRunAiReportPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    @DrawableRes icon: Int? = null,
    caption: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.selectedSurface)
                .padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                if (icon != null) {
                    LearnRunSoftIconTile(
                        icon = icon,
                        background = colors.surface,
                        lip = colors.focusLip,
                        tint = colors.accentText,
                        size = LearnRunTheme.sizes.stepBadge,
                    )
                }
                // 안내는 제목 아래 줄에 둔다. 한 줄에 나란히 두면 좁은 폭·큰 글씨에서 안내가 제목 폭을 먼저 차지한다.
                Column(Modifier.weight(1f)) {
                    Text(text = title, style = LearnRunTheme.typography.label, color = colors.accentText)
                    if (caption != null) {
                        Text(text = caption, style = LearnRunTheme.typography.micro, color = colors.accentText)
                    }
                }
            }
        }
        content()
    }
}

/**
 * AI 글 칸을 흰 조각으로 위에서 아래로 쌓는다. 조각은 `surface` 바탕·`shapes.badge`·안쪽 여백 `spacing.md`, 조각 사이는 `spacing.xxs`다.
 * 조각마다 칸 이름 알약(`LearnRunStatusPill` small) 아래 본문(`body`·`textStrong`, [LearnRunAiSection.emphasized]면 `title`·`textPrimary`)을 둔다.
 * 순서는 [sections] 그대로다. 높이를 고정하지 않는다.
 */
@Composable
fun LearnRunAiReportSections(
    sections: List<LearnRunAiSection>,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
        sections.forEach { section ->
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(LearnRunTheme.shapes.badge)
                        .background(colors.surface)
                        .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                section.label?.let { LearnRunStatusPill(text = it, tone = section.tone.pillTone(), small = true) }
                // 강조 칸도 줄바꿈은 본문과 같게 한다. 제목 글자의 줄 고르게 나누기(LineBreak.Heading)를 쓰면 문장이 반쯤에서 끊겨 두 문단처럼 보인다.
                val typography = LearnRunTheme.typography
                Text(
                    text = section.text,
                    style = if (section.emphasized) typography.title.copy(lineBreak = typography.body.lineBreak) else typography.body,
                    color = if (section.emphasized) colors.textPrimary else colors.textStrong,
                )
            }
        }
    }
}

private fun LearnRunAiSectionTone.pillTone(): LearnRunStatusPillTone =
    when (this) {
        LearnRunAiSectionTone.GOOD -> LearnRunStatusPillTone.GREEN
        LearnRunAiSectionTone.SHORTFALL -> LearnRunStatusPillTone.AMBER
        LearnRunAiSectionTone.NEXT -> LearnRunStatusPillTone.BLUE
        LearnRunAiSectionTone.NEUTRAL -> LearnRunStatusPillTone.GRAY
    }

private val PREVIEW_SECTIONS =
    listOf(
        LearnRunAiSection("잘한 점", "목표 페이스 범위에서 달린 시간은 65%였어요", LearnRunAiSectionTone.GOOD),
        LearnRunAiSection("아쉬운 점", "목표보다 빠른 페이스로 달린 시간이 35%였어요", LearnRunAiSectionTone.SHORTFALL),
        LearnRunAiSection("다음엔", "다음엔 초반부터 1km당 6분 13초~6분 43초를 지켜 달려요", LearnRunAiSectionTone.NEXT, emphasized = true),
    )

@Preview(name = "세 칸 · 머리")
@Composable
private fun LearnRunAiReportPanelPreview() {
    PreviewScreen {
        LearnRunCard {
            LearnRunAiReportPanel(title = "코치 한마디", icon = R.drawable.ic_lucide_activity, caption = "AI가 기록을 읽고 썼어요") {
                LearnRunAiReportSections(PREVIEW_SECTIONS)
                LearnRunTextButton(text = "도움이 됐어요", onClick = {}, modifier = Modifier.align(Alignment.End))
            }
        }
    }
}

@Preview(name = "칸당 최대 길이")
@Composable
private fun LearnRunAiReportPanelLongPreview() {
    PreviewScreen {
        LearnRunAiReportPanel(title = "코치 한마디", icon = R.drawable.ic_lucide_activity) {
            LearnRunAiReportSections(PREVIEW_SECTIONS.map { it.copy(text = "달리기를 ".repeat(18).take(90)) })
        }
    }
}

@Preview(name = "배치 요약 · 회색 칸 이름 · 머리 없음")
@Composable
private fun LearnRunAiReportPanelPlacementPreview() {
    PreviewScreen {
        LearnRunAiReportPanel {
            LearnRunAiReportSections(
                listOf(
                    LearnRunAiSection("측정 결과", "실력 측정에서 3분 59초 동안 0.63km를 달렸어요"),
                    LearnRunAiSection("이렇게 정했어요", "그 기록이면 1단계부터 시작하는 게 좋아요"),
                    LearnRunAiSection("이렇게 달려요", "1단계는 5분 동안 쉬지 않고 이어 달리는 거예요"),
                ),
            )
        }
    }
}

@Preview(name = "문장형 · 대기")
@Composable
private fun LearnRunAiReportPanelSentencesPreview() {
    PreviewScreen {
        LearnRunAiReportPanel(title = "코치 한마디", icon = R.drawable.ic_lucide_clock) {
            LearnRunAiReportSections(listOf(LearnRunAiSection(null, "오늘도 끝까지 잘 달렸어요."), LearnRunAiSection(null, "다음에도 같은 페이스로 가요.")))
        }
    }
}
