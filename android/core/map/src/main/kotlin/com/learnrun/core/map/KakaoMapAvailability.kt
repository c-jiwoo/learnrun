package com.learnrun.core.map

import android.os.Build

/**
 * 카카오맵을 쓸 수 있는지(009 research 5절, 017 FR-009). 결과 화면과 달리기 화면이 같은 조건을 쓴다.
 * 플래그(release는 false 고정)가 꺼져 있거나, 앱 키가 비었거나, SDK 초기화에 실패했거나, 기기 ABI가 SDK 지원 대상이 아니면 못 쓴다.
 * 지도를 띄운 뒤 나는 오류(`MapLifeCycleCallback.onMapError`)는 화면이 따로 받아 대체 화면으로 바꾼다.
 */
object KakaoMapAvailability {
    // SDK가 네이티브 라이브러리를 이 두 ABI로만 낸다. x86_64 에뮬레이터·JVM 테스트에서는 쓰지 않는다.
    val SUPPORTED_ABIS: Set<String> = setOf("armeabi-v7a", "arm64-v8a")

    fun supportsAbi(abis: List<String>): Boolean = abis.any { it in SUPPORTED_ABIS }

    fun usable(
        enabled: Boolean,
        appKey: String,
        sdkInitialized: Boolean,
        abis: List<String>,
    ): Boolean = enabled && appKey.isNotBlank() && supportsAbi(abis) && sdkInitialized

    /** 이 빌드·기기에서 쓸 수 있는지. JVM 테스트와 x86_64 에뮬레이터는 항상 false다. */
    fun current(): Boolean =
        usable(
            enabled = KakaoMapConfig.enabled,
            appKey = KakaoMapConfig.appKey,
            sdkInitialized = KakaoMapInitializer.isInitialized,
            abis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        )
}
