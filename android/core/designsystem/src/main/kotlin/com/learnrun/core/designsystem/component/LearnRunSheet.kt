package com.learnrun.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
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
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    // 참이면 반쯤 펼친 상태 없이 열고 닫는다. 끌어내리거나 뒤로 가기를 누르면 중간에 멈추지 않고 바로 닫힌다.
    skipPartiallyExpanded: Boolean = false,
    // 참이면 아래에서 올라오는 애니메이션 없이 펼친 채로 나타난다. 다른 화면에 다녀와 이미 열려 있던 시트를 다시 그릴 때 쓴다.
    startExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val density = LocalDensity.current
    val sheetState =
        if (startExpanded) {
            remember(skipPartiallyExpanded) {
                SheetState(
                    skipPartiallyExpanded = skipPartiallyExpanded,
                    positionalThreshold = { with(density) { SHEET_POSITIONAL_THRESHOLD.toPx() } },
                    velocityThreshold = { with(density) { SHEET_VELOCITY_THRESHOLD.toPx() } },
                    initialValue = SheetValue.Expanded,
                )
            }
        } else {
            rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
        }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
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
    val drag = rememberSheetDrag(onDismissRequest)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .onSizeChanged { drag.heightPx = it.height }
                .graphicsLayer { translationY = drag.offset }
                // 손잡이나 시트를 끌어내리면 따라 내려오고, 충분히 끌거나 빠르게 튕기면 닫는다. 안쪽 스크롤이 맨 위면 남은 끌기를 받는다.
                .nestedScroll(drag.connection)
                .draggable(
                    state = drag.draggable,
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity -> drag.settle(velocity) },
                ).semantics {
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

/**
 * 시트 끌어내리기 상태. [offset]만큼 아래로 밀어 그리고, 손을 떼면 [settle]이 닫을지 되돌릴지 정한다.
 * 끄는 동안의 값은 같은 프레임에 여러 번 와도 바로 쌓이게 상태에 직접 더하고, 되돌리는 움직임만 코루틴으로 돌린다.
 */
private class SheetDrag(
    private val scope: CoroutineScope,
    private val flingThreshold: Float,
    private val exitMillis: Long,
    private val onDismissRequest: () -> Unit,
) {
    var offset by mutableFloatStateOf(0f)
        private set
    var heightPx = 0
    private var settling: Job? = null

    /** [delta]만큼 옮기고 실제로 옮긴 양을 돌려준다. 시트는 제자리보다 위로 올라가지 않는다. */
    fun dragBy(delta: Float): Float {
        settling?.cancel()
        val next = (offset + delta).coerceAtLeast(0f)
        val used = next - offset
        offset = next
        return used
    }

    val draggable = DraggableState { delta -> dragBy(delta) }

    val connection =
        object : NestedScrollConnection {
            // 내려온 시트를 다시 올릴 때는 안쪽 스크롤보다 먼저 시트를 올린다.
            override fun onPreScroll(
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (available.y >= 0f || offset <= 0f) return Offset.Zero
                return Offset(0f, dragBy(available.y))
            }

            // 안쪽 스크롤이 맨 위라 남은 아래 끌기는 시트를 내린다.
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                return Offset(0f, dragBy(available.y))
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset <= 0f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }

    fun settle(velocity: Float) {
        if (offset > heightPx * DISMISS_FRACTION || (offset > 0f && velocity > flingThreshold)) {
            onDismissRequest()
            // 쓰는 쪽이 닫기를 받아들이면 닫는 움직임이 끝나며 이 scope도 끝난다. 그 뒤에도 남아 있으면 닫기를 거절한 것이라 제자리로 올린다.
            settling =
                scope.launch {
                    delay(exitMillis + REFUSED_GRACE_MILLIS)
                    animateBack()
                }
        } else {
            settling = scope.launch { animateBack() }
        }
    }

    private suspend fun animateBack() {
        animate(offset, 0f) { value, _ -> offset = value }
    }

    private companion object {
        // 시트 높이의 이 비율보다 더 끌면 닫는다.
        const val DISMISS_FRACTION = 0.25f

        // 닫는 움직임(motion.exit)이 끝나고 composition에서 빠지기까지 여유.
        const val REFUSED_GRACE_MILLIS = 100L
    }
}

@Composable
private fun rememberSheetDrag(onDismissRequest: () -> Unit): SheetDrag {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismiss by rememberUpdatedState(onDismissRequest)
    // 손을 뗄 때 이 속도(초당)보다 빠르게 아래로 튕기면 끈 거리가 짧아도 닫는다. 값은 기기에서 손으로 튕겨 보며 정했다.
    val flingThreshold = with(density) { SHEET_FLING_THRESHOLD.toPx() }
    val exitMillis =
        LearnRunTheme.motion.exit.durationMillis
            .toLong()
    return remember(scope, flingThreshold, exitMillis) { SheetDrag(scope, flingThreshold, exitMillis) { dismiss() } }
}

private val SHEET_FLING_THRESHOLD = 125.dp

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

// Material3 BottomSheetDefaults의 끌기 판정 기본값(56dp·125dp). 공개되지 않아 같은 값을 둔다. rememberModalBottomSheetState와 같은 손맛을 낸다.
private val SHEET_POSITIONAL_THRESHOLD = 56.dp
private val SHEET_VELOCITY_THRESHOLD = 125.dp
