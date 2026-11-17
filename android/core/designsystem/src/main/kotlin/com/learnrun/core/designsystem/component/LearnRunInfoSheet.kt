package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

object LearnRunInfoTestTags {
    const val BUTTON = "info_button"
    const val SHEET = "info_sheet"
    const val CLOSE = "info_sheet_close"
}

/**
 * 카드 제목 오른쪽의 작은 i 버튼. 계산 방식처럼 카드 본문에 두지 않는 설명을 [LearnRunInfoSheet]로 연다.
 * [subject]는 설명하는 대상 이름으로, 화면 읽기에 "판정 설명 보기"처럼 읽힌다.
 */
@Composable
fun LearnRunInfoButton(
    subject: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunSmallRoundIconButton(
        icon = R.drawable.ic_lucide_info,
        contentDescription = stringResource(R.string.info_open, subject),
        onClick = onClick,
        modifier = modifier.testTag(LearnRunInfoTestTags.BUTTON),
        face = LearnRunTheme.colors.surfaceTint,
        lip = false,
    )
}

/**
 * 카드 제목 줄. 왼쪽에 제목, 오른쪽에 보조 글([trailing])과 i 버튼([onInfo]가 있을 때)을 둔다.
 */
@Composable
fun LearnRunInfoCardTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    onInfo: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        Text(
            text = title,
            style = LearnRunTheme.typography.headlineSmall,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.let { Text(it, style = LearnRunTheme.typography.caption, color = colors.textSecondary) }
        onInfo?.let { LearnRunInfoButton(subject = title, onClick = it) }
    }
}

/**
 * 아래에서 올라오는 설명 창. 제목, 선택 머리([header], 범례 등), 짧은 설명 항목, 닫기 키 순서다.
 * 끌어내리기·뒤로 가기·어둠막·닫기 키 모두 [onDismissRequest]를 부른다.
 */
@Composable
fun LearnRunInfoSheet(
    title: String,
    items: List<String>,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    LearnRunModalSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.testTag(LearnRunInfoTestTags.SHEET),
        skipPartiallyExpanded = true,
    ) {
        LearnRunInfoContent(title, items, header)
        LearnRunKeycapButton(
            text = stringResource(R.string.info_close),
            onClick = onDismissRequest,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.xl).testTag(LearnRunInfoTestTags.CLOSE),
        )
    }
}

@Composable
private fun LearnRunInfoContent(
    title: String,
    items: List<String>,
    header: (@Composable () -> Unit)?,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        Text(title, style = LearnRunTheme.typography.headline, color = colors.textPrimary, modifier = Modifier.semantics { heading() })
        header?.invoke()
        items.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text("•", style = LearnRunTheme.typography.body, color = colors.textSecondary)
                Text(item, style = LearnRunTheme.typography.body, color = colors.textStrong)
            }
        }
    }
}

@Preview(name = "설명 · 카드 제목 줄", widthDp = 390, showBackground = true)
@Composable
private fun LearnRunInfoCardTitlePreview() {
    PreviewScreen {
        LearnRunCard {
            LearnRunInfoCardTitle("판정", onInfo = {})
            LearnRunInfoCardTitle("체감 강도", trailing = "얼마나 힘들었나요?")
        }
    }
}

@Preview(name = "설명 · 창 내용", widthDp = 390, showBackground = true)
@Composable
private fun LearnRunInfoContentPreview() {
    PreviewScreen {
        LearnRunCard {
            LearnRunInfoContent(
                title = "이렇게 통과 여부를 정해요",
                items =
                    listOf(
                        "목표 거리·목표 시간·목표 페이스 유지·후반 페이스를 모두 지켜야 통과해요.",
                        "통과하지 못하면 네 조건 중 가장 먼저 걸린 조건을 실패 이유로 보여 드려요.",
                    ),
                header = null,
            )
        }
    }
}
