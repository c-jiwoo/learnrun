package com.learnrun.core.domain.records

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.random.Random

object ComparisonPhraseFormatter {
    fun format(
        totalMeters: Double,
        target: ComparisonTarget,
    ): ComparisonPhrase {
        val total = BigDecimal.valueOf(totalMeters)
        val distance = BigDecimal.valueOf(target.distanceMeters)
        val ratio = totalMeters / target.distanceMeters
        val unit =
            when (target.unit) {
                ComparisonUnit.COUNT -> "개"
                ComparisonUnit.TIMES -> "번"
                ComparisonUnit.LAPS -> "바퀴"
            }
        val (form, text) =
            when {
                total >= distance * BigDecimal.valueOf(2) -> {
                    val value = total.divide(distance, 0, RoundingMode.HALF_UP).toPlainString()
                    ComparisonForm.MULTIPLE_INT to "${target.name} $value${unit}만큼 달렸어요"
                }

                total >= distance -> {
                    val value = total.divide(distance, 1, RoundingMode.HALF_UP).toPlainString()
                    ComparisonForm.MULTIPLE_ONE_DECIMAL to "${target.name} $value${unit}만큼 달렸어요"
                }

                else -> {
                    val percent = total.multiply(BigDecimal.valueOf(100)).divide(distance, 0, RoundingMode.HALF_UP)
                    when (percent.toPlainString()) {
                        "50" -> ComparisonForm.HALF to "${target.name}의 절반"
                        "33" -> ComparisonForm.ONE_THIRD to "${target.name}의 3분의 1"
                        else -> ComparisonForm.PERCENT to "${target.name}의 ${percent.toPlainString()}%"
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
