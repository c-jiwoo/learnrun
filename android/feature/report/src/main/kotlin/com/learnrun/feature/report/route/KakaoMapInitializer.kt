package com.learnrun.feature.report.route

import android.content.Context
import android.os.Build
import com.kakao.vectormap.KakaoMapSdk
import com.learnrun.feature.report.BuildConfig

// 카카오맵 SDK 초기화(research 5절). 앱 시작 때 LearnRunApplication이 한 번 부른다.
// 사용 플래그(KAKAO_MAP_ENABLED, release는 false 고정)가 꺼져 있거나, 앱 키가 비었거나, 기기 ABI가 SDK 지원 대상이 아니면 부르지 않는다.
// 이때 경로 지도는 RouteCanvas로 그린다(RouteMapSelector, T084).
object KakaoMapInitializer {
    // SDK가 네이티브 라이브러리를 이 두 ABI로만 낸다. x86_64 에뮬레이터에서는 초기화하지 않는다.
    internal val SUPPORTED_ABIS = setOf("armeabi-v7a", "arm64-v8a")

    // init이 성공했는지. RouteMapSelector가 카카오맵을 쓸지 고를 때 본다.
    @Volatile
    var isInitialized: Boolean = false
        private set

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        isInitialized =
            initialize(
                enabled = BuildConfig.KAKAO_MAP_ENABLED,
                appKey = BuildConfig.KAKAO_NATIVE_APP_KEY,
                abis = Build.SUPPORTED_ABIS.toList(),
            ) { key -> KakaoMapSdk.init(appContext, key) }
    }

    // 조건을 확인하고 sdkInit을 부른다. init 성공 여부를 돌려준다. 테스트는 sdkInit에 기록용 람다를 넘긴다.
    internal fun initialize(
        enabled: Boolean,
        appKey: String,
        abis: List<String>,
        sdkInit: (String) -> Unit,
    ): Boolean {
        val key = appKey.trim()
        if (!enabled || key.isEmpty() || abis.none { it in SUPPORTED_ABIS }) return false
        // 네이티브 라이브러리 로드 실패 등으로 앱 시작이 막히지 않게 한다. 실패하면 RouteCanvas로 그린다.
        return runCatching { sdkInit(key) }.isSuccess
    }
}
