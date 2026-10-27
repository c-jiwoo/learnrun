import java.util.Properties

// 009 달리기 결과 리포트 화면·종료 처리·기록 카드. 계산은 core:domain의 report 패키지에 두고, 이 모듈은 화면과 종료 처리 순서를 둔다.
// 고도 조회·기기 보조값 저장(core:data)은 core:domain port로 받아 Hilt로 주입한다. feature 모듈은 core:data를 직접 참조하지 않는다.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.junit5)
}

// 카카오맵 앱 키와 사용 플래그. Gradle property(-P, ~/.gradle/gradle.properties)가 있으면 그 값을, 없으면 android/local.properties 값을 쓴다.
// 둘 다 저장소에 커밋하지 않는다. 값이 없으면 키는 빈 문자열, 플래그는 false라 RouteCanvas로 그린다(research 5절).
val localProperties =
    providers
        .fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText
        .map { text -> Properties().apply { load(text.reader()) } }

fun learnrunProperty(name: String): String =
    providers.gradleProperty(name).orNull
        ?: localProperties.orNull?.getProperty(name)
        ?: ""

val kakaoNativeAppKey = learnrunProperty("learnrun.kakaoNativeAppKey").trim()
val kakaoMapEnabled = learnrunProperty("learnrun.kakaoMapEnabled").trim().toBoolean()

android {
    namespace = "com.learnrun.feature.report"
    compileSdk = 37

    defaultConfig {
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "KAKAO_NATIVE_APP_KEY", "\"$kakaoNativeAppKey\"")
        buildConfigField("boolean", "KAKAO_MAP_ENABLED", "$kakaoMapEnabled")
    }

    buildTypes {
        release {
            // 지도 타일 요청으로 보이는 영역이 카카오로 가는 것을 001이 허용할지 정하기 전까지 release는 property 값과 상관없이 끈다(research 5절).
            // app의 benchmark 빌드도 matchingFallbacks로 이 release 변형을 쓴다.
            buildConfigField("boolean", "KAKAO_MAP_ENABLED", "false")
            buildConfigField("String", "KAKAO_NATIVE_APP_KEY", "\"\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // ViewModel이 저장 실패를 android.util.Log로 남긴다. JUnit5 JVM 테스트에서 Log 호출이 예외를 던지지 않게 기본값을 돌려준다.
        unitTests.isReturnDefaultValues = true
        // Robolectric SDK 36 sandbox가 JDK 내부 SharedSecrets로 FileDescriptor를 만든다. JDK 17+에서는 export를 열어 줘야 한다.
        unitTests.all {
            it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
        }
    }
}

// release 플래그 고정(KakaoMapBuildConfigTest)을 release BuildConfig로 확인하려고 release 단위 테스트를 켠다.
// 나머지 테스트는 debug에서만 돌린다.
androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}

tasks.matching { it.name == "testReleaseUnitTest" }.configureEach {
    (this as Test).filter.includeTestsMatching("com.learnrun.feature.report.route.KakaoMapBuildConfigTest")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:designsystem"))

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // 결과 화면 route(FR-037)와 기록 카드 사진 선택(PickVisualMedia).
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    // 경로 지도(KakaoRouteMap). armeabi-v7a·arm64-v8a 네이티브 라이브러리만 있어 x86_64 에뮬레이터·JVM 테스트에서는 초기화하지 않는다.
    implementation(libs.kakao.maps)

    // 손계산 표본·샘플 기록으로 종료 처리와 화면을 확인한다.
    testImplementation(project(":core:fixtures"))
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    // Compose 화면은 Robolectric(JUnit4)으로도 본다.
    testRuntimeOnly(libs.junit5.vintage.engine)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(project(":core:fixtures"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
