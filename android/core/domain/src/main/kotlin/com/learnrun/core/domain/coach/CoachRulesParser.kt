package com.learnrun.core.domain.coach

import com.learnrun.core.domain.model.CoachCharacterRules
import com.learnrun.core.domain.model.SpeechLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

// shared/coach/coach-rules.json(data-model 15절)을 읽는다. 모르는 필드나 빠진 필드는 거절한다.
object CoachRulesParser {
    private val json = Json { ignoreUnknownKeys = false }

    fun parse(text: String): CoachCharacterRules {
        val raw =
            try {
                json.decodeFromString(CoachRulesJson.serializer(), text)
            } catch (e: SerializationException) {
                throw IllegalArgumentException("coach-rules.json 형식이 틀렸다: ${e.message}", e)
            }
        val speechLevel =
            SpeechLevel.entries.firstOrNull { it.name == raw.speechLevel }
                ?: throw IllegalArgumentException("모르는 speechLevel: ${raw.speechLevel}")
        require(raw.version.isNotBlank()) { "version이 비어 있다" }
        require(raw.displayName.isNotBlank()) { "displayName이 비어 있다" }
        require(raw.maxSentencesPerUtterance > 0) { "maxSentencesPerUtterance는 1 이상" }
        require(raw.maxSpeechDurationMs > 0) { "maxSpeechDurationMs는 1 이상" }
        require(raw.textWarningLength > 0) { "textWarningLength는 1 이상" }
        require(raw.safeStopPhrase.isNotBlank()) { "safeStopPhrase가 비어 있다" }
        // 빈 금지어는 contains가 항상 참이라 모든 문구를 위반으로 만든다.
        require(raw.forbiddenExpressions.none { it.isBlank() }) { "forbiddenExpressions에 빈 값이 있다" }
        return CoachCharacterRules(
            version = raw.version,
            displayName = raw.displayName,
            speechLevel = speechLevel,
            maxSentencesPerUtterance = raw.maxSentencesPerUtterance,
            maxSpeechDurationMs = raw.maxSpeechDurationMs,
            textWarningLength = raw.textWarningLength,
            forbiddenExpressions = raw.forbiddenExpressions,
            safeStopPhrase = raw.safeStopPhrase,
        )
    }

    @Serializable
    private class CoachRulesJson(
        val version: String,
        val displayName: String,
        val speechLevel: String,
        val maxSentencesPerUtterance: Int,
        val maxSpeechDurationMs: Long,
        val textWarningLength: Int,
        val forbiddenExpressions: List<String>,
        val safeStopPhrase: String,
        val screenPhraseTemplates: Map<String, String> = emptyMap(),
    )
}
