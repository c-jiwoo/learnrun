package com.learnrun.core.domain.records

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.random.Random

object ComparisonPhraseFormatter {
    // "지구 한 바퀴"처럼 이름에 바퀴가 들어간 대상은 바퀴 수를 셀 때 이 꼬리를 뗀다.
    private const val LAP_SUFFIX = " 한 바퀴"

    fun format(
        totalMeters: Double,
        target: ComparisonTarget,
    ): ComparisonPhrase {
        val total = BigDecimal.valueOf(totalMeters)
        val distance = BigDecimal.valueOf(target.distanceMeters)
        val ratio = totalMeters / target.distanceMeters
        // 높이·깊이·길이는 "에펠탑 높이의 9배를 달렸어요", 둘레는 "지구 1.2바퀴를 달렸어요"처럼 쓴다.
        val multiple: (String) -> String =
            when (target.unit) {
                ComparisonUnit.COUNT, ComparisonUnit.TIMES -> { value -> "${target.name}의 ${value}배를 달렸어요" }
                ComparisonUnit.LAPS -> { value -> "${target.name.removeSuffix(LAP_SUFFIX)} ${value}바퀴를 달렸어요" }
            }
        val (form, text) =
            when {
                total >= distance * BigDecimal.valueOf(2) -> {
                    val value = total.divide(distance, 0, RoundingMode.HALF_UP).toPlainString()
                    ComparisonForm.MULTIPLE_INT to multiple(value)
                }

                total >= distance -> {
                    val value = total.divide(distance, 1, RoundingMode.HALF_UP).toPlainString()
                    ComparisonForm.MULTIPLE_ONE_DECIMAL to multiple(value)
                }

                else -> {
                    val percent = total.multiply(BigDecimal.valueOf(100)).divide(distance, 0, RoundingMode.HALF_UP)
                    when (percent.toPlainString()) {
                        "50" -> ComparisonForm.HALF to "${target.name}의 절반을 달렸어요"
                        "33" -> ComparisonForm.ONE_THIRD to "${target.name}의 3분의 1을 달렸어요"
                        else -> ComparisonForm.PERCENT to "${target.name}의 ${percent.toPlainString()}%를 달렸어요"
                    }
                }
            }
        return ComparisonPhrase(target.key, ratio, form, text)
    }

    fun select(
        totalMeters: Double,
        previousFirstKey: String?,
        random: Random,
    ): List<ComparisonPhrase> {
        if (totalMeters <= 0) return emptyList()
        val candidates =
            ComparisonTargetCatalog.targets
                .filter { it.distanceMeters in totalMeters / 10..totalMeters * 10 }
                .ifEmpty { listOf(ComparisonTargetCatalog.targets.minBy { abs(it.distanceMeters - totalMeters) }) }
        if (candidates.size == 1) return listOf(format(totalMeters, candidates.single()))
        val first = candidates.filterNot { it.key == previousFirstKey }.random(random)
        val second = candidates.filterNot { it.key == first.key }.random(random)
        return listOf(first, second).map { format(totalMeters, it) }
    }
}
