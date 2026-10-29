package com.learnrun.core.domain.records

object MilestoneDetector {
    fun detect(
        before: Double,
        after: Double,
        catalog: ComparisonTargetCatalog,
        existing: Set<String>,
    ): List<String> =
        catalog.targets
            .filter { before < it.distanceMeters && it.distanceMeters <= after && it.key !in existing }
            .map { it.key }
}
