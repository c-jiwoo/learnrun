package com.learnrun.app

// MVP2 기능은 플래그로 숨긴다. friendsEnabled는 친구 탭·설정 그룹(014, FR-026·FR-027)을 연다.
data class AppFeatureFlags(
    val friendsEnabled: Boolean = false,
) {
    companion object {
        /**
         * 빌드 종류별 값(014 T071). debug는 친구 기능을 켜서 개발·기기 확인에 쓰고, release는 MVP2 출시 결정 때 켠다. 그 전까지 release에는
         * 친구 탭·설정 그룹·친구 링크 수신이 없다.
         */
        fun forBuild(): AppFeatureFlags = AppFeatureFlags(friendsEnabled = BuildConfig.DEBUG)
    }
}
