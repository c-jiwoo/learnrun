package com.learnrun.shared.coach

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// US6: 서버도 phone·watch와 같은 shared/coach/coach-rules.json을 resource로 읽는다.
class CoachRulesTest {
    private val source: Path =
        Path.of(System.getProperty("learnrun.coach.source.path") ?: "../shared/coach/coach-rules.json")
    private val sourceBytes = Files.readAllBytes(source)

    // Android checkCoachPhrases(VerifyCoachRulesTask)와 같은 계산: 파일 바이트 전체의 SHA-256 소문자 hex.
    private val sourceHash =
        MessageDigest.getInstance("SHA-256").digest(sourceBytes).joinToString("") { "%02x".format(it) }
    private val sourceVersion = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(String(sourceBytes))!!.groupValues[1]

    private val runner = ApplicationContextRunner().withUserConfiguration(CoachRules::class.java)

    @Test
    fun `resource 사본은 원본과 바이트가 같다`() {
        val resource = javaClass.classLoader.getResourceAsStream(CoachRules.RESOURCE_PATH)
        assertNotNull(resource, "classpath에 ${CoachRules.RESOURCE_PATH}가 없다")
        assertContentEquals(sourceBytes, resource.use { it.readBytes() })
    }

    @Test
    fun `기동하면 원본과 같은 version·hash를 노출한다`() {
        runner.run { context ->
            assertTrue(context.startupFailure == null, "${context.startupFailure}")
            val rules = context.getBean(CoachRules::class.java)
            assertEquals(sourceVersion, rules.version)
            assertEquals(sourceHash, rules.sha256)
            assertEquals("멈추고 쉬어요", rules.character.safeStopPhrase)
            assertEquals(SpeechLevel.HAEYO, rules.character.speechLevel)
            assertTrue(rules.character.forbiddenExpressions.isNotEmpty())
        }
    }

    @Test
    fun `규칙 파일이 없으면 기동이 실패한다`(
        @TempDir dir: Path,
    ) {
        runner
            .withPropertyValues("${CoachRules.LOCATION_PROPERTY}=file:${dir.resolve("missing.json")}")
            .run { context -> assertNotNull(context.startupFailure) }
    }

    @Test
    fun `형식이 틀리면 기동이 실패한다`(
        @TempDir dir: Path,
    ) {
        val original = String(sourceBytes)
        val broken =
            listOf(
                "not json",
                original.replace("\"HAEYO\"", "\"HAERA\""),
                original.replace("\"forbiddenExpressions\": [", "\"forbiddenExpressions\": [\"  \", "),
                original.replace("\"version\": \"$sourceVersion\"", "\"version\": \"\""),
                original.replace("\"safeStopPhrase\"", "\"stopPhrase\""),
                original.replace("\"maxSentencesPerUtterance\": 1", "\"maxSentencesPerUtterance\": \"1\""),
                original.replaceFirst("{", "{\n  \"extra\": true,"),
            )
        broken.forEachIndexed { i, text ->
            assertTrue(text != original, "변형 $i 가 원본과 같다")
            val file = Files.writeString(dir.resolve("broken-$i.json"), text)
            runner
                .withPropertyValues("${CoachRules.LOCATION_PROPERTY}=file:$file")
                .run { context -> assertNotNull(context.startupFailure, "변형 $i 로 기동했다") }
        }
    }
}
