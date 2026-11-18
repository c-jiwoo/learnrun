package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow

/** 하단 메뉴 항목 하나. [icon]은 lucide drawable이다. [testTag]는 항목, [labelTestTag]는 항목 글자에 붙는다. */
@Immutable
data class LearnRunNavItem(
    val label: String,
    @param:DrawableRes val icon: Int,
    val testTag: String? = null,
    val labelTestTag: String? = null,
)

/**
 * 화면 위에 떠 있는 하단 메뉴 아일랜드가 화면 아래에서 가리는 높이(아래 여백·내비게이션 바 포함). 아일랜드 아래에 그리지 않는 화면에서는 0이다.
 * 아일랜드 아래까지 그리는 화면은 바탕을 화면 끝까지 칠하고, 스크롤 안쪽 끝이나 아래 카드에서만 이 값만큼 피한다.
 */
val LocalNavIslandInset = compositionLocalOf { 0.dp }

/** 하단 바에서 지금 탭을 다시 눌렀을 때 오는 신호. 탭 첫 화면이 받아 맨 위로 스크롤한다([ScrollToTopOnTabReselect]). */
val LocalTabReselect = staticCompositionLocalOf<Flow<Unit>> { emptyFlow() }

/**
 * 지금 탭을 다시 누르면 이 목록을 맨 위로 부드럽게 올린다. 멀리 내려가 있으면 [RESELECT_TELEPORT_ITEMS]번째 항목까지 바로 옮긴 뒤 올린다.
 * 사이 항목을 모두 다시 그리며 지나가면 무거운 항목에서 버벅인다(S15P31E104-619).
 * 올리는 거리는 스크롤하며 지나온 항목 높이로 재서 정해진 시간(`motion.scrollToTop`) 안에 멈춤 없이 올린다([animateScrollToTop]).
 */
@Composable
fun ScrollToTopOnTabReselect(state: LazyListState) {
    val reselect = LocalTabReselect.current
    val spec = LearnRunTheme.motion.scrollToTop.tween<Float>()
    val sizes = remember(state) { ListItemSizes() }
    LaunchedEffect(state) { snapshotFlow { state.layoutInfo }.collect(sizes::record) }
    LaunchedEffect(state, reselect, spec) {
        reselect.collectLatest {
            scrollToTop(state) {
                if (state.firstVisibleItemIndex > RESELECT_TELEPORT_ITEMS) state.scrollToItem(RESELECT_TELEPORT_ITEMS)
                state.animateScrollToTop(sizes, spec)
            }
        }
    }
}

/** 지금 탭을 다시 누르면 이 화면을 맨 위로 부드럽게 올린다. */
@Composable
fun ScrollToTopOnTabReselect(state: ScrollState) {
    val reselect = LocalTabReselect.current
    val spec = LearnRunTheme.motion.scrollToTop.tween<Float>()
    LaunchedEffect(state, reselect, spec) {
        reselect.collectLatest {
            // 멈추기와 이동을 별도 스크롤로 나누지 않는다. 사용자 스크롤을 넘겨받은 같은 구간에서 끝까지 올린다.
            // 그래도 다른 스크롤에 밀리면 이번 신호만 버리고 다음 탭 신호는 계속 받는다(S15P31E104-619).
            try {
                state.scroll(MutatePriority.PreventUserInput) {
                    animate(state.value.toFloat(), 0f, animationSpec = spec) { value, _ ->
                        scrollBy(value - state.value)
                    }
                }
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }
    }
}

// 맨 위로 올리기 전에 이 거리 안으로 바로 옮긴다.
private const val RESELECT_TELEPORT_ITEMS = 3

/**
 * 손가락이나 fling이 스크롤을 잡고 있으면 스크롤 애니메이션이 우선순위에 밀려 CancellationException을 던진다.
 * 전에는 이 예외가 collect까지 끝내 그 화면에서는 다시 눌러도 올라가지 않았다(S15P31E104-619).
 * 탭을 누른 쪽을 우선해 진행 중 스크롤을 먼저 멈추고, 그래도 밀리면 이번 신호만 버린다.
 */
private suspend fun scrollToTop(
    state: ScrollableState,
    scroll: suspend () -> Unit,
) {
    try {
        state.stopScroll(MutatePriority.PreventUserInput)
        scroll()
    } catch (e: CancellationException) {
        // 화면이 닫혀 취소된 것이면 그대로 끝낸다.
        currentCoroutineContext().ensureActive()
    }
}

/**
 * 화면 위에 떠 있는 하단 메뉴 아일랜드. 반투명 흰 알약 안에 항목을 나란히 두고, 고른 항목은 주요 색 키로 띄운다.
 * 알약은 항목 수만큼(`navItemWidth`)만 차지하고 가로 가운데에 놓인다. [modifier]는 알약을 감싸는 가로 전체 영역에 붙는다.
 * 화면 가장자리·아래 여백은 쓰는 쪽에서 정하고, 가리는 높이는 [LocalNavIslandInset]으로 화면에 알린다.
 */
@Composable
fun LearnRunNavIsland(
    items: List<LearnRunNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    // 고른 항목은 lip만 두고 퍼지는 그림자는 아일랜드 그림자에 맡긴다.
    val selectedKeycap = LearnRunTheme.elevation.optionPrimary.copy(shadowColor = Color.Transparent)
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            modifier =
                Modifier
                    .glassKeycap(shape, colors.glassLip, LearnRunTheme.elevation.navIsland)
                    .clip(shape)
                    .background(colors.glass)
                    .padding(LearnRunTheme.sizes.navIslandPadding)
                    .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val content = if (selected) colors.onAccent else colors.textSecondary
                Column(
                    modifier =
                        Modifier
                            .width(LearnRunTheme.sizes.navItemWidth)
                            .then(item.testTag?.let { Modifier.testTag(it) } ?: Modifier)
                            .heightIn(min = LearnRunTheme.sizes.navItemHeight)
                            .then(
                                if (selected) {
                                    Modifier
                                        .keycap(shape, colors.primaryLip, selectedKeycap)
                                        .clip(shape)
                                        .background(colors.primary.brush())
                                } else {
                                    Modifier.clip(shape)
                                },
                            ).selectable(selected = selected, role = Role.Tab) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs, Alignment.CenterVertically),
                ) {
                    Icon(
                        painter = painterResource(item.icon),
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                    Text(
                        text = item.label,
                        color = content,
                        style = LearnRunTheme.typography.micro,
                        maxLines = 1,
                        modifier = item.labelTestTag?.let { Modifier.testTag(it) } ?: Modifier,
                    )
                }
            }
        }
    }
}

/**
 * 반투명 면용 [keycap]. lip을 면 아래에 깔면 반투명 면 너머로 lip 색이 비치므로, 시안(CSS box-shadow)처럼 면 바깥으로 나온 부분만 그린다.
 * 어두운 하늘(우주 지형)에서도 아일랜드 너머로 배경이 비친다.
 */
private fun Modifier.glassKeycap(
    shape: Shape,
    lipColor: Color,
    keycap: Keycap,
): Modifier =
    dropShadow(
        shape = shape,
        shadow = Shadow(radius = keycap.shadowBlur, color = keycap.shadowColor, offset = DpOffset(0.dp, keycap.shadowOffsetY)),
    ).drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        val face = Path().apply { addOutline(outline) }
        clipPath(face, ClipOp.Difference) {
            translate(top = keycap.lip.toPx()) { drawOutline(outline, lipColor) }
        }
    }

private val previewItems =
    listOf(
        LearnRunNavItem("홈", R.drawable.ic_lucide_house),
        LearnRunNavItem("기록", R.drawable.ic_lucide_chart_column),
        LearnRunNavItem("설정", R.drawable.ic_lucide_settings),
    )

@Preview(name = "홈 고름")
@Composable
private fun LearnRunNavIslandHomePreview() {
    PreviewScreen { LearnRunNavIsland(previewItems, selectedIndex = 0, onSelect = {}) }
}

@Preview(name = "설정 고름")
@Composable
private fun LearnRunNavIslandSettingsPreview() {
    PreviewScreen { LearnRunNavIsland(previewItems, selectedIndex = 2, onSelect = {}) }
}
