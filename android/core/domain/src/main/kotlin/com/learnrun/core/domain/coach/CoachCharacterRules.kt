package com.learnrun.core.domain.coach

// data-model 15절. T025의 model.CoachCharacterRules가 생기면 그 타입으로 합친다.
data class CoachCharacterRules(
    val version: String,
    val displayName: String,
    val speechLevel: SpeechLevel,
    val maxSentencesPerUtterance: Int = 1,
    val maxSpeechDurationMs: Long = 3000,
    val textWarningLength: Int = 20,
    val forbiddenExpressions: List<String>,
    val safeStopPhrase: String,
)

enum class SpeechLevel {
    HAEYO,
}
