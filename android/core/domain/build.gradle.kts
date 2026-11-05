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
    api(libs.paging.common)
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

// 009 판정 기준 원본(shared/rules/report-rules.json)을 검사하고 report 패키지에 GeneratedReportRules 객체를 만든다.
// 키가 빠지거나 모르는 키가 있거나 타입·범위가 틀리면 빌드를 멈춘다. 값을 바꾸면 version도 올린다(009 research 13절).
// ReportRuleSet(report/ReportRuleSet.kt)이 이 객체 값을 기본값으로 쓴다. 생성 파일은 build/generated 아래에만 있다.
abstract class GenerateReportRuleSetTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rulesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private enum class Kind { VERSION, MET_VERSION, BOOLEAN, RATIO, SCALE_1_TO_5, POSITIVE_INT, POSITIVE_LONG }

    // 키(중첩은 점으로 이음)와 허용 형태. 이 목록과 JSON 키가 정확히 같아야 한다.
    private val schema =
        linkedMapOf(
            "version" to Kind.VERSION,
            "passRatio" to Kind.RATIO,
            "judgeStartExcludeMs" to Kind.POSITIVE_LONG,
            "judgeSmoothingWindows" to Kind.POSITIVE_INT,
            "judgeSlowToleranceSecPerKm" to Kind.POSITIVE_INT,
            "collapseWindows" to Kind.POSITIVE_INT,
            "collapseMarginSecPerKm" to Kind.POSITIVE_INT,
            "fastHintMarginSecPerKm" to Kind.POSITIVE_INT,
            "recordChallengeRequiresTargetTime" to Kind.BOOLEAN,
            "largeVariationCv" to Kind.RATIO,
            "variationBands.evenBelowCv" to Kind.RATIO,
            "variationBands.unevenFromCv" to Kind.RATIO,
            "challengeRecommendRatio" to Kind.RATIO,
            "suppressRpeMin" to Kind.SCALE_1_TO_5,
            "suppressCheckInFatigueMin" to Kind.SCALE_1_TO_5,
            "minDistanceMeters" to Kind.POSITIVE_INT,
            "minMovingMs" to Kind.POSITIVE_LONG,
            "paceSmoothingMs" to Kind.POSITIVE_LONG,
            "chartMaxPoints" to Kind.POSITIVE_INT,
            "defaultWeightKg" to Kind.POSITIVE_INT,
            "outOfRangeFixRatio" to Kind.RATIO,
            "demTimeoutMs" to Kind.POSITIVE_LONG,
            "demSampleSpacingMeters" to Kind.POSITIVE_INT,
            "demMaxPoints" to Kind.POSITIVE_INT,
            "metVersion" to Kind.MET_VERSION,
            "cardSizePx.width" to Kind.POSITIVE_INT,
            "cardSizePx.height" to Kind.POSITIVE_INT,
        )

    @TaskAction
    fun generate() {
        val source = rulesFile.get().asFile
        val root =
            groovy.json.JsonSlurper().parse(source) as? Map<*, *>
                ?: throw GradleException("$source 최상위가 JSON 객체가 아니다")
        val values = linkedMapOf<String, Any?>()
        flatten("", root, values)

        val errors = mutableListOf<String>()
        (schema.keys - values.keys).forEach { errors += "$it 키가 없다" }
        (values.keys - schema.keys).forEach { errors += "$it 는 모르는 키다" }
        val literals = linkedMapOf<String, Pair<String, String>>()
        schema.forEach { (key, kind) ->
            if (key !in values) return@forEach
            val literal = literal(kind, values[key])
            if (literal == null) errors += "$key 값 ${values[key]} 이(가) ${kind.name} 형식이 아니다" else literals[key] = literal
        }
        val even = (values["variationBands.evenBelowCv"] as? Number)?.toDouble()
        val uneven = (values["variationBands.unevenFromCv"] as? Number)?.toDouble()
        if (even != null && uneven != null && even >= uneven) {
            errors += "variationBands.evenBelowCv($even)는 unevenFromCv($uneven)보다 작아야 한다"
        }
        if (errors.isNotEmpty()) {
            throw GradleException("$source 검사 실패:\n" + errors.joinToString("\n") { "- $it" })
        }

        val target = outputDir.get().asFile
        target.deleteRecursively()
        val dir = target.resolve("com/learnrun/core/domain/report").apply { mkdirs() }
        val body =
            literals.entries.joinToString("\n") { (key, typed) ->
                "    const val ${constName(key)}: ${typed.first} = ${typed.second}"
            }
        dir.resolve("GeneratedReportRules.kt").writeText(
            """
            |// :core:domain:generateReportRuleSet이 shared/rules/report-rules.json에서 만든 파일이다. 직접 고치지 않는다.
            |package com.learnrun.core.domain.report
            |
            |/** 009 판정 기준 초안 값(research 13절). 원본은 shared/rules/report-rules.json이다. */
            |internal object GeneratedReportRules {
            |$body
            |}
            |
            """.trimMargin(),
        )
        logger.lifecycle("report-rules.json ${values["version"]}: 키 ${literals.size}개 검사 통과")
    }

    private fun flatten(
        prefix: String,
        map: Map<*, *>,
        out: MutableMap<String, Any?>,
    ) {
        map.forEach { (k, v) ->
            val key = if (prefix.isEmpty()) "$k" else "$prefix.$k"
            if (v is Map<*, *>) flatten(key, v, out) else out[key] = v
        }
    }

    // (Kotlin 타입, 리터럴). 형식이 틀리면 null.
    private fun literal(
        kind: Kind,
        value: Any?,
    ): Pair<String, String>? {
        val integral = (value as? Number)?.takeIf { it is Int || it is Long }?.toLong()
        return when (kind) {
            Kind.VERSION -> {
                (value as? String)?.takeIf { Regex("""report-\d+\.\d+\.\d+""").matches(it) }?.let { "String" to "\"$it\"" }
            }

            Kind.MET_VERSION -> {
                (value as? String)?.takeIf { Regex("""met-\d+\.\d+\.\d+""").matches(it) }?.let { "String" to "\"$it\"" }
            }

            Kind.BOOLEAN -> {
                (value as? Boolean)?.let { "Boolean" to "$it" }
            }

            Kind.RATIO -> {
                (value as? Number)?.toDouble()?.takeIf { it > 0.0 && it <= 1.0 }?.let { "Double" to "$it" }
            }

            Kind.SCALE_1_TO_5 -> {
                integral?.takeIf { it in 1L..5L }?.let { "Int" to "$it" }
            }

            Kind.POSITIVE_INT -> {
                integral?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.let { "Int" to "$it" }
            }

            Kind.POSITIVE_LONG -> {
                integral?.takeIf { it > 0L }?.let { "Long" to "${it}L" }
            }
        }
    }

    private fun constName(key: String): String =
        key
            .split('.')
            .joinToString("_") { part -> part.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase() }
}

val generateReportRuleSet =
    tasks.register<GenerateReportRuleSetTask>("generateReportRuleSet") {
        group = "build"
        description = "shared/rules/report-rules.json을 검사하고 GeneratedReportRules.kt를 만든다."
        rulesFile.set(rootProject.layout.projectDirectory.file("../shared/rules/report-rules.json"))
        outputDir.set(layout.buildDirectory.dir("generated/source/reportRules/main/kotlin"))
    }

kotlin.sourceSets.named("main") {
    kotlin.srcDir(generateReportRuleSet.flatMap { it.outputDir })
}

// 012 XP 표 원본(shared/engagement/xp-rules.json)을 검사하고 engagement 패키지에 GeneratedXpRules 객체를 만든다.
// 사유 다섯 개가 모두 양의 정수인지, 측정 제외 종료 사유가 MeasurementEndReason 값인지 본다. 표를 바꾸면 version도 올린다(012 research R1).
// XpRuleTable(engagement/XpRuleTable.kt)이 이 값을 기본값으로 쓰고, 서버는 같은 파일을 resource로 읽는다.
abstract class GenerateXpRulesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rulesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private val reasons =
        listOf("MAINTENANCE_COMPLETE", "CHALLENGE_COMPLETE", "CHALLENGE_PASS_BONUS", "INTERVAL_COMPLETE", "ASSESSMENT_COMPLETE")
    private val endReasons = setOf("USER", "STOP", "GOAL", "SAFETY_LIMIT", "APP_EXIT", "PERMISSION_REVOKED")

    @TaskAction
    fun generate() {
        val source = rulesFile.get().asFile
        val root =
            groovy.json.JsonSlurper().parse(source) as? Map<*, *>
                ?: throw GradleException("$source 최상위가 JSON 객체가 아니다")
        val errors = mutableListOf<String>()
        (root.keys.map { "$it" } - setOf("version", "amounts", "assessmentExcludedEndReasons")).forEach { errors += "$it 는 모르는 키다" }

        val version = (root["version"] as? String)?.takeIf { Regex("""\d+\.\d+\.\d+""").matches(it) }
        if (version == null) errors += "version이 x.y.z 형식이 아니다"

        val amounts = root["amounts"] as? Map<*, *>
        if (amounts == null) {
            errors += "amounts가 객체가 아니다"
        } else {
            (reasons - amounts.keys.map { "$it" }.toSet()).forEach { errors += "amounts.$it 키가 없다" }
            (amounts.keys.map { "$it" } - reasons.toSet()).forEach { errors += "amounts.$it 는 모르는 사유다" }
            amounts.forEach { (k, v) ->
                val n = (v as? Number)?.takeIf { it is Int || it is Long }?.toLong()
                if (n == null || n !in 1L..1_000L) errors += "amounts.$k 값 $v 이(가) 1~1000 정수가 아니다"
            }
        }

        val excluded = root["assessmentExcludedEndReasons"] as? List<*>
        if (excluded == null) {
            errors += "assessmentExcludedEndReasons가 배열이 아니다"
        } else {
            excluded.filter { "$it" !in endReasons }.forEach { errors += "assessmentExcludedEndReasons의 $it 는 측정 종료 사유가 아니다" }
        }
        if (errors.isNotEmpty()) {
            throw GradleException("$source 검사 실패:\n" + errors.joinToString("\n") { "- $it" })
        }

        val target = outputDir.get().asFile
        target.deleteRecursively()
        val dir = target.resolve("com/learnrun/core/domain/engagement").apply { mkdirs() }
        val amountLines = reasons.joinToString(",\n") { "            \"$it\" to ${(amounts!![it] as Number).toLong()}" }
        val excludedLines = excluded!!.joinToString(", ") { "\"$it\"" }
        dir.resolve("GeneratedXpRules.kt").writeText(
            """
            |// :core:domain:generateXpRules가 shared/engagement/xp-rules.json에서 만든 파일이다. 직접 고치지 않는다.
            |package com.learnrun.core.domain.engagement
            |
            |/** 012 XP 표 초안 값(spec FR-002). 원본은 shared/engagement/xp-rules.json이다. */
            |internal object GeneratedXpRules {
            |    const val VERSION: String = "$version"
            |
            |    val AMOUNTS: Map<String, Int> =
            |        mapOf(
            |$amountLines,
            |        )
            |
            |    val ASSESSMENT_EXCLUDED_END_REASONS: Set<String> = setOf($excludedLines)
            |}
            |
            """.trimMargin(),
        )
        logger.lifecycle("xp-rules.json $version: 사유 ${reasons.size}개 검사 통과")
    }
}

val generateXpRules =
    tasks.register<GenerateXpRulesTask>("generateXpRules") {
        group = "build"
        description = "shared/engagement/xp-rules.json을 검사하고 GeneratedXpRules.kt를 만든다."
        rulesFile.set(rootProject.layout.projectDirectory.file("../shared/engagement/xp-rules.json"))
        outputDir.set(layout.buildDirectory.dir("generated/source/xpRules/main/kotlin"))
    }

kotlin.sourceSets.named("main") {
    kotlin.srcDir(generateXpRules.flatMap { it.outputDir })
}
