package com.learnrun.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInspectionMode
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
 *
 * [visible]이 true가 되면 어둠막이 페이드하고 시트가 아래에서 올라온다(`motion.enter`). false가 되면 반대로 사라진 뒤
 * composition에서 빠진다(`motion.exit`). 닫는 움직임까지 보이려면 이 버전을 늘 그려 두고 [visible]만 바꾼다.
 */
@Composable
fun LearnRunSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    showHandle: Boolean = true,
    scrim: (DrawScope.(Color) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = LearnRunTheme.motion
    val scrimColor = LearnRunTheme.colors.scrim
    // 처음부터 visible이어도 올라오는 움직임이 보이게 숨김 상태에서 시작한다. 미리보기는 바로 끝 상태로 그린다.
    val inspection = LocalInspectionMode.current
    val state = remember { MutableTransitionState(inspection && visible) }
    state.targetState = visible
    AnimatedVisibility(visibleState = state, enter = EnterTransition.None, exit = ExitTransition.None) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .animateEnterExit(enter = fadeIn(motion.enter.tween()), exit = fadeOut(motion.exit.tween()))
                    .fillMaxSize()
                    // [scrim]이 있으면 쓰는 쪽이 어둠막 모양(고른 곳만 밝히기 등)을 그린다.
                    .drawBehind { scrim?.invoke(this, scrimColor) ?: drawRect(scrimColor) }
                    .pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } },
            )
            SheetBody(
                onDismissRequest = onDismissRequest,
                showHandle = showHandle,
                modifier =
                    modifier
                        .align(Alignment.BottomCenter)
                        .animateEnterExit(
                            enter = slideInVertically(motion.enter.tween()) { it },
                            exit = slideOutVertically(motion.exit.tween()) { it },
                        ),
                content = content,
            )
        }
    }
}

/**
 * 그려지면 바로 열리는 시트. 쓰는 쪽이 조건문으로 넣고 빼는 방식이라 여는 움직임만 있고 닫을 때는 바로 사라진다.
 * 닫는 움직임까지 필요하면 `visible`을 받는 버전을 쓴다.
 */
@Composable
fun LearnRunSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    showHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    LearnRunSheet(
        visible = true,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        showHandle = showHandle,
        content = content,
    )
}

/**
 * 창 위에 띄우는 하단 시트. 화면 전체를 덮는 레이어를 둘 수 없는 곳(목록 안 항목에서 여는 시트 등)에서 쓴다.
 * 모양·색·손잡이·안쪽 여백은 [LearnRunSheet]와 같고, 끌어내려 닫기는 Material `ModalBottomSheet`가 맡는다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnRunModalSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = LearnRunTheme.shapes.sheet,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        scrimColor = colors.scrim,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = spacing.md, bottom = spacing.section)
                    .size(LearnRunTheme.sizes.sheetHandleWidth, LearnRunTheme.sizes.sheetHandleHeight)
                    .clip(LearnRunTheme.shapes.pill)
                    .background(colors.cardLip),
            )
        },
    ) {
        Column(
            Modifier.padding(start = spacing.xl, end = spacing.xl, bottom = spacing.xxl),
            content = content,
        )
    }
}

@Composable
private fun SheetBody(
    onDismissRequest: () -> Unit,
    showHandle: Boolean,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.sheet
    val keycap = LearnRunTheme.elevation.sheet
    Column(
        modifier =
            modifier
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

@Preview(name = "손잡이 없음 · visible", heightDp = 320)
@Composable
private fun LearnRunSheetNoHandlePreview() {
    PreviewScreen {
        Box(Modifier.fillMaxWidth().size(width = 358.dp, height = 260.dp)) {
            LearnRunSheet(visible = true, onDismissRequest = {}, showHandle = false) {
                Text("단계 시트 내용", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            }
        }
    }
}
