package com.learnrun.core.domain.fatigue

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.fail
import java.io.File

/**
 * SC-001: 팀의 독립 라벨과 실제 측정 프레임을 비교한다. 합성 fixture를 정답 데이터로 대체하지 않는다.
 * 라벨 기록이 하나도 없으면 SKIPPED이며 통과를 뜻하지 않는다. 한 개라도 있으면 40개(피로 있음 20·없음 20)
 * 구성이 아닐 때 실패한다. 일부만 모인 상태가 SKIPPED로 오래 숨지 않게 하려는 것이다.
 * 파서·지표·표 출력은 [LabeledFatigueEvaluationTest]가 합성 자료로 따로 검증한다.
 */
class FatigueLabeledEvaluationTest {
    // core:fixtures의 test 리소스는 domain 테스트 classpath에 없어 모듈 경로로 읽는다(Gradle 테스트 작업 디렉터리는 core/domain).
    private val directory = File("../fixtures/src/test/resources/fatigue/labeled")
    private val report = File("build/reports/fatigue/labeled.csv")

    @Test
    fun `팀 라벨 40개에서 재현율 80퍼센트 거짓 신호율 10퍼센트를 만족한다`() {
        // 이전 실행의 CSV가 이번 결과처럼 보이지 않게 먼저 지운다.
        report.parentFile.mkdirs()
        report.delete()
        val files = directory.listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.name }
        if (files.isEmpty()) {
            val message = "SC-001 미검증: ${directory.path}에 라벨 기록(JSON)이 없음"
            writeStatus("NOT_EVALUATED", message)
            assumeTrue(false, message)
        }

        // 형식 오류, 중복 runId, 구성 미달은 자료를 고치거나 채워야 하므로 건너뛰지 않고 실패한다.
        val records =
            try {
                files.map { LabeledFatigueEvaluation.parse(it.name, it.readText()) }
            } catch (e: IllegalArgumentException) {
                failWithReport(e.message ?: e.toString())
            }
        val duplicates = LabeledFatigueEvaluation.duplicateRunIds(records)
        if (duplicates.isNotEmpty()) failWithReport("중복 runId: $duplicates")
        LabeledFatigueEvaluation.compositionProblem(records)?.let(::failWithReport)

        val results = records.map(LabeledFatigueEvaluation::evaluate)
        val metrics = LabeledFatigueEvaluation.metrics(results)
        report.writeText(LabeledFatigueEvaluation.csv(results, metrics))
        println(LabeledFatigueEvaluation.table(results, metrics))
        println("CSV: ${report.absolutePath}")

        assertTrue(metrics.recallPasses) { "재현율 ${metrics.recall} < ${LabeledFatigueEvaluation.MIN_RECALL}; ${report.absolutePath}" }
        assertTrue(metrics.falsePositiveRatePasses) {
            "거짓 신호율 ${metrics.falsePositiveRate} > ${LabeledFatigueEvaluation.MAX_FALSE_POSITIVE_RATE}; ${report.absolutePath}"
        }
    }

    private fun failWithReport(message: String): Nothing {
        writeStatus("FAILED", message)
        fail(message)
    }

    // 이유를 표준 출력과 CSV에도 남긴다. Gradle 기본 출력에는 assumption·assertion 메시지가 잘 안 보인다.
    private fun writeStatus(
        status: String,
        message: String,
    ) {
        println(message)
        report.writeText("$status,\"${message.replace("\"", "\"\"")}\"\n")
    }
}
