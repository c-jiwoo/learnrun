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

android {
    namespace = "com.learnrun.feature.report"
    compileSdk = 37

    defaultConfig {
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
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

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:designsystem"))
    // 경로 지도(KakaoRouteMap). 키·플래그·SDK 초기화는 017에서 core:map으로 옮겼다.
    implementation(project(":core:map"))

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
