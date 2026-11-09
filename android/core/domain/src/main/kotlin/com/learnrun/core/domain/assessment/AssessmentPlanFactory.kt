package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.assessment.model.Segment
import com.learnrun.core.domain.assessment.model.SegmentKind
import com.learnrun.core.domain.assessment.model.VoiceCue
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState

/**
 * 측정 시작 때 구성·종료 목표·안전 상한·음성 일정을 확정한다(FR-001·002, research R2·R3).
 * 005 측정 모드 시작 화면이 안내 카드와 run 시작 값을 만들 때 부른다.
 */
object AssessmentPlanFactory {
    /**
     * [stage]가 없으면 첫 측정, 있으면 재측정이다. 축·경험이 없으면 Validation(REQUIRED)이다.
     * 종료 목표는 프로필 축·목표에서 바로 만든다. 체중 줄이기는 목표 없는 이어 달리는 시간 측정이다.
     */
    fun create(
        profile: UserProfile,
        stage: StageState?,
    ): DomainResult<AssessmentPlan> {
        val target = measurementTarget(profile) ?: return validationFailure(ValidationCodes.REQUIRED, "axis")
        val axis = target.axis
        val experience = profile.experience ?: return validationFailure(ValidationCodes.REQUIRED, "experience")
        if (axis == Axis.RECORD && target.targetDistanceMeters == null) {
            return validationFailure(ValidationCodes.REQUIRED, "targetDistanceMeters")
        }
        val configuration = if (experience == Experience.NEW) AssessmentConfiguration.WALK_RUN else AssessmentConfiguration.COMFORTABLE
        val safetyLimitMs =
            if (configuration ==
                AssessmentConfiguration.WALK_RUN
            ) {
                AssessmentRules.SAFETY_LIMIT_NEW_MS
            } else {
                AssessmentRules.SAFETY_LIMIT_OTHER_MS
            }
        val goal = snapshotGoal(axis, target.goal, target.targetDistanceMeters)
        return DomainResult.Success(
            plan(
                type = if (stage == null) MeasurementType.FIRST else MeasurementType.REASSESSMENT,
                configuration = configuration,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) target.targetDistanceMeters else null,
                goal = goal,
                safetyLimitMs = safetyLimitMs,
            ),
        )
    }

    /**
     * 이미 시작한 측정 run에서 계획을 다시 만든다. 체감 강도 입력 전 앱을 다시 열었을 때 측정값을 다시 계산하는 데 쓴다(research R11).
     * run에는 측정 구분이 없어 [type]으로 받는다.
     */
    fun fromRun(
        run: RunRecord,
        type: MeasurementType = MeasurementType.FIRST,
    ): AssessmentPlan = fromStart(run.goalSnapshot, run.start, type)

    /** 006 정책 초기화·복구가 저장된 시작 값으로 같은 계획을 재구성한다. 현재 프로필은 다시 읽지 않는다. */
    fun fromStart(
        snapshot: GoalSnapshot,
        start: RunStartSnapshot,
        type: MeasurementType = MeasurementType.FIRST,
    ): AssessmentPlan =
        plan(
            type = type,
            configuration = snapshot.assessmentConfiguration ?: AssessmentConfiguration.COMFORTABLE,
            axis = start.axis,
            targetDistanceMeters = start.targetDistanceMeters,
            goal = snapshot.goal,
            safetyLimitMs = snapshot.safetyLimitMs ?: AssessmentRules.SAFETY_LIMIT_OTHER_MS,
        )

    /**
     * 프로필의 지금 축·목표를 측정·추천에 쓰는 목표로 바꾼다(research R3 표). 축이 없으면 null.
     * 체중 줄이기는 목표 없는 이어 달리는 시간이라 null이다.
     */
    fun goalOf(profile: UserProfile): Goal? = measurementTarget(profile)?.let { snapshotGoal(it.axis, it.goal, it.targetDistanceMeters) }

    private data class MeasurementTarget(
        val axis: Axis,
        val goal: Goal?,
        val targetDistanceMeters: Double?,
    )

    // 측정 종료 목표는 프로필에 적은 값만 쓴다(FR-002, research R3). 스테이지 고정값([com.learnrun.core.domain.stage.ProfileStageTarget])은
    // 002 T170 뒤 빈 값을 30분·5km로 채우고 기록 줄이기를 거리 고정으로 바꾸므로, 그대로 쓰면 목표 없는 측정이 30분에 끝난다.
    private fun measurementTarget(profile: UserProfile): MeasurementTarget? =
        when (val axis = profile.axis) {
            null -> null
            Axis.WEIGHT -> MeasurementTarget(Axis.DURATION, goal = null, targetDistanceMeters = null)
            else -> MeasurementTarget(axis, profile.goal, profile.targetDistanceMeters)
        }

    private fun plan(
        type: MeasurementType,
        configuration: AssessmentConfiguration,
        axis: Axis,
        targetDistanceMeters: Double?,
        goal: Goal?,
        safetyLimitMs: Long,
    ): AssessmentPlan {
        val segments = segments(configuration, safetyLimitMs)
        return AssessmentPlan(
            type = type,
            configuration = configuration,
            axis = axis,
            targetDistanceMeters = targetDistanceMeters,
            goal = goal,
            endTarget = endTarget(axis, goal, targetDistanceMeters),
            safetyLimitMs = safetyLimitMs,
            segments = segments,
            voiceCues = voiceCues(segments),
            rulesVersion = AssessmentRules.RULES_VERSION,
        )
    }

    // research R3 표. 새 계획에는 WEIGHT가 오지 않는다. WEIGHT 분기는 이전 체중 목표로 시작한 run을 fromStart로 다시 읽을 때만 쓴다.
    private fun snapshotGoal(
        axis: Axis,
        profileGoal: Goal?,
        targetDistanceMeters: Double?,
    ): Goal? =
        when (axis) {
            Axis.DURATION -> profileGoal?.durationMs?.let { Goal(Axis.DURATION, durationMs = it) }
            Axis.DISTANCE -> profileGoal?.distanceMeters?.let { Goal(Axis.DISTANCE, distanceMeters = it) }
            Axis.RECORD -> Goal(Axis.RECORD, distanceMeters = targetDistanceMeters, targetTimeMs = profileGoal?.targetTimeMs)
            Axis.WEIGHT -> profileGoal
        }

    private fun endTarget(
        axis: Axis,
        goal: Goal?,
        targetDistanceMeters: Double?,
    ): EndTarget? =
        when (axis) {
            Axis.DURATION -> goal?.durationMs?.let { EndTarget.Duration(it) }
            Axis.DISTANCE -> goal?.distanceMeters?.let { EndTarget.Distance(it) }
            Axis.RECORD -> (targetDistanceMeters ?: goal?.distanceMeters)?.let { EndTarget.Distance(it) }
            Axis.WEIGHT -> null
        }

    // 처음 달려요는 달리기 1분으로 시작해 걷기 1분과 번갈아 하며 경과 시간으로 경계를 정한다(research R2).
    private fun segments(
        configuration: AssessmentConfiguration,
        safetyLimitMs: Long,
    ): List<Segment> {
        if (configuration == AssessmentConfiguration.COMFORTABLE) return listOf(Segment(SegmentKind.RUN, 0, safetyLimitMs))
        return buildList {
            var start = 0L
            var kind = SegmentKind.RUN
            while (start < safetyLimitMs) {
                val length = if (kind == SegmentKind.RUN) AssessmentRules.WALK_RUN_RUN_MS else AssessmentRules.WALK_RUN_WALK_MS
                val end = minOf(start + length, safetyLimitMs)
                add(Segment(kind, start, end))
                start = end
                kind = if (kind == SegmentKind.RUN) SegmentKind.WALK else SegmentKind.RUN
            }
        }
    }

    // 출발 직후 시작 안내 한 번, 그 뒤 구간이 바뀔 때마다 한 번.
    private fun voiceCues(segments: List<Segment>): List<VoiceCue> =
        listOf(VoiceCue(0, AssessmentPhrases.START)) +
            segments.drop(1).map { segment ->
                VoiceCue(
                    segment.startMs,
                    if (segment.kind == SegmentKind.RUN) AssessmentPhrases.SEGMENT_RUN else AssessmentPhrases.SEGMENT_WALK,
                )
            }
}
