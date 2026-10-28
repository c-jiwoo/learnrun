// debug 전용 화면 프로토타입. spec 구현·앱 내비게이션과 연결하지 않고 상태별 화면만 띄워 본다.
// 검증한 화면은 해당 spec phase에서 feature 모듈로 옮기고 여기서 지운다. app은 debugImplementation으로만 쓴다.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.learnrun.prototype"
    compileSdk = 37

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // feature 모듈은 참조하지 않는다. 화면을 feature로 옮길 때 의존성을 다시 정리하지 않아도 되게 core만 쓴다.
    implementation(project(":core:domain"))
    implementation(project(":core:designsystem"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
