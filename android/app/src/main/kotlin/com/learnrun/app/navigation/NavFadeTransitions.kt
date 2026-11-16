package com.learnrun.app.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.DefaultNavTransitions

private typealias NavScope = AnimatedContentTransitionScope<NavBackStackEntry>

/**
 * NavHost 화면 전환을 모두 페이드로 맞춘다. [instant]가 참인 전환(하단 탭으로 탭 첫 화면끼리 바꿀 때)만 바로 바꾼다.
 *
 * 뒤로 제스처는 Navigation Compose가 predictive back 전환을 따로 쓴다. 기본값은 나가는 화면을 0.7배로 줄이기만 하고 페이드하지 않아서,
 * 왼쪽 위 뒤로 키(popBackStack)는 페이드로, 뒤로 제스처는 화면이 줄어들며 나갔다. 화면 안 `BackHandler`가 있는 화면은
 * 제스처도 popBackStack으로 가서 페이드였기 때문에 같은 화면도 뒤로 가는 방법에 따라 결과가 달랐다(S15P31E104-650).
 * predictive back 전환도 pop 전환과 같은 페이드를 써서, 제스처를 끄는 정도가 페이드 진행을 움직인다.
 */
internal class NavFadeTransitions(
    private val instant: (NavScope) -> Boolean = { false },
) {
    val enter: NavScope.() -> EnterTransition = {
        if (instant(this)) EnterTransition.None else DefaultNavTransitions.enterTransition(this)
    }

    val exit: NavScope.() -> ExitTransition = {
        if (instant(this)) ExitTransition.None else DefaultNavTransitions.exitTransition(this)
    }

    // 홈 탭으로 갈 때는 popUpTo로 홈까지 되돌아가는 pop이라 pop 전환에도 같은 조건을 건다.
    val popEnter: NavScope.() -> EnterTransition = enter

    val popExit: NavScope.() -> ExitTransition = exit

    val predictivePopEnter: NavScope.(Int) -> EnterTransition = { popEnter() }

    val predictivePopExit: NavScope.(Int) -> ExitTransition = { popExit() }
}
