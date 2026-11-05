plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.android.junit5) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.google.services) apply false
}

// 의존성 버전 고정. 의존성을 바꾸면 ./gradlew build --write-locks로 각 모듈의 gradle.lockfile을 갱신한다.
allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}

// 모든 모듈에 ktlint와 Android lint를 건다. 규칙은 .editorconfig, lint.xml(상위 폴더에서 자동 탐색)에 있다.
val ktlintVersion = libs.versions.ktlint.get()

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        version.set(ktlintVersion)
    }
    // 순수 JVM 모듈도 ./gradlew lint 대상에 넣는다.
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        apply(plugin = "com.android.lint")
    }
    // 테스트 소스(UnitTest·AndroidTest)는 lint에서 뺀다. lint 분석의 3분의 2가 테스트 소스라 Jenkins 시간을 크게 줄이고,
    // 테스트 코드 스타일은 ktlint가 그대로 본다.
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> { lint { ignoreTestSources = true } }
    }
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> { lint { ignoreTestSources = true } }
    }
    pluginManager.withPlugin("com.android.lint") {
        extensions.configure<com.android.build.api.dsl.Lint> { ignoreTestSources = true }
    }
}

// 모듈 안 단위 테스트를 JVM 여러 개로 나눠 돈다. 기본 1이고, 코어가 많은 Jenkins 노트북 agent는 -Plearnrun.testForks=N으로 늘린다.
// 동시에 뜨는 테스트 JVM 수는 --max-workers를 넘지 않는다.
val testForks = providers.gradleProperty("learnrun.testForks").orNull?.toIntOrNull() ?: 1

// Windows는 Robolectric 임시 경로(robolectric-<클래스>_<메서드명><난수>\...\databases\*.db)가 260자를 넘어 native SQLite가 열지 못한다.
// Windows에서만 짧은 tmpdir을 쓴다. -Plearnrun.testTmpDir=로 바꿀 수 있다. Linux(Jenkins)는 건드리지 않는다.
val windowsTestTmpDir =
    providers.gradleProperty("learnrun.testTmpDir").orNull
        ?: ((System.getenv("SystemDrive") ?: "C:") + "\\lrt")

subprojects {
    tasks.withType<Test>().configureEach {
        maxParallelForks = testForks
        if (System.getProperty("os.name").startsWith("Windows")) {
            val dir = File(windowsTestTmpDir)
            doFirst { dir.mkdirs() }
            systemProperty("java.io.tmpdir", dir.absolutePath)
        }
    }
}

// feature 모듈은 core:domain port와 core:designsystem만 쓴다.
// Retrofit·OkHttp·Room을 직접 쓰거나 core:data·다른 feature 모듈을 참조하면 빌드를 실패시킨다.
val forbiddenFeatureGroups = setOf("com.squareup.retrofit2", "com.squareup.okhttp3", "androidx.room")

subprojects {
    if (!path.startsWith(":feature:")) return@subprojects
    val featurePath = path
    configurations.configureEach {
        dependencies.configureEach {
            val violation =
                when (this) {
                    is ProjectDependency -> path == ":core:data" || (path.startsWith(":feature:") && path != featurePath)
                    else -> group in forbiddenFeatureGroups
                }
            if (violation) {
                throw GradleException(
                    "$featurePath 에서 '${group ?: ""}:$name' 의존성은 쓸 수 없다. core:domain port를 통해 접근한다.",
                )
            }
        }
    }
}

// 코치 규칙 원본(shared/coach/coach-rules.json)을 phone·watch assets(coach/coach-rules.json)로 복사하고,
// checkCoachPhrases에서 사본의 version·sha256이 원본과 같은지 확인한다. 문구 검사는 :core:domain:checkCoachPhrases가 한다.
val coachRulesSource = layout.projectDirectory.file("../shared/coach/coach-rules.json")

abstract class CopyCoachRulesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rulesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDir.get().dir("coach").asFile
        target.deleteRecursively()
        target.mkdirs()
        rulesFile.get().asFile.copyTo(target.resolve("coach-rules.json"))
    }
}

abstract class VerifyCoachRulesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rulesFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val copies: ConfigurableFileCollection

    @TaskAction
    fun verify() {
        val source = rulesFile.get().asFile
        val expectedHash = sha256(source)
        val expectedVersion = version(source)
        val files = copies.asFileTree.matching { include("coach/coach-rules.json") }.files
        if (files.isEmpty()) throw GradleException("coach-rules.json 사본이 없다")
        files.forEach { copy ->
            if (version(copy) != expectedVersion || sha256(copy) != expectedHash) {
                throw GradleException("$copy 가 shared/coach/coach-rules.json($expectedVersion, $expectedHash)과 다르다")
            }
        }
        logger.lifecycle("코치 규칙 사본 ${files.size}개: version $expectedVersion, sha256 $expectedHash")
    }

    private fun sha256(file: File): String =
        java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

    private fun version(file: File): String =
        ((groovy.json.JsonSlurper().parse(file) as Map<*, *>)["version"] as? String)
            ?.takeIf { it.isNotBlank() }
            ?: throw GradleException("$file 에 version이 없다")
}

subprojects {
    if (path != ":app" && path != ":wear") return@subprojects
    pluginManager.withPlugin("com.android.application") {
        val verify =
            tasks.register<VerifyCoachRulesTask>("checkCoachPhrases") {
                group = "verification"
                description = "assets의 coach-rules.json 사본이 원본과 같은 version·hash인지 확인한다."
                rulesFile.set(coachRulesSource)
            }
        extensions.configure<com.android.build.api.variant.ApplicationAndroidComponentsExtension> {
            onVariants { variant ->
                val copy =
                    tasks.register<CopyCoachRulesTask>("copy${variant.name.replaceFirstChar { it.uppercase() }}CoachRules") {
                        rulesFile.set(coachRulesSource)
                    }
                variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyCoachRulesTask::outputDir)
                verify.configure { copies.from(copy.flatMap { it.outputDir }) }
            }
        }
    }
}
