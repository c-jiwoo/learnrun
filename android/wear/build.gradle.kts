// Galaxy Watch(Wear OS 3 이상) 앱. phone과 같은 도메인·데이터 모듈을 쓴다.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.junit5)
}

android {
    namespace = "com.learnrun.wear"
    compileSdk = 37

    defaultConfig {
        // phone 앱과 Data Layer로 통신하려면 applicationId가 같아야 한다.
        applicationId = "com.learnrun"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // core:data의 api flavor와 맞추고, phone의 fake 앱과 짝이 되도록 같은 suffix를 쓴다.
    flavorDimensions += "api"
    productFlavors {
        create("fake") {
            dimension = "api"
            applicationIdSuffix = ".fake"
            buildConfigField("boolean", "USE_PLATFORM_WATCH_ADAPTERS", "false")
            manifestPlaceholders["platformWatchServiceEnabled"] = "false"
        }
        create("server") {
            dimension = "api"
            buildConfigField("boolean", "USE_PLATFORM_WATCH_ADAPTERS", "true")
            manifestPlaceholders["platformWatchServiceEnabled"] = "true"
        }
    }

    // phone 앱과 같은 팀 공용 debug 키. Data Layer는 phone과 watch 서명이 같아야 통신한다.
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

    // Health Services 값 객체(SampleDataPoint·ExerciseConfig)가 기본 인자로 Bundle을 만든다. JVM 테스트에서 대역 운동 클라이언트로
    // 센서 시작·종료 순서를 보려고 android.jar 스텁이 예외 대신 기본값을 돌려주게 한다.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

androidComponents {
    beforeVariants { variant ->
        if (variant.buildType == "release" && variant.productFlavors.contains("api" to "fake")) {
            variant.enable = false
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
    implementation(project(":core:data"))
    add("fakeImplementation", project(":core:fixtures"))

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.play.services.wearable)
    implementation(libs.health.services.client)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // 명령 처리 규칙(WearMessageRouter)을 기기 없이 본다.
    testImplementation(project(":core:fixtures"))
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)

    // 013 Polish 계약·계정 삭제 instrumentation 테스트(T044·T046). Wear OS 에뮬레이터나 실기기에서 돌린다.
    androidTestImplementation(project(":core:fixtures"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
