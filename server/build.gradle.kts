plugins {
    kotlin("jvm") version "2.2.20"
    kotlin("plugin.spring") version "2.2.20"
    kotlin("plugin.jpa") version "2.2.20"
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
}

group = "com.learnrun"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

repositories {
    mavenCentral()
}

// 의존성 버전 고정. 의존성을 바꾸면 ./gradlew build --write-locks로 gradle.lockfile을 갱신한다.
dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    // OpenAPI 3.1 schema(JSON Schema 2020-12)로 요청·응답을 검사한다.
    testImplementation("com.networknt:json-schema-validator:1.5.9")
    // Docker 없이도 Flyway migration을 실제 PostgreSQL 16에서 확인한다.
    testImplementation("io.zonky.test:embedded-postgres:2.2.2")
    testImplementation(platform("io.zonky.test.postgres:embedded-postgres-binaries-bom:16.15.0"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

ktlint {
    version.set("1.8.0")
}

val openApiContract = layout.projectDirectory.file("../specs/001-foundation/contracts/openapi.yaml")

// 코치 규칙 원본을 phone·watch와 같은 경로(coach/coach-rules.json)로 resource에 넣는다. 사본을 레포에 두지 않는다.
val coachRulesSource = layout.projectDirectory.file("../shared/coach/coach-rules.json")

tasks.processResources {
    from(coachRulesSource) { into("coach") }
}

tasks.withType<Test> {
    useJUnitPlatform()
    inputs.file(openApiContract)
    systemProperty("learnrun.openapi.path", openApiContract.asFile.absolutePath)
    inputs.file(coachRulesSource)
    systemProperty("learnrun.coach.source.path", coachRulesSource.asFile.absolutePath)
}
