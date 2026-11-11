package com.learnrun.core.domain.coach

import com.learnrun.core.domain.model.CoachCharacterRules
import com.learnrun.core.domain.port.CoachPhraseRuleChecker

// FR-023, data-model 15절 규칙 검사. 문장 단위 규칙(해요체·금지 표현)은 모든 채널에 건다.
class DefaultCoachPhraseRuleChecker : CoachPhraseRuleChecker {
    override fun check(
        text: String,
        channel: CoachChannel,
        rules: CoachCharacterRules,
    ): List<RuleViolation> {
        val violations = mutableListOf<RuleViolation>()
        val sentences = splitSentences(text)

        selfNames(text)
            .filter { it != rules.displayName }
            .forEach { violations += error(RuleViolationType.NAME_MISMATCH, "'$it'(으)로 자신을 부른다. 표시명은 '${rules.displayName}'") }

        sentences
            // 카운트다운처럼 숫자만 읽는 음성은 문장이 아니라 말투 검사에서 뺀다(006 FR-043). 다른 검사는 그대로 건다.
            .filterNot { channel == CoachChannel.VOICE && it.matches(VOICE_COUNT) }
            .filterNot { isHaeyo(if (channel == CoachChannel.SCREEN) it.replace(SCREEN_NUMBERS, "") else it) }
            .forEach { violations += error(RuleViolationType.SPEECH_LEVEL_MISMATCH, "해요체가 아니다: '$it'") }

        if (channel == CoachChannel.VOICE && sentences.size > rules.maxSentencesPerUtterance) {
            violations +=
                error(
                    RuleViolationType.TOO_MANY_SENTENCES,
                    "한 발화에 ${sentences.size}문장. 최대 ${rules.maxSentencesPerUtterance}문장",
                )
        }

        val compact = text.withoutSpaces()
        rules.forbiddenExpressions
            .filter { it.isNotBlank() && compact.contains(it.withoutSpaces()) }
            .forEach { violations += error(RuleViolationType.FORBIDDEN_EXPRESSION, "금지 표현 '$it'") }

        val length = text.trim().let { it.codePointCount(0, it.length) }
        if (channel == CoachChannel.VOICE && length > rules.textWarningLength) {
            violations +=
                RuleViolation(
                    RuleViolationType.TEXT_TOO_LONG,
                    RuleSeverity.WARNING,
                    "${length}자. ${rules.textWarningLength}자를 넘어 TTS 실측이 필요하다",
                )
        }
        return violations
    }

    override fun checkSpeech(
        text: String,
        synthesizedDurationMs: Long,
        rules: CoachCharacterRules,
    ): List<RuleViolation> {
        // 실측값이 있으니 글자 수 경고는 뺀다.
        val violations = check(text, CoachChannel.VOICE, rules).filterNot { it.type == RuleViolationType.TEXT_TOO_LONG }
        if (synthesizedDurationMs <= rules.maxSpeechDurationMs) return violations
        return violations +
            error(RuleViolationType.SPEECH_TOO_LONG, "음성 ${synthesizedDurationMs}ms. 최대 ${rules.maxSpeechDurationMs}ms")
    }

    private fun error(
        type: RuleViolationType,
        detail: String,
    ) = RuleViolation(type, RuleSeverity.ERROR, detail)

    private fun String.withoutSpaces() = replace(WHITESPACE, "")

    // 마침표·물음표·느낌표 뒤에 공백이나 끝이 오면 문장 경계로 본다. 1.5km 같은 소수점은 나누지 않는다.
    private fun splitSentences(text: String): List<String> =
        text
            .split(SENTENCE_BOUNDARY)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    // 끝의 문장부호·기호를 떼고 '요'(해요, 세요, 예요…)나 '죠'로 끝나면 해요체다.
    private fun isHaeyo(sentence: String): Boolean {
        val core = sentence.trimEnd { !it.isLetterOrDigit() }
        return core.endsWith("요") || core.endsWith("죠")
    }

    // "제 이름은 X예요"처럼 이름을 밝히거나 "저는 X코치예요"처럼 코치를 붙여 자신을 부를 때만 이름으로 본다.
    // "저는 처음이에요" 같은 평범한 문장을 이름으로 오인하지 않으려는 것이다.
    private fun selfNames(text: String): List<String> =
        SELF_INTRO
            .findAll(text)
            .mapNotNull { match ->
                val name = match.groupValues[2]
                val byNameClause = match.groupValues[1].endsWith("이름은")
                name.takeIf { byNameClause || it.endsWith(ROLE_WORD) }
            }.toList()

    private companion object {
        // 화면 끝의 수치 비교만 말투 검사에서 뺀다. 금지 표현 검사는 원문 전체에 적용한다.
        val SCREEN_NUMBERS = Regex("""\(초반 (?:\{b\}|\d+(?::\d{2})?) → 후반 (?:\{l\}|\d+(?::\d{2})?) (?:SPM|/km)\)$""")
        val VOICE_COUNT = Regex("""\d+""")
        const val ROLE_WORD = "코치"
        val WHITESPACE = Regex("\\s+")
        val SENTENCE_BOUNDARY = Regex("(?<=[.!?。…])\\s+|\\n+")
        val SELF_INTRO =
            Regex("(제\\s*이름은|이름은|저는|전|제가|나는|난|내가)\\s*([가-힣A-Za-z0-9]+?)(?:이에요|예요|입니다|이야|야|이라고|라고)(?![가-힣])")
    }
}
