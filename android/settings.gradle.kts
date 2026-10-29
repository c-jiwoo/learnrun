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
        // 009·017 카카오맵 SDK(com.kakao.maps.open:android, core:map). 다른 의존성을 여기서 받지 않도록 그룹을 좁힌다.
        maven("https://devrepo.kakao.com/nexus/repository/kakaomap-releases/") {
            content { includeGroup("com.kakao.maps.open") }
        }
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
    ":core:simulator",
    ":core:map",
    ":feature:foundation",
    ":feature:onboarding",
    ":feature:assessment",
    ":feature:fatigue",
    ":feature:interval",
    ":feature:prerun",
    ":feature:stage",
    ":feature:tracking",
    ":prototype",
    ":feature:report",
    ":feature:feedback",
    ":feature:engagement",
    ":feature:records",
    ":feature:friends",
    ":benchmark",
)
