package com.learnrun.core.domain.coach

import com.learnrun.core.domain.model.CoachCharacterRules
import com.learnrun.core.domain.port.CoachPhraseRuleChecker
import java.io.File
import kotlin.system.exitProcess

data class PhraseFinding(
    val phrase: RegisteredPhrase,
    val violation: RuleViolation,
)

data class PhraseCheckReport(
    val phraseCount: Int,
    val errors: List<PhraseFinding>,
    val warnings: List<PhraseFinding>,
)

fun checkRegisteredPhrases(
    rules: CoachCharacterRules,
    sources: List<PhraseSource> = CoachPhraseSources.ALL,
    checker: CoachPhraseRuleChecker = DefaultCoachPhraseRuleChecker(),
): PhraseCheckReport {
    val phrases = CoachPhraseSources.registry(sources).all()
    val findings =
        phrases.flatMap { phrase ->
            checker.check(phrase.text, phrase.channel, rules).map { PhraseFinding(phrase, it) }
        }
    return PhraseCheckReport(
        phraseCount = phrases.size,
        errors = findings.filter { it.violation.severity == RuleSeverity.ERROR },
        warnings = findings.filter { it.violation.severity == RuleSeverity.WARNING },
    )
}

// checkCoachPhrases Gradle task(core:domain)가 실행한다. 인자: coach-rules.json 경로. 실패가 있으면 종료 코드 1.
fun main(args: Array<String>) {
    val rulesFile = File(args.single())
    val rules = CoachRulesParser.parse(rulesFile.readText())
    val report = checkRegisteredPhrases(rules)

    fun line(finding: PhraseFinding) =
        "${finding.phrase.phraseKey} [${finding.phrase.channel}] \"${finding.phrase.text}\": " +
            "${finding.violation.type} ${finding.violation.detail}"

    report.warnings.forEach { println("w: 코치 문구 ${line(it)}") }
    report.errors.forEach { System.err.println("e: 코치 문구 ${line(it)}") }
    println(
        "코치 규칙 ${rules.version}: 문구 ${report.phraseCount}개, 실패 ${report.errors.size}건, 경고 ${report.warnings.size}건",
    )
    if (report.errors.isNotEmpty()) exitProcess(1)
}
