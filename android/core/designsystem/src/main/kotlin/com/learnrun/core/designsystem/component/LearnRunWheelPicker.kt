package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Velocity
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlin.math.abs
import kotlin.math.roundToInt

/** 휠에 보이는 줄 수(DESIGN.md 휠 피커). 가운데 줄이 선택 줄이다. */
private const val WHEEL_VISIBLE_ROWS = 5
private const val WHEEL_SIDE_ROWS = WHEEL_VISIBLE_ROWS / 2

/**
 * 위아래로 굴려 하나를 고르는 휠 한 열(019 research R2). 줄 높이는 `sizes.wheelRow`, 보이는 줄은 5개이고 가운데가 선택 줄이다.
 * 손을 떼면 가까운 줄에 맞춰 멈추고(snap), 멈춘 줄을 [onSelect]로 알린다. 위아래 줄을 누르면 그 값을 알리고 그 줄로 굴러간다.
 * [onSelectedClick]을 주면 선택된 줄을 눌렀을 때 직접 입력 등의 동작을 열 수 있다. 접근성 클릭도 같은 동작이다.
 * [selectedIndex]를 밖에서 바꾸면(범위 끝 고정 등) 그 줄로 옮긴다. [items]가 바뀌어도 같다.
 *
 * 접근성 서비스에는 열 하나를 조절 가능한 값으로 보여 준다. [label]과 지금 값을 읽고, 늘리기·줄이기와 값 바로 정하기 동작을 준다.
 * [modifier]의 test tag는 열 전체에 붙는다. 가로 폭은 쓰는 쪽이 정한다(`Modifier.weight` 등).
 *
 * 끝 값에 닿은 뒤 남은 스크롤·플링은 휠이 받아 버린다. 바깥 [LearnRunSheet]로 넘기면 휠을 끝까지 굴린 손짓이 시트 닫기로 이어져
 * 고르던 값이 사라진다.
 */
@Composable
fun LearnRunWheelPicker(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    onSelectedClick: (() -> Unit)? = null,
) {
    require(items.isNotEmpty()) { "휠에 보일 값이 없다" }
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val typography = LearnRunTheme.typography
    val target = selectedIndex.coerceIn(items.indices)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = target)
    val select by rememberUpdatedState(onSelect)
    val centered by remember(state) { derivedStateOf { state.centeredIndex() } }
    val lastIndex by rememberUpdatedState(items.lastIndex)
    // 마지막으로 알린 값. 접근성 동작을 연달아 부르면 다시 그리기 전이라도 여기서 이어 센다.
    val latest = remember { IntArray(1) { target } }
    SideEffect { latest[0] = target }
    // 손으로 끌었는지. 프로그램이 옮긴 스크롤(값 맞추기·접근성 동작)이 멈출 때는 값을 알리지 않는다.
    val userDragged = remember { BooleanArray(1) }
    val request = { index: Int ->
        val next = index.coerceIn(0, lastIndex)
        if (next != latest[0]) {
            latest[0] = next
            select(next)
        }
    }

    LaunchedEffect(state) {
        state.interactionSource.interactions.collect { if (it is DragInteraction.Start) userDragged[0] = true }
    }
    // 손으로 굴리고 snap까지 끝나 멈춘 줄을 알린다.
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                if (userDragged[0]) {
                    userDragged[0] = false
                    request(state.centeredIndex())
                }
            }
    }
    // 고른 값이 바뀌었거나 값 목록이 바뀌면 그 줄로 굴린다. 손으로 굴리는 중에는 손을 따른다.
    // 값을 알리는 쪽(접근성 동작·줄 누르기)은 select만 부르고 스크롤은 여기서 한 번만 한다.
    LaunchedEffect(target, items.size) {
        val dragging = state.isScrollInProgress && userDragged[0]
        if (!dragging && state.centeredIndex() != target) state.animateScrollToItem(target)
    }

    val step = { delta: Int ->
        val next = (latest[0] + delta).coerceIn(items.indices)
        val moved = next != latest[0]
        request(next)
        moved
    }
    val increase = stringResource(R.string.wheel_increase)
    val decrease = stringResource(R.string.wheel_decrease)
    val surface = colors.surface
    Box(
        modifier =
            modifier
                .height(sizes.wheelRow * WHEEL_VISIBLE_ROWS)
                .clearAndSetSemantics {
                    if (label != null) contentDescription = label
                    stateDescription = items[target]
                    if (onSelectedClick != null) {
                        onClick {
                            onSelectedClick()
                            true
                        }
                    }
                    progressBarRangeInfo =
                        ProgressBarRangeInfo(
                            current = target.toFloat(),
                            range = 0f..lastIndex.coerceAtLeast(1).toFloat(),
                            steps = (lastIndex - 1).coerceAtLeast(0),
                        )
                    setProgress { value ->
                        request(value.roundToInt())
                        true
                    }
                    customActions =
                        listOf(
                            CustomAccessibilityAction(increase) { step(1) },
                            CustomAccessibilityAction(decrease) { step(-1) },
                        )
                },
    ) {
        // 선택 줄 바탕. 열 뒤 가운데에 깐다.
        Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(sizes.wheelRow)
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.surfaceSunken),
        )
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().nestedScroll(ConsumeWheelOverscroll),
            contentPadding = PaddingValues(vertical = sizes.wheelRow * WHEEL_SIDE_ROWS),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = state, snapPosition = SnapPosition.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(items) { index, item ->
                val selected = index == centered
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(sizes.wheelRow)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                if (index == target && onSelectedClick != null) onSelectedClick() else request(index)
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = item,
                        style = if (selected) typography.title else typography.body,
                        color = if (selected) colors.textPrimary else colors.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        // 위아래 두 줄을 흐리게 덮는다.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(sizes.wheelRow * WHEEL_SIDE_ROWS)
                .background(Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)))),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sizes.wheelRow * WHEEL_SIDE_ROWS)
                .background(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface))),
        )
    }
}

/** 휠 끝에서 남은 스크롤·플링을 바깥으로 넘기지 않는다. 휠 안에서 쓰고 남은 양만 받으므로 휠 스크롤은 그대로다. */
private object ConsumeWheelOverscroll : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = available

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = available
}

/** 열 가운데(선택 줄)에 가장 가까운 항목. 아직 배치 전이면 첫 항목 index다. */
private fun LazyListState.centeredIndex(): Int {
    val info = layoutInfo
    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index ?: firstVisibleItemIndex
}

/** 휠 여러 열을 나란히 두는 줄. 열 사이 간격은 `spacing.sm`이고 세로 가운데에 맞춘다. 단위 글자 등 열 밖 글자도 같이 넣는다. */
@Composable
fun LearnRunWheelRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Preview(name = "휠 · 가운데 · 맨 위 · 맨 아래")
@Composable
private fun LearnRunWheelPickerPreview() {
    PreviewScreen {
        val hours = (1..12).map { it.toString() }
        LearnRunWheelRow(Modifier.background(LearnRunTheme.colors.surface)) {
            LearnRunWheelPicker(items = hours, selectedIndex = 6, onSelect = {}, modifier = Modifier.weight(1f))
            LearnRunWheelPicker(items = hours, selectedIndex = 0, onSelect = {}, modifier = Modifier.weight(1f))
            LearnRunWheelPicker(items = hours, selectedIndex = hours.lastIndex, onSelect = {}, modifier = Modifier.weight(1f))
        }
    }
}
