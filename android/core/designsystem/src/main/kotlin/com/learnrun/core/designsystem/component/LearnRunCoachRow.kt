package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** [LearnRunCoachRow] 아이콘 타일과 이름의 색. */
enum class LearnRunCoachTone {
    /** 고칠 점·피로처럼 주의할 내용: `cautionBackground`·`cautionLip`·`cautionText`. */
    WARM,

    /** 제안·추세처럼 다음 행동: `surfaceTint`·`cardLip`·`primaryText`. */
    BLUE,

    /** AI가 쓴 글: `surfaceTint`·`cardLip`·`accentText`. */
    VIOLET,
}

/**
 * 코치 카드 한 줄. 옅은 아이콘 타일(`LearnRunSoftIconTile`), 색 있는 작은 이름(`labelSmall`), 본문 순서다. 타일과 글 사이는 `spacing.md`,
 * 이름과 본문 사이는 `spacing.xxs`다. 009 결과 화면 코치 카드와 018 주간 리포트 상세에서 쓴다.
 */
@Composable
fun LearnRunCoachRow(
    @DrawableRes icon: Int,
    label: String,
    tone: LearnRunCoachTone,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val (background, lip, tint) =
        when (tone) {
            LearnRunCoachTone.WARM -> Triple(colors.cautionBackground, colors.cautionLip, colors.cautionText)
            LearnRunCoachTone.BLUE -> Triple(colors.surfaceTint, colors.cardLip, colors.primaryText)
            LearnRunCoachTone.VIOLET -> Triple(colors.surfaceTint, colors.cardLip, colors.accentText)
        }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunSoftIconTile(icon = icon, background = background, lip = lip, tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            Text(text = label, style = LearnRunTheme.typography.labelSmall, color = tint)
            content()
        }
    }
}

/**
 * 앞에 작은 테두리 원(`voiceBadge`, 테두리 `selectionBorder`, 아이콘 `iconSmall`)이 붙은 한 줄. 원은 이 줄이 잘 됐는지([good]) 보여 준다.
 * true는 `successText` 테두리·체크, false는 `controlBorder` 테두리·`textSecondary` 빼기, null은 `controlBorder` 테두리·`primaryText` 시계다.
 * [icon]을 주면 색은 그대로 두고 아이콘만 바꾼다(주간 리포트 "더"는 더하기). 009 판정 줄과 018 주간 비교 줄에서 쓴다.
 */
@Composable
fun LearnRunCheckRow(
    good: Boolean?,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 속을 채우지 않은 작은 테두리 원 안에 아이콘을 둔다(2026-11-17, S15P31E104-661). 테두리와 아이콘은 같은 색이고, 아닌 줄은 옅은 테두리다.
        val (border, tint, mark) =
            when (good) {
                true -> Triple(colors.successText, colors.successText, R.drawable.ic_lucide_check)
                false -> Triple(colors.controlBorder, colors.textSecondary, R.drawable.ic_lucide_minus)
                null -> Triple(colors.controlBorder, colors.primaryText, R.drawable.ic_lucide_clock)
            }
        Box(
            Modifier
                .size(LearnRunTheme.sizes.voiceBadge)
                .border(LearnRunTheme.sizes.selectionBorder, border, LearnRunTheme.shapes.circle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon ?: mark),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        content()
    }
}

@Preview(name = "코치 줄 · 세 가지 색")
@Composable
private fun LearnRunCoachRowPreview() {
    PreviewScreen {
        LearnRunCard(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl)) {
            val body = @Composable { text: String ->
                Text(text, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            }
            LearnRunCoachRow(R.drawable.ic_lucide_target, "다음에 고칠 점", LearnRunCoachTone.WARM) { body("처음엔 조금 천천히 가요") }
            LearnRunCoachRow(R.drawable.ic_lucide_arrow_right, "다음 러닝 제안", LearnRunCoachTone.BLUE) { body("다음 러닝도 기록 유지로 가요") }
            LearnRunCoachRow(R.drawable.ic_lucide_activity, "코치 한마디", LearnRunCoachTone.VIOLET) { body("지난주 3회 12.4km를 달렸어요.") }
        }
    }
}

@Preview(name = "판정 줄 · 잘됨 · 아님 · 판정 전 · 아이콘 바꿈")
@Composable
private fun LearnRunCheckRowPreview() {
    PreviewScreen {
        LearnRunCard(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            val line = @Composable { text: String ->
                Text(text, style = LearnRunTheme.typography.label, color = LearnRunTheme.colors.textStrong)
            }
            LearnRunCheckRow(good = true) { line("목표 페이스 범위 82%") }
            LearnRunCheckRow(good = false) { line("페이스가 흔들렸어요") }
            LearnRunCheckRow(good = null) { line("판정 중이에요") }
            LearnRunCheckRow(good = true, icon = R.drawable.ic_lucide_plus) { line("지지난주보다 1회 더") }
        }
    }
}
