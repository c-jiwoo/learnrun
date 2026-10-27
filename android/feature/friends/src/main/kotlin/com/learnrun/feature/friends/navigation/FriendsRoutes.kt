package com.learnrun.feature.friends.navigation

import android.net.Uri

/**
 * 014 친구 route(T039, contracts/android-interfaces.md 화면 표). app의 NavHost가 이 route로 화면을 붙인다. 친구 탭은 하단 탭 route
 * `friends`이고, 설정 > 친구는 설정 항목 route(`settings/friends`)다.
 */
object FriendsRoutes {
    const val HOME = "friends"
    const val CODE_ARG = "code"
    const val ADD = "friends/add?$CODE_ARG={$CODE_ARG}"
    const val SETTINGS = "settings/friends"
    const val BLOCKS = "settings/friends/blocks"

    /** 링크로 받은 코드가 있으면 입력칸에 채워 연다. */
    fun add(code: String? = null): String = if (code == null) "friends/add" else "friends/add?$CODE_ARG=${Uri.encode(code)}"
}
