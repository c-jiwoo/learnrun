package com.learnrun.shared.coach

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.MapperFeature
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.kotlinModule
import com.fasterxml.jackson.module.kotlin.readValue
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ResourceLoader
import org.springframework.stereotype.Component
import java.security.MessageDigest

enum class SpeechLevel {
    HAEYO,
}

// data-model 15절 필드 그대로. Android core:domain CoachCharacterRules와 같은 모양이다.
data class CoachCharacterRules(
    val version: String,
    val displayName: String,
    val speechLevel: SpeechLevel,
    val maxSentencesPerUtterance: Int,
    val maxSpeechDurationMs: Long,
    val textWarningLength: Int,
    val forbiddenExpressions: List<String>,
    val safeStopPhrase: String,
)

/**
 * shared/coach/coach-rules.json을 build 때 resource(coach/coach-rules.json)로 복사해 기동 시 읽는다.
 * 파일이 없거나 형식이 틀리면 bean 생성이 실패해 서버가 뜨지 않는다. 010 AI 출력 검사가 이 규칙과 version을 쓴다.
 */
@Component
class CoachRules(
    resourceLoader: ResourceLoader,
    @Value("\${$LOCATION_PROPERTY:$DEFAULT_LOCATION}") location: String,
) {
    private val bytes: ByteArray =
        resourceLoader
            .getResource(location)
            .also { check(it.exists()) { "코치 규칙 파일이 없다: $location" } }
            .inputStream
            .use { it.readBytes() }

    val character: CoachCharacterRules = parse(bytes, location)

    val version: String = character.version

    // Android checkCoachPhrases와 같은 계산: 파일 바이트 전체의 SHA-256 소문자 hex.
    val sha256: String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        const val RESOURCE_PATH = "coach/coach-rules.json"
        const val LOCATION_PROPERTY = "learnrun.coach.rules-location"
        private const val DEFAULT_LOCATION = "classpath:$RESOURCE_PATH"

        // Android CoachRulesParser처럼 모르는 필드·빠진 필드·타입이 다른 값을 거절한다.
        private val mapper =
            JsonMapper
                .builder()
                .addModule(kotlinModule())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .build()

        private fun parse(
            bytes: ByteArray,
            location: String,
        ): CoachCharacterRules {
            val rules =
                try {
                    mapper.readValue<CoachCharacterRules>(bytes)
                } catch (e: Exception) {
                    throw IllegalStateException("코치 규칙 형식이 틀렸다($location): ${e.message}", e)
                }
            check(rules.version.isNotBlank()) { "version이 비어 있다" }
            check(rules.displayName.isNotBlank()) { "displayName이 비어 있다" }
            check(rules.maxSentencesPerUtterance > 0) { "maxSentencesPerUtterance는 1 이상" }
            check(rules.maxSpeechDurationMs > 0) { "maxSpeechDurationMs는 1 이상" }
            check(rules.textWarningLength > 0) { "textWarningLength는 1 이상" }
            check(rules.safeStopPhrase.isNotBlank()) { "safeStopPhrase가 비어 있다" }
            // 빈 금지어는 contains가 항상 참이라 모든 문구를 위반으로 만든다.
            check(rules.forbiddenExpressions.none { it.isBlank() }) { "forbiddenExpressions에 빈 값이 있다" }
            return rules
        }
    }
}
