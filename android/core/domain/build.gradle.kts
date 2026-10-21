// 순수 Kotlin 도메인 모듈. Android·Room·Retrofit에 의존하지 않는다.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    // 002 goalInputCases처럼 서버와 같이 쓰는 표본을 읽는다.
    // 006도 규칙 테스트가 core:fixtures의 위치·센서 재생 스트림을 쓴다(fixtures는 domain main만 본다).
    testImplementation(project(":core:fixtures"))
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}

tasks.test {
    useJUnitPlatform()
}

// 등록된 코치 문구 전부를 shared/coach/coach-rules.json 규칙으로 검사한다. 실패가 있으면 빌드 실패, 20자 초과는 경고만 낸다.
// 문구 등록 방법은 coach/CoachPhraseSources.kt 주석에 있다. ./gradlew checkCoachPhrases는 app·wear의 규칙 사본 검사도 같이 돈다.
tasks.register<JavaExec>("checkCoachPhrases") {
    group = "verification"
    description = "등록된 코치 문구를 coach-rules.json으로 검사한다."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.learnrun.core.domain.coach.CoachPhraseCheckKt")
    val rulesFile = rootProject.layout.projectDirectory.file("../shared/coach/coach-rules.json")
    inputs.file(rulesFile)
    args(rulesFile.asFile.absolutePath)
}
