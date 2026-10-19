plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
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
