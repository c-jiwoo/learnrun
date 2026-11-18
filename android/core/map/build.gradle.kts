import java.util.Properties

// 017 카카오맵 SDK 공용 모듈. 009 결과 화면 경로 지도와 006 달리기 화면 지도가 같은 초기화·사용 조건·release 차단을 쓴다.
// SDK는 designsystem에 넣지 않는다. 네이티브 라이브러리가 모든 화면 모듈·미리보기·Robolectric 테스트로 번지지 않게 이 모듈만 둔다.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.android.junit5)
}

// 카카오맵 앱 키와 사용 플래그. Gradle property(-P, ~/.gradle/gradle.properties)가 있으면 그 값을, 없으면 android/local.properties 값을 쓴다.
// 둘 다 저장소에 커밋하지 않는다. 값이 없으면 키는 빈 문자열, 플래그는 false라 지도 배경 없는 그림으로 대신 그린다(009 research 5절).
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
    namespace = "com.learnrun.core.map"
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
            // 지도 타일 요청으로 보이는 영역이 카카오로 가는 것을 001이 허용할지 정하기 전까지 release는 property 값과 상관없이 끈다(009 research 5절, 017 FR-013).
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

    // 지도 pause 덮개 테스트(MapPauseControllerTest)가 Robolectric View·Bitmap을 쓴다.
    testOptions {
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
    (this as Test).filter.includeTestsMatching("com.learnrun.core.map.KakaoMapBuildConfigTest")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // armeabi-v7a·arm64-v8a 네이티브 라이브러리만 있다. 지도를 그리는 모듈이 SDK 타입을 쓰므로 api로 넘긴다.
    api(libs.kakao.maps)

    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testRuntimeOnly(libs.junit5.vintage.engine)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
