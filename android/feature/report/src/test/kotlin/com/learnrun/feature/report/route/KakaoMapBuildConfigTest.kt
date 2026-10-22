package com.learnrun.feature.report.route

import com.learnrun.feature.report.BuildConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

// T082: release 빌드는 001이 카카오맵 사용을 정하기 전까지 learnrun.kakaoMapEnabled 값과 상관없이 플래그가 꺼져 있다(research 5절).
// testReleaseUnitTest는 이 클래스만 돈다(build.gradle.kts). -Plearnrun.kakaoMapEnabled=true로 돌려도 통과해야 한다.
class KakaoMapBuildConfigTest {
    @Test
    fun `release 빌드는 property 값과 상관없이 카카오맵 플래그가 꺼져 있다`() {
        if (BuildConfig.BUILD_TYPE == "release") {
            assertFalse(BuildConfig.KAKAO_MAP_ENABLED)
        }
    }

    @Test
    fun `release 빌드에는 카카오 앱 키가 들어가지 않는다`() {
        if (BuildConfig.BUILD_TYPE == "release") {
            assertEquals("", BuildConfig.KAKAO_NATIVE_APP_KEY)
        }
    }
}
