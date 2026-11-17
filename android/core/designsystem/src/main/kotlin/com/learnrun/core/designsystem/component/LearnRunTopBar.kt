package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 흰 원형 키. 보이는 크기는 `roundButton`이고 터치 영역은 `touchTarget` 이상이다. */
@Composable
fun LearnRunRoundIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // 막힌 키는 누를 수 없고 아이콘을 흐리게 그린다.
    enabled: Boolean = true,
) {
    val shape = LearnRunTheme.shapes.circle
    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .size(LearnRunTheme.sizes.roundButton)
                .keycap(shape, LearnRunTheme.colors.keyLip, LearnRunTheme.elevation.key)
                .clip(shape)
                .background(LearnRunTheme.colors.surface)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = if (enabled) LearnRunTheme.colors.textPrimary else LearnRunTheme.colors.textDisabled,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
    }
}

/** 하위 화면 맨 위 뒤로 키·제목 줄의 공용 자리. 화면마다 위 여백을 따로 두면 제목 줄 높이가 어긋나서 한곳에 모은다. */
object LearnRunTopBarDefaults {
    /**
     * 상태 표시줄 바로 아래에서 화면 첫 줄(하위 화면의 뒤로 키·제목 줄, 탭 화면의 큰 제목, 홈의 XP·연속 줄)까지의 여백.
     * 모든 화면이 이 값 하나를 같이 쓴다(S15P31E104-675, 676). 44dp였던 것을 상태 표시줄을 투명하게 바꾸며 12dp로 줄였다.
     */
    val pageTopPadding: Dp
        @Composable get() = LearnRunTheme.spacing.md

    /**
     * 상태 표시줄 높이 + [pageTopPadding]. 앱은 상태 표시줄 뒤까지 바탕을 그리므로(edge-to-edge) 바탕을 칠한 뒤 내용에만
     * `windowInsetsPadding(pageTopInsets)`를 건다.
     */
    val pageTopInsets: WindowInsets
        @Composable get() = WindowInsets.statusBars.add(WindowInsets(top = pageTopPadding))
}

/**
 * 뒤로 키와 제목. [eyebrow]는 제목 위 한 줄 설명이고 [trailing]은 오른쪽 끝 요약 값(목표 페이스 등)이다.
 * 좌우 여백은 [horizontalPadding](기본 `xl`)으로 이 컴포넌트가 둔다. 이미 여백이 있는 열 안에서는 0을 넘긴다. 위쪽 시스템 인셋은 부르는 화면이 처리한다. [backButtonModifier]는 뒤로 키에 붙는다(test tag 등).
 */
@Composable
fun LearnRunTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backContentDescription: String = stringResource(R.string.top_bar_back),
    backButtonModifier: Modifier = Modifier,
    horizontalPadding: Dp = LearnRunTheme.spacing.xl,
    eyebrow: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunRoundIconButton(R.drawable.ic_lucide_chevron_left, backContentDescription, onBack, backButtonModifier)
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(text = eyebrow, color = LearnRunTheme.colors.textStrong, style = LearnRunTheme.typography.labelSmall)
            }
            Text(
                text = title,
                color = LearnRunTheme.colors.textPrimary,
                style = LearnRunTheme.typography.headline,
                modifier = Modifier.semantics { heading() },
            )
        }
        trailing?.invoke()
    }
}

@Preview(name = "설명·오른쪽 값")
@Composable
private fun LearnRunTopBarPreview() {
    PreviewScreen {
        LearnRunTopBar(
            title = "6단계 · 22분 이어 달리기",
            onBack = {},
            backContentDescription = "홈으로",
            eyebrow = "이번 주 3번째 · 기록 도전",
            trailing = { Text("7'35\"~8'05\"", style = LearnRunTheme.typography.numberSmall, color = LearnRunTheme.colors.primaryText) },
        )
    }
}

@Preview(name = "원형 키 막힘")
@Composable
private fun LearnRunRoundIconButtonDisabledPreview() {
    PreviewScreen { LearnRunRoundIconButton(R.drawable.ic_lucide_chevron_right, "다음 달", {}, enabled = false) }
}

@Preview(name = "제목만")
@Composable
private fun LearnRunTopBarTitleOnlyPreview() {
    PreviewScreen { LearnRunTopBar(title = "기록 유지 22분", onBack = {}, backContentDescription = "홈으로") }
}
