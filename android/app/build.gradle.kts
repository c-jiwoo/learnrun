// phone 앱. fakeDebug는 서버 없이 Room + FakeFoundationApi, serverDebug는 Room + Retrofit으로 동작한다.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.junit5)
}

// 014 친구 push(FCM). Firebase 프로젝트가 정해져 google-services.json을 넣기 전에는 플러그인을 적용하지 않는다.
// 그동안 FirebaseApp이 초기화되지 않아 FCM token 등록·수신은 아무것도 하지 않고, 빌드·테스트는 그대로 돈다(T074).
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.learnrun.app"
    compileSdk = 37

    defaultConfig {
        // watch 앱과 Data Layer로 통신하려면 applicationId가 같아야 한다.
        applicationId = "com.learnrun"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "api"
    productFlavors {
        create("fake") {
            dimension = "api"
            applicationIdSuffix = ".fake"
            buildConfigField("boolean", "USE_PLATFORM_WATCH_ADAPTERS", "false")
        }
        create("server") {
            dimension = "api"
            buildConfigField("boolean", "USE_PLATFORM_WATCH_ADAPTERS", "true")
        }
    }

    // 팀 공용 debug 키. Google 로그인 Android OAuth client에 이 키 SHA-1 하나만 등록하고,
    // 팀원 PC·Jenkins·wear 앱이 같은 서명을 쓰게 한다(Data Layer도 phone과 watch 서명이 같아야 한다).
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // 009 Macrobenchmark(:benchmark) 대상. release 설정을 그대로 쓰고 기기에 설치할 수 있게 debug 키로만 서명한다.
        // profileable 선언은 src/benchmark/AndroidManifest.xml에만 둬서 release에는 들어가지 않는다.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    // Robolectric UI 테스트가 strings.xml 등 앱 리소스를 읽는다.
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric SDK 36 sandbox가 JDK 내부 SharedSecrets로 FileDescriptor를 만든다. JDK 17+에서는 export를 열어 줘야 한다.
        unitTests.all { it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED") }
    }
}

androidComponents {
    // fake API는 운영 빌드와 운영 빌드를 재는 benchmark 빌드에 들어가지 않는다.
    beforeVariants { variant ->
        if (variant.buildType in setOf("release", "benchmark") && variant.productFlavors.contains("api" to "fake")) {
            variant.enable = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

configurations.maybeCreate("fakeDebugImplementation")

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    // 017 카카오맵 SDK 초기화(KakaoMapInitializer)를 앱 시작 때 부른다.
    implementation(project(":core:map"))
    implementation(project(":feature:foundation"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:assessment"))
    implementation(project(":feature:fatigue"))
    implementation(project(":feature:stage"))
    implementation(project(":feature:tracking"))
    implementation(project(":feature:interval"))
    implementation(project(":feature:prerun"))
    // 009 결과 화면. 지금은 앱 시작 때 카카오맵 SDK 초기화(KakaoMapInitializer)만 쓴다.
    implementation(project(":feature:report"))
    implementation(project(":feature:records"))
    // 010 AI 피드백. 009 결과 화면 AI 자리(AiFeedbackSource) 구현을 Hilt로 넘긴다.
    implementation(project(":feature:feedback"))
    implementation(project(":feature:engagement"))
    // 014 친구 탭·친구 추가·설정 > 친구·차단 목록.
    implementation(project(":feature:friends"))
    // 014 친구 push 수신과 token 등록.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)
    // 009 T079 통합 테스트가 008 FatigueFinalizerImpl을 직접 만든다. 앱 바인딩은 008 실시간 세션(008 T043·T044)이 들어온 뒤 008이 한다.
    testImplementation(project(":feature:fatigue"))
    debugImplementation(project(":core:fixtures"))
    debugImplementation(project(":prototype"))
    "fakeDebugImplementation"(libs.room.ktx)
    // 015 러닝 시뮬레이터와 웹 대시보드 서버. release에는 들어가지 않는다.
    debugImplementation(project(":core:simulator"))
    debugImplementation(libs.nanohttpd)
    debugImplementation(libs.nanohttpd.websocket)
    // 009 Macrobenchmark 진입점(src/benchmark)이 결과 화면에 넣을 기록과 DEM 지연 fake를 만든다. release에는 들어가지 않는다.
    "benchmarkImplementation"(project(":core:fixtures"))
    "benchmarkImplementation"(libs.room.runtime)
    "benchmarkImplementation"(libs.paging.compose)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    implementation(libs.work.runtime.ktx)

    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.vintage.engine)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.robolectric)
    // 005 P8은 실제 계정 Room에 시작 조건을 저장하고 GPS 인계 순서를 함께 검증한다.
    testImplementation(libs.room.ktx)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    // SC-006 측정(OfflineSyncLatencyTest). core:data가 implementation으로 둔 Room·Retrofit·coroutines 타입을 테스트가 직접 쓴다.
    // 013 Polish 계약·장시간·개인정보 instrumentation 테스트가 워치 대역과 표본을 쓴다(T044~T046).
    androidTestImplementation(project(":core:fixtures"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.work.testing)
    androidTestImplementation(libs.room.runtime)
    androidTestImplementation(libs.retrofit)
    androidTestImplementation(libs.kotlinx.coroutines.android)
}
