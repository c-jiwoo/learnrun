package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 화면 아래에서 올라온 흰 시트와 뒤 어둠막. 시트 위쪽에 lip과 그림자를 올리고 가운데에 손잡이를 둔다.
 * 화면 전체를 덮는 [BoxScope] 안이나 화면 맨 위 레이어에 둔다. 어둠막을 누르거나 접근성 닫기 동작을 쓰면 [onDismissRequest]를 부른다.
 * 뒤로 가기는 쓰는 쪽에서 `BackHandler`로 처리한다.
 */
@Composable
fun LearnRunSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    showHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.sheet
    val keycap = LearnRunTheme.elevation.sheet
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.scrim)
                .pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } },
        )
        Column(
            modifier =
                modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .semantics {
                        dismiss {
                            onDismissRequest()
                            true
                        }
                    }
                    // 시트 위를 눌러도 어둠막까지 전달되지 않게 막는다.
                    .pointerInput(Unit) { detectTapGestures {} }
                    .dropShadow(
                        shape = shape,
                        shadow =
                            Shadow(
                                radius = keycap.shadowBlur,
                                color = keycap.shadowColor,
                                offset = DpOffset(0.dp, keycap.shadowOffsetY),
                            ),
                    ).drawBehind {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        translate(top = -keycap.lip.toPx()) { drawOutline(outline, colors.keyLip) }
                    }.clip(shape)
                    .background(colors.surface)
                    .navigationBarsPadding()
                    .padding(start = spacing.xl, end = spacing.xl, top = spacing.md, bottom = spacing.xxl),
        ) {
            if (showHandle) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = spacing.section)
                        .size(LearnRunTheme.sizes.sheetHandleWidth, LearnRunTheme.sizes.sheetHandleHeight)
                        .clip(LearnRunTheme.shapes.pill)
                        .background(colors.cardLip),
                )
            }
            content()
        }
    }
}

@Preview(name = "손잡이 있음", heightDp = 420)
@Composable
private fun LearnRunSheetPreview() {
    PreviewScreen {
        Box(Modifier.fillMaxWidth().size(width = 358.dp, height = 360.dp)) {
            LearnRunSheet(onDismissRequest = {}) {
                Text("로그아웃할까요?", style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary)
                Text(
                    "같은 계정으로 다시 로그인하면 스테이지와 기록을 그대로 볼 수 있어요.",
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textStrong,
                    modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
                )
                LearnRunKeycapButton(text = "로그아웃", onClick = {}, modifier = Modifier.padding(top = LearnRunTheme.spacing.xl))
            }
        }
    }
}

@Preview(name = "손잡이 없음", heightDp = 320)
@Composable
private fun LearnRunSheetNoHandlePreview() {
    PreviewScreen {
        Box(Modifier.fillMaxWidth().size(width = 358.dp, height = 260.dp)) {
            LearnRunSheet(onDismissRequest = {}, showHandle = false) {
                Text("단계 시트 내용", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            }
        }
    }
}
