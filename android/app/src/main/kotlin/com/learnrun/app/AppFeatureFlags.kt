package com.learnrun.app

// MVP2 기능은 플래그로 숨긴다. friendsEnabled는 친구 탭·설정 그룹(014, FR-026·FR-027)을 연다.
data class AppFeatureFlags(
    val friendsEnabled: Boolean = false,
)
