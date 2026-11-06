plugins {
    java
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.10.4"
}

group = "com.learnrun"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.withType<JavaCompile> {
    options.release = 21
    options.encoding = "UTF-8"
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
    // 016 관측: 관리 포트(8081)의 /actuator/prometheus를 Prometheus가 긁는다(specs/016-admin-console research R9).
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    runtimeOnly("org.postgresql:postgresql")
    // 009 DEM 고도 조회에서 GeoTIFF 타일을 읽는다(specs/009-run-result-report/research.md 6절).
    implementation("mil.nga:tiff:3.0.0")
    // 005 바람 예보의 격자·발표 시각별 캐시(specs/005-pre-run-checkin research §3). 버전은 Spring Boot BOM을 따른다.
    implementation("com.github.ben-manes.caffeine:caffeine")
    // 014 친구 push. FCM HTTP v1 전송(specs/014-friends research R3). push.provider=fcm일 때만 쓴다.
    implementation("com.google.firebase:firebase-admin:9.4.3")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.security:spring-security-test")
    // 010 GMS adapter의 실제 HTTP timeout·오류 분류를 외부 호출 없이 검사한다(T067).
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    // OpenAPI 3.1 schema(JSON Schema 2020-12)로 요청·응답을 검사한다.
    testImplementation("com.networknt:json-schema-validator:1.5.9")
    // Docker 없이도 Flyway migration을 실제 PostgreSQL 16에서 확인한다.
    testImplementation("io.zonky.test:embedded-postgres:2.2.2")
    testImplementation(platform("io.zonky.test.postgres:embedded-postgres-binaries-bom:16.15.0"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

spotless {
    java {
        target("src/**/*.java")
        googleJavaFormat()
    }
}

val openApiContract = layout.projectDirectory.file("../specs/001-foundation/contracts/openapi.yaml")

// 코치 규칙 원본을 phone·watch와 같은 경로(coach/coach-rules.json)로 resource에 넣는다. 사본을 레포에 두지 않는다.
val coachRulesSource = layout.projectDirectory.file("../shared/coach/coach-rules.json")

// 앱 CoachPhraseRuleChecker와 서버 CoachRuleCheck가 같은 판정을 내는지 보는 공용 사례(S15P31E104-280). 테스트에서만 읽는다.
val coachPhraseCases = layout.projectDirectory.file("../shared/coach/coach-phrase-cases.json")

// 012 XP 표 원본과 앱·서버 공용 계약 사례. 표는 resource(engagement/xp-rules.json)로 넣고 사례는 테스트에서만 읽는다.
val xpRulesSource = layout.projectDirectory.file("../shared/engagement/xp-rules.json")
val xpRuleCases = layout.projectDirectory.file("../shared/engagement/xp-rule-cases.json")
val stageRuleCases = layout.projectDirectory.file("../shared/stage/stage-rule-cases.json")
// 004 stage-api.yaml이 2.0.0(여정 구조)으로 먼저 개정돼 서버가 구현한 1.1.0 사본으로 검사한다.
// TODO(S15P31E104-476): 004 T138~T142가 들어오면 ../specs/004-stage-progression/contracts/stage-api.yaml로 되돌린다.
val stageApiContract = layout.projectDirectory.file("src/test/resources/contracts/stage-api-1.1.0.yaml")
val reportRulesSource = layout.projectDirectory.file("../shared/rules/report-rules.json")
// 018 주간 리포트 총 거리가 앱 011 요일별 거리 합과 같은지 보는 공용 사례. 테스트에서만 읽는다.
val weeklySummaryCases = layout.projectDirectory.file("../shared/records/weekly-summary-cases.json")

tasks.processResources {
    from(coachRulesSource) { into("coach") }
    from(xpRulesSource) { into("engagement") }
    from(reportRulesSource) { into("rules") }
}

tasks.withType<Test> {
    useJUnitPlatform()
    inputs.file(openApiContract)
    systemProperty("learnrun.openapi.path", openApiContract.asFile.absolutePath)
    inputs.file(coachRulesSource)
    systemProperty("learnrun.coach.source.path", coachRulesSource.asFile.absolutePath)
    inputs.file(coachPhraseCases)
    systemProperty("learnrun.coach.cases.path", coachPhraseCases.asFile.absolutePath)
    inputs.file(xpRuleCases)
    inputs.file(stageRuleCases)
    inputs.file(stageApiContract)
    systemProperty("learnrun.stage.cases.path", stageRuleCases.asFile.absolutePath)
    systemProperty("learnrun.stage.openapi.path", stageApiContract.asFile.absolutePath)
    // 012 계약(OpenApiContractValidator.forSpec)이 바뀌면 테스트를 다시 돌린다.
    inputs.file(layout.projectDirectory.file("../specs/012-streak-xp-notifications/contracts/openapi.yaml"))
    systemProperty("learnrun.engagement.xp-cases.path", xpRuleCases.asFile.absolutePath)
    inputs.file(weeklySummaryCases)
    systemProperty("learnrun.records.weekly-summary-cases.path", weeklySummaryCases.asFile.absolutePath)
}
