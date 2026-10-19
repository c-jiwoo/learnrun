package com.learnrun.core.domain.port

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.RuleViolation
import com.learnrun.core.domain.model.CoachCharacterRules

// android-interfaces.md 1.1.0 CoachPhraseRuleChecker 절. 구현은 coach 패키지에 있다.
interface CoachPhraseRuleChecker {
    fun check(
        text: String,
        channel: CoachChannel,
        rules: CoachCharacterRules,
    ): List<RuleViolation>

    // TTS로 실제 합성한 길이로 음성 문구를 검사한다. 3초 기준은 글자 수가 아니라 실측이다(data-model 15절).
    fun checkSpeech(
        text: String,
        synthesizedDurationMs: Long,
        rules: CoachCharacterRules,
    ): List<RuleViolation>
}
