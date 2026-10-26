package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.RunPolicyKey
import java.time.Instant

/** 엔진이 달리는 동안 바꾸지 않는 시작 조건(FR-037). 001 run 기록의 start 영역에서 만든다. */
data class RunContext(
    val runId: RunId,
    val kind: RunKind,
    val mode: RunMode,
    val goalSnapshot: GoalSnapshot,
    val start: RunStartSnapshot,
    val startedAt: Instant,
    val weather: List<WeatherHour>,
) {
    val policy: RunPolicyKey get() = RunPolicyKey.of(kind)

    // 시작 조건의 자동 일시정지(001 계약 1.1.0). 1.0.0 기록은 null이라 켜짐으로 본다.
    val autoPause: Boolean get() = start.autoPause ?: true

    /** 005의 NoPolicyInput 계약은 유지하고 측정 정책만 저장된 시작값으로 구성한다. 복구에도 같은 경로를 쓴다. */
    internal fun policyInput(input: PolicyInput): PolicyInput =
        if (kind == RunKind.ASSESSMENT) AssessmentRunPolicy.Input(AssessmentPlanFactory.fromStart(goalSnapshot, start)) else input

    companion object {
        fun of(record: RunRecord): RunContext =
            RunContext(
                runId = record.id,
                kind = record.kind,
                mode = record.mode,
                goalSnapshot = record.goalSnapshot,
                start = record.start,
                startedAt = record.startedAt,
                weather = record.tracking.weather,
            )
    }
}
