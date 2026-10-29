package com.learnrun.app.navigation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe

/**
 * 탭 화면은 하단 메뉴 아일랜드 아래까지 그려서 [performScrollTo]만 하면 항목이 아일랜드에 가린 채 멈출 수 있다.
 * 사용자처럼 항목이 아일랜드 위로 올라올 때까지 조금 더 끌어올린다.
 */
fun SemanticsNodeInteractionsProvider.scrollAboveNavIsland(tag: String): SemanticsNodeInteraction {
    val node = onNodeWithTag(tag).performScrollTo()
    val islandTop =
        onNodeWithTag(NavigationTestTags.NAV_ISLAND)
            .fetchSemanticsNode()
            .boundsInRoot.top
    val overlap = node.fetchSemanticsNode().boundsInRoot.bottom - islandTop
    if (overlap > 0) {
        // 끌기는 touch slop을 넘은 뒤부터 스크롤되고, 천천히 끌어 fling으로 더 밀리지 않게 한다.
        onRoot().performTouchInput {
            val distance = overlap + viewConfiguration.touchSlop + 1f
            swipe(Offset(centerX, centerY), Offset(centerX, centerY - distance), durationMillis = 1_000)
        }
    }
    return node
}
