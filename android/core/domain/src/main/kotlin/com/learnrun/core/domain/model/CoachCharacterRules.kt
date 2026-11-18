package com.learnrun.core.domain.model

enum class SpeechLevel {
    HAEYO,
}

/** 코치 캐릭터 규칙(data-model 15절). 원본은 shared/coach/coach-rules.json 하나이며 DB 표는 없다. */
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
