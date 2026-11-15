import java.util.zip.ZipFile

// phone 앱. fakeDebug는 서버 없이 Room + FakeFoundationApi, serverDebug는 Room + Retrofit으로 동작한다.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.junit5)
}

// FCM(018 주간 리포트 알림). google-services.json(Firebase 프로젝트 learnrun-c2b93)이 있을 때만 플러그인을 적용한다.
// 파일이 없으면 FirebaseApp이 초기화되지 않아 FCM token 등록·수신은 아무것도 하지 않고, 빌드·테스트는 그대로 돈다.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    // Firebase에는 com.learnrun만 등록했다. fake flavor(com.learnrun.fake)는 서버에 붙지 않고 가짜 push 모듈을 써서
    // FCM이 필요 없으므로 google-services 처리를 건너뛴다. 건너뛰지 않으면 맞는 client가 없어 빌드가 실패한다.
    tasks.configureEach {
        if (name.startsWith("process") && name.contains("Fake") && name.endsWith("GoogleServices")) {
            enabled = false
        }
    }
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
    implementation(project(":feature:prerun"))
    // 009 결과 화면. 지금은 앱 시작 때 카카오맵 SDK 초기화(KakaoMapInitializer)만 쓴다.
    implementation(project(":feature:report"))
    implementation(project(":feature:records"))
    // 010 AI 피드백. 009 결과 화면 AI 자리(AiFeedbackSource) 구현을 Hilt로 넘긴다.
    implementation(project(":feature:feedback"))
    implementation(project(":feature:engagement"))
    // 014 친구 탭·친구 추가·설정 > 친구·차단 목록.
    // 014 친구 push 수신과 token 등록.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)
    // 009 T079 통합 테스트가 008 FatigueFinalizerImpl을 직접 만든다. 앱 바인딩은 008 실시간 세션(008 T043·T044)이 들어온 뒤 008이 한다.
    testImplementation(project(":feature:fatigue"))
    debugImplementation(project(":core:fixtures"))
    debugImplementation(project(":prototype"))
    // src/debug(015 시뮬레이터 InitialDataSeeder)가 LearnRunDatabase를 직접 쓰므로 fake·server debug 모두 Room이 필요하다.
    debugImplementation(libs.room.ktx)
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
    // @HiltWorker(WatchSyncWorker·WatchDeletionRetryWorker)를 HiltWorkerFactory 맵에 넣는 _HiltModule을 만든다.
    ksp(libs.androidx.hilt.compiler)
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

// 015 T073: release 빌드에 러닝 시뮬레이터가 새지 않는지 확인한다. MR 전에 `./gradlew :app:verifySimulatorExcludedFromRelease`로 돌린다.
// - serverReleaseRuntimeClasspath에 core:simulator·core:fixtures·NanoHTTPD가 없다.
// - release APK의 DEX에 시뮬레이터 패키지·NanoHTTPD 클래스가 없고, assets·Java 리소스에 simulator assets·scenarios·courses가 없다.
// - manifest에 시뮬레이터 Activity가 없다.
// 015 T111: US4·US5에서 더한 judge·storage(OperationalBackup)·ui 클래스와 fakeDebug 백업 모듈은 app simulator 패키지,
// ScenarioClockShift는 core simulator 패키지, first-assessment.json은 scenarios/, 새 대시보드 파일은 assets/simulator/라 같은 표식으로 잡힌다.
abstract class VerifySimulatorExcludedTask : DefaultTask() {
    @get:Input
    abstract val runtimeRoot: Property<org.gradle.api.artifacts.result.ResolvedComponentResult>

    @get:InputDirectory
    abstract val apkDirectory: DirectoryProperty

    @TaskAction
    fun verify() {
        val problems = mutableListOf<String>()

        val seen = mutableSetOf<org.gradle.api.artifacts.result.ResolvedComponentResult>()
        val queue = ArrayDeque(listOf(runtimeRoot.get()))
        while (queue.isNotEmpty()) {
            val component = queue.removeFirst()
            if (!seen.add(component)) continue
            when (val id = component.id) {
                is org.gradle.api.artifacts.component.ProjectComponentIdentifier -> {
                    if (id.projectPath in FORBIDDEN_PROJECTS) problems += "runtime classpath에 ${id.projectPath}가 있다"
                }

                is org.gradle.api.artifacts.component.ModuleComponentIdentifier -> {
                    if (id.group == "org.nanohttpd") problems += "runtime classpath에 ${id.group}:${id.module}가 있다"
                }
            }
            component.dependencies
                .filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
                .forEach { queue += it.selected }
        }

        val apks =
            apkDirectory
                .get()
                .asFile
                .walkTopDown()
                .filter { it.isFile && it.extension == "apk" }
                .toList()
        if (apks.isEmpty()) problems += "검사할 release APK가 없다"
        apks.forEach { apk ->
            ZipFile(apk).use { zip ->
                zip.entries().asSequence().forEach { entry ->
                    val name = entry.name
                    if (FORBIDDEN_ENTRIES.any { name.startsWith(it) }) problems += "${apk.name}에 $name 이 있다"
                    val dex = name.endsWith(".dex")
                    if (dex || name == "AndroidManifest.xml") {
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        val text = String(bytes, Charsets.ISO_8859_1)
                        // DEX 문자열은 MUTF-8, 바이너리 manifest 문자열은 UTF-16LE다.
                        val utf16 = String(bytes, Charsets.UTF_16LE)
                        val markers = if (dex) DEX_MARKERS else MANIFEST_MARKERS
                        markers.filter { it in text || it in utf16 }.forEach { problems += "${apk.name}/$name 에 $it 이 있다" }
                    }
                }
            }
        }

        if (problems.isNotEmpty()) throw GradleException("release에 시뮬레이터가 들어갔다:\n" + problems.joinToString("\n"))
        logger.lifecycle("시뮬레이터 누출 없음: APK ${apks.size}개, runtime 구성요소 ${seen.size}개 확인")
    }

    private companion object {
        val FORBIDDEN_PROJECTS = setOf(":core:simulator", ":core:fixtures")
        val FORBIDDEN_ENTRIES = listOf("assets/simulator/", "scenarios/", "courses/")
        val DEX_MARKERS = listOf("Lcom/learnrun/app/simulator/", "Lcom/learnrun/core/simulator/", "Lfi/iki/elonen/")
        val MANIFEST_MARKERS = listOf("SimulatorActivity", "com.learnrun.app.simulator")
    }
}

androidComponents {
    onVariants(selector().withName("serverRelease")) { variant ->
        tasks.register<VerifySimulatorExcludedTask>("verifySimulatorExcludedFromRelease") {
            group = "verification"
            description = "release APK와 runtime classpath에 015 시뮬레이터가 없는지 확인한다"
            runtimeRoot.set(configurations.named("serverReleaseRuntimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent })
            apkDirectory.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.APK))
        }
    }
}
