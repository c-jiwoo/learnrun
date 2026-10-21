package com.learnrun.core.domain.fatigue

/**
 * 008 판정 기준 세트(research 12절). 원본은 `shared/rules/fatigue-rules.json`이고, 기록마다 [version]을 남긴다.
 */
data class FatigueRuleSet(
    val version: String,
)
