pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "learnrun"

include(
    ":app",
    ":wear",
    ":core:domain",
    ":core:data",
    ":core:designsystem",
    ":core:fixtures",
    ":feature:foundation",
    ":feature:onboarding",
    ":feature:assessment",
    ":feature:fatigue",
    ":feature:interval",
    ":feature:prerun",
    ":feature:stage",
    ":feature:tracking",
    ":prototype",
)
