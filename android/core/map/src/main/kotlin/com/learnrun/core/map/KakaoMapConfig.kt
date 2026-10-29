package com.learnrun.core.map

/**
 * 카카오맵 사용 플래그와 앱 키(009 research 5절). release는 001 결정 전까지 플래그 false·빈 키로 고정이다.
 * 결과 화면(009)과 달리기 화면(017)이 이 값 하나만 본다. release 고정을 풀 때도 core:map의 build.gradle.kts만 바꾼다.
 */
object KakaoMapConfig {
    val enabled: Boolean get() = BuildConfig.KAKAO_MAP_ENABLED

    val appKey: String get() = BuildConfig.KAKAO_NATIVE_APP_KEY
}
