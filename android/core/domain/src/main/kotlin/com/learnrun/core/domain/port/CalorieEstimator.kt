package com.learnrun.core.domain.port

import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.StartWeight

/** 009·011 칼로리 port. 시작 당시 체중으로만 계산하고 계산할 수 없으면 null이다. */
interface CalorieEstimator {
    fun estimate(
        startWeight: StartWeight,
        movingMs: Long,
        pace: Double?,
        metVersion: String,
    ): CalorieEstimate?
}
