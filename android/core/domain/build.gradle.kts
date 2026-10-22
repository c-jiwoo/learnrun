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

// 008 판정 기준 세트 원본(shared/rules/fatigue-rules.json)을 검사하고 FatigueRulesJson 상수 객체를 만든다.
// 키가 빠지거나 남거나, 값이 0 이하이거나, 비율이 0~1·배수가 1 초과를 벗어나면 빌드를 멈춘다(data-model 4절).
abstract class GenerateFatigueRulesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rulesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private enum class Kind { POSITIVE, RATIO, MULTIPLIER }

    private class Field(
        val type: String,
        val kind: Kind = Kind.POSITIVE,
    )

    // research 12절 키 전부. 키를 더하거나 빼면 여기와 JSON을 같이 고친다.
    private val schema =
        linkedMapOf(
            "warmupExcludeMs" to Field("Long"),
            "baselineWindowMs" to Field("Long"),
            "baselineMinWindows" to Field("Int"),
            "minEvaluableMovingMs" to Field("Long"),
            "cadenceDropRatio" to Field("Double", Kind.RATIO),
            "paceSlowdownRatio" to Field("Double", Kind.RATIO),
            "instabilityRangeMultiplier" to Field("Double", Kind.MULTIPLIER),
            "instabilityWindowMs" to Field("Long"),
            "instabilityBaselineFloorSecPerKm" to Field("Double"),
            "persistMs" to Field("Long"),
            "sensitivePersistMs" to Field("Long"),
            "noGapPersistMultiplier" to Field("Int", Kind.MULTIPLIER),
            "spikeIgnoreMs" to Field("Long"),
            "signalCloseMs" to Field("Long"),
            "evaluationTickMs" to Field("Long"),
            "cadenceMissingMs" to Field("Long"),
            "hrLimitFactor" to Field("Double", Kind.RATIO),
            "hrLimitDefaultBpm" to Field("Int"),
            "overloadPersistMs" to Field("Long"),
            "stopAdviceOverloadMs" to Field("Long"),
            "hrGapMs" to Field("Long"),
            "hrMinSamplesPerMinute" to Field("Int"),
            "hrIrregularJumpBpm" to Field("Int"),
            "hrIrregularJumpCount" to Field("Int"),
            "hrUntrustedShare" to Field("Double", Kind.RATIO),
            "driftSimilarPaceRatio" to Field("Double", Kind.RATIO),
            "driftHrRiseRatio" to Field("Double", Kind.RATIO),
            "speechDeadlineMs" to Field("Long"),
            "samePhraseIntervalMs" to Field("Long"),
            "samePhraseMaxCount" to Field("Int"),
            "walkAdviceAfterMs" to Field("Long"),
            "walkAdviceDurationMs" to Field("Long"),
            "intervalBaselineMs" to Field("Long"),
            "intervalTransitionExcludeMs" to Field("Long"),
            "frameMs" to Field("Long"),
        )

    @TaskAction
    fun generate() {
        val source = rulesFile.get().asFile
        val json = groovy.json.JsonSlurper().parse(source) as Map<*, *>
        val errors = mutableListOf<String>()

        val version = json["version"] as? String
        // 생성 코드에 그대로 넣으므로 이스케이프할 문자가 들어오지 않게 형식을 고정한다.
        if (version == null || !Regex("""fatigue-\d+\.\d+\.\d+""").matches(version)) {
            errors += "version = $version: fatigue-1.0.0 형식이어야 한다"
        }
        val unknown = json.keys.map { it.toString() } - schema.keys - "version"
        if (unknown.isNotEmpty()) errors += "모르는 키: ${unknown.joinToString()}"

        val lines = mutableListOf<String>()
        schema.forEach { (key, field) ->
            val value = json[key] as? Number
            if (value == null) {
                errors += "$key 값이 없거나 숫자가 아니다"
                return@forEach
            }
            val number = value.toDouble()
            when {
                number <= 0.0 -> errors += "$key = $value: 0보다 커야 한다"
                field.kind == Kind.RATIO && number >= 1.0 -> errors += "$key = $value: 비율은 0~1 사이여야 한다"
                field.kind == Kind.MULTIPLIER && number <= 1.0 -> errors += "$key = $value: 배수는 1보다 커야 한다"
                field.type != "Double" && number % 1.0 != 0.0 -> errors += "$key = $value: 정수여야 한다"
            }
            val literal =
                when (field.type) {
                    "Long" -> "${value.toLong()}L"
                    "Int" -> "${value.toInt()}"
                    else -> "${value.toDouble()}"
                }
            lines += "    const val ${constName(key)}: ${field.type} = $literal"
        }
        if (errors.isNotEmpty()) {
            throw GradleException("$source 검사 실패\n" + errors.joinToString("\n") { "- $it" })
        }

        val target = outputDir.get().dir("com/learnrun/core/domain/fatigue").asFile
        target.deleteRecursively()
        target.mkdirs()
        target.resolve("FatigueRulesJson.kt").writeText(
            buildString {
                appendLine("// 생성 파일. shared/rules/fatigue-rules.json에서 :core:domain:generateFatigueRules가 만든다. 직접 고치지 않는다.")
                appendLine("package com.learnrun.core.domain.fatigue")
                appendLine()
                appendLine("internal object FatigueRulesJson {")
                appendLine("    const val VERSION: String = \"$version\"")
                lines.forEach { appendLine(it) }
                appendLine("}")
            },
        )
    }

    private fun constName(key: String): String = key.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase()
}

val generateFatigueRules =
    tasks.register<GenerateFatigueRulesTask>("generateFatigueRules") {
        group = "build"
        description = "fatigue-rules.json을 검사하고 FatigueRulesJson 상수 객체를 만든다."
        rulesFile.set(rootProject.layout.projectDirectory.file("../shared/rules/fatigue-rules.json"))
        outputDir.set(layout.buildDirectory.dir("generated/fatigueRules/kotlin"))
    }

kotlin.sourceSets.named("main") {
    kotlin.srcDir(generateFatigueRules.flatMap { it.outputDir })
}

ktlint {
    filter { exclude { it.file.path.contains("generated") } }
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
