package com.learnrun.core.designsystem.component

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState

/**
 * 목록에 한 번이라도 그려진 항목의 높이를 순서별로 기억한다. 맨 위까지 남은 거리를 픽셀 단위로 셀 때 쓴다.
 *
 * `animateScrollToItem`은 화면 밖 항목 높이를 모르니 보이는 항목 평균으로 거리를 어림한다. 기록 탭처럼 위쪽에 키 큰 카드
 * (누적 거리 장면)가 있으면 어림이 짧아서, 스프링이 어림한 곳에서 거의 멈췄다가 0 속도로 다시 출발했다.
 * 기기에서 누적 거리 카드가 맨 위에 걸린 채 0.2초 넘게 움직이지 않았다(S15P31E104-619).
 */
internal class ListItemSizes {
    private val sizes = HashMap<Int, Int>()

    fun record(
        index: Int,
        size: Int,
    ) {
        sizes[index] = size
    }

    fun record(info: LazyListLayoutInfo) {
        info.visibleItemsInfo.forEach { record(it.index, it.size) }
    }

    /** 맨 위에서 [index]번째 항목 앞까지의 거리에 그 항목 안에서 내려간 [offset]을 더한다. 높이를 모르는 항목은 아는 높이의 평균으로 채운다. */
    fun distanceToTop(
        index: Int,
        offset: Int,
        spacing: Int,
    ): Float {
        if (index <= 0) return offset.toFloat()
        val fallback = if (sizes.isEmpty()) 0f else sizes.values.average().toFloat()
        var distance = offset.toFloat()
        for (i in 0 until index) distance += (sizes[i]?.toFloat() ?: fallback) + spacing
        return distance
    }
}

/**
 * 진행률이 [previous]에서 [progress]로 갈 때 남은 거리 [remaining] 가운데 이번 프레임에 옮길 거리.
 * 남은 거리를 매 프레임 다시 재므로, 어림한 높이가 실제와 달라도 멈추지 않고 진행률 1에서 정확히 맨 위에 닿는다.
 */
internal fun scrollToTopStep(
    remaining: Float,
    previous: Float,
    progress: Float,
): Float {
    if (remaining <= 0f) return 0f
    if (progress >= 1f || previous >= 1f) return remaining
    return remaining * ((progress - previous) / (1f - previous)).coerceIn(0f, 1f)
}

/**
 * 목록을 [spec] 길이 동안 맨 위로 올린다. 지나온 항목 높이([sizes])로 남은 거리를 재고 매 프레임 남은 거리의 비율만큼 옮겨,
 * 높이를 모르는 항목이 있어도 중간에 멈칫하지 않는다. 끝나고도 위가 남아 있으면(그동안 항목 높이가 바뀐 경우) 맨 위로 맞춘다.
 */
internal suspend fun LazyListState.animateScrollToTop(
    sizes: ListItemSizes,
    spec: AnimationSpec<Float>,
) {
    scroll {
        fun remaining(): Float {
            val info = layoutInfo
            sizes.record(info)
            return sizes.distanceToTop(firstVisibleItemIndex, firstVisibleItemScrollOffset, info.mainAxisItemSpacing)
        }
        var previous = 0f
        animate(0f, 1f, animationSpec = spec) { progress, _ ->
            val step = scrollToTopStep(remaining(), previous, progress)
            previous = progress
            if (step > 0f) scrollBy(-step)
        }
    }
    if (canScrollBackward) scrollToItem(0)
}
