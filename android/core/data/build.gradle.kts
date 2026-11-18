// Room·outbox·네트워크·repository 구현. fake flavor는 FakeFoundationApi, server flavor는 Retrofit을 쓴다.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.junit5)
}

android {
    namespace = "com.learnrun.core.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    flavorDimensions += "api"
    productFlavors {
        create("fake") { dimension = "api" }
        create("server") {
            dimension = "api"
            // 기본은 개발 서버(learn-run.run, infra/nginx/learnrun-domain.conf)다. 에뮬레이터에서 호스트 PC의 로컬 서버로 붙을 때는
            // -Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/ 로 바꾼다.
            val apiBaseUrl = providers.gradleProperty("learnrun.apiBaseUrl").getOrElse("https://learn-run.run/api/v1/")
            buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
            // 서버가 Google ID token audience로 검사하는 OAuth 웹 클라이언트 ID. -Plearnrun.googleServerClientId=... 로 넣는다.
            val googleServerClientId = providers.gradleProperty("learnrun.googleServerClientId").getOrElse("")
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"$googleServerClientId\"")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric SDK 36 sandbox가 JDK 내부 SharedSecrets로 FileDescriptor를 만든다. JDK 17+에서는 export를 열어 줘야 한다.
        unitTests.all { it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED") }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core:domain"))

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.room.paging)
    implementation(libs.paging.runtime)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // app·wear의 Hilt 그래프가 SyncWorker 팩토리 타입을 봐야 해서 api로 둔다.
    api(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.androidx.credentials)
    // Android 13 이하에서 Credential Manager가 Play 서비스로 계정 선택을 띄운다.
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    // 006 달리기 1Hz 위치(FusedLocationSource). 005 날씨 위치 조회도 같이 쓴다.
    implementation(libs.play.services.location)
    // 013 phone adapter: watch Data Layer 통신과 종료 기록의 Health Connect 보충을 담당한다.
    implementation(libs.play.services.wearable)
    // 설정에서 워치의 Play 스토어·런런 앱 화면을 연다.
    implementation(libs.wear.remote.interactions)
    implementation(libs.health.connect.client)

    // debug 샘플 주입(RoomFoundationSeedWriter)만 쓴다. 운영 빌드에는 들어가지 않는다.
    debugImplementation(project(":core:fixtures"))
    // 015 시뮬레이터 입력 전환. release에는 들어가지 않는다.
    debugImplementation(project(":core:simulator"))
    testImplementation(project(":core:fixtures"))
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.vintage.engine)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)
    testImplementation(libs.work.testing)
    testImplementation(libs.okhttp.mockwebserver)

    // Room migration 테스트(MigrationTestHelper). schemas/는 Room plugin이 androidTest assets로 넣는다.
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
