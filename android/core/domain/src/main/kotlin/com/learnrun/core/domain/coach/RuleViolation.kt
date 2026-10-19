package com.learnrun.core.domain.coach

data class RuleViolation(
    val type: RuleViolationType,
    val severity: RuleSeverity,
    val detail: String,
)

enum class RuleViolationType {
    NAME_MISMATCH,
    SPEECH_LEVEL_MISMATCH,
    TOO_MANY_SENTENCES,
    FORBIDDEN_EXPRESSION,
    SPEECH_TOO_LONG,

    // 글자 수만으로는 3초를 판단할 수 없어 TTS 실측이 필요하다는 경고다.
    TEXT_TOO_LONG,
}

enum class RuleSeverity {
    ERROR,
    WARNING,
}
