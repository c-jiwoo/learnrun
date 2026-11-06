package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import java.time.Instant

/** 재측정도 ASSESSMENT다. 자유 달리기는 없다. */
enum class RunKind {
    ASSESSMENT,
    MAINTENANCE,
    CHALLENGE,
    ;

    val isStageRun: Boolean get() = this != ASSESSMENT
}

enum class GoalSnapshotKind {
    STAGE,
    ASSESSMENT,
}

/**
 * 시작 당시 목표. STAGE는 ladderId·stageNumber·goal, ASSESSMENT는 구성·안전 상한이 필수다.
 * 1.1.0부터 측정처럼 목표가 없는 달리기는 goal=null이다.
 */
data class GoalSnapshot(
    val kind: GoalSnapshotKind,
    val goal: Goal?,
    val ladderId: Id?,
    val stageNumber: Int?,
    val assessmentConfiguration: AssessmentConfiguration?,
    val safetyLimitMs: Long?,
) {
    fun validate(): DomainResult<GoalSnapshot> =
        validated {
            goal?.let { nested("goal", it.validate()) }
            atLeast(stageNumber, 1, "stageNumber")
            atLeast(safetyLimitMs, 1, "safetyLimitMs")
            when (kind) {
                GoalSnapshotKind.STAGE -> {
                    required(goal, "goal")
                    required(ladderId, "ladderId")
                    required(stageNumber, "stageNumber")
                    absent(assessmentConfiguration, "assessmentConfiguration")
                    absent(safetyLimitMs, "safetyLimitMs")
                }

                GoalSnapshotKind.ASSESSMENT -> {
                    required(assessmentConfiguration, "assessmentConfiguration")
                    required(safetyLimitMs, "safetyLimitMs")
                    absent(ladderId, "ladderId")
                    absent(stageNumber, "stageNumber")
                }
            }
        }
}

/** Room 전용 동기화 상태. 서버 반영 여부는 현재 localRevision의 ack로 판단한다. */
enum class SyncState {
    PENDING,
    SYNCING,
    SYNCED,
    RETRY,
    CONFLICT,
}

/** 종료 뒤 tracking 보충 묶음(data-model 16절). 묶음마다 한 번만 받는다. */
enum class TrackingSupplementGroup {
    // 009: gapSplits + Report.gapSource
    GAP,

    // 008: fatigueSignals + fatigueEvaluation
    FATIGUE,

    // 013: heartRateSamples. 기존 표본을 두고 더하기만 하므로 여러 번 보충할 수 있다.
    HEART_RATE,

    // 013: cadenceSamples. 워치가 끊긴 동안 잰 값을 다시 보내므로 기존 표본을 두고 더하기만 해서 여러 번 보충할 수 있다.
    CADENCE,
    ;

    /** true면 한 번만이 아니라 기존 값을 지키고 더하는 보충을 계속 받는다. */
    val appendOnly: Boolean get() = this == HEART_RATE || this == CADENCE
}

/**
 * 달리기 기록 aggregate(data-model 5·6·12절). 서버 영역 구분(start·tracking·report·judgement)을 따른다.
 * start 영역은 [kind]~[checkIn]과 [start], 나머지 영역은 [tracking]·[report]·[judgement]다.
 */
data class RunRecord(
    val id: Id,
    val userId: Id,
    val kind: RunKind,
    val goalSnapshot: GoalSnapshot,
    val mode: RunMode,
    val startedAt: Instant,
    val start: RunStartSnapshot,
    val phonePosition: PhonePosition?,
    val checkIn: CheckIn?,
    val tracking: Tracking,
    val report: Report?,
    val judgement: Judgement,
    val syncState: SyncState,
    // 이미 적용한 종료 뒤 보충 묶음. 같은 묶음 재호출은 SUPPLEMENT_ALREADY_APPLIED로 거절한다.
    val supplementedGroups: Set<TrackingSupplementGroup> = emptySet(),
) {
    val endedAt: Instant? get() = tracking.endedAt

    val inProgress: Boolean get() = tracking.inProgress

    /** 칼로리 근거의 결과와 같은 값. 계산 전이거나 계산할 수 없으면 null. */
    val caloriesKcal: Double? get() = report?.calories?.caloriesKcal

    fun validate(): DomainResult<RunRecord> =
        validated {
            val expectedSnapshotKind = if (kind == RunKind.ASSESSMENT) GoalSnapshotKind.ASSESSMENT else GoalSnapshotKind.STAGE
            check(goalSnapshot.kind == expectedSnapshotKind, "goalSnapshot.kind", ValidationCodes.MISMATCH)
            nested("goalSnapshot", goalSnapshot.validate())
            check(start.runId == id, "start.runId", ValidationCodes.MISMATCH)
            nested("start", start.validateAgainst(startedAt))
            if (kind.isStageRun) {
                if (start.stageRuleVersion != null) {
                    required(start.journeyId, "start.journeyId")
                    required(start.journeyKind, "start.journeyKind")
                }
                required(start.ladderId, "start.ladderId")
                required(start.currentStageNumber, "start.currentStageNumber")
                required(start.selectedStageNumber, "start.selectedStageNumber")
            } else {
                absent(start.journeyId, "start.journeyId")
                absent(start.journeyKind, "start.journeyKind")
                absent(start.ladderId, "start.ladderId")
                absent(start.currentStageNumber, "start.currentStageNumber")
                absent(start.selectedStageNumber, "start.selectedStageNumber")
            }
            if (kind == RunKind.CHALLENGE) {
                required(start.challengeStageNumber, "start.challengeStageNumber")
                required(start.challengeGoal, "start.challengeGoal")
            }
            if (mode == RunMode.PHONE) required(phonePosition, "phonePosition")
            checkIn?.let {
                check(it.runId == id, "checkIn.runId", ValidationCodes.MISMATCH)
                nested("checkIn", it.validate())
            }

            nested("tracking", tracking.validate())
            if (start.journeyKind != JourneyKind.HOLD || start.axis != Axis.DISTANCE) {
                absent(tracking.maxContinuousDistanceMeters, "tracking.maxContinuousDistanceMeters")
            }
            notBefore(startedAt, tracking.endedAt, "tracking.endedAt")
            // 측정은 완료 여부를 쓰지 않는다(006 FR-039).
            if (kind == RunKind.ASSESSMENT) absent(tracking.completed, "tracking.completed")

            report?.let { report ->
                nested("report", report.validate())
                report.calories?.let {
                    check(it.runId == id, "report.calories.runId", ValidationCodes.MISMATCH)
                    check(
                        it.weightKg == start.weightKg && it.weightSource == start.weightSource,
                        "report.calories.weightKg",
                        ValidationCodes.MISMATCH,
                    )
                }
                report.targetDistanceMeasurement?.let {
                    check(it.runId == id, "report.targetDistanceMeasurement.runId", ValidationCodes.MISMATCH)
                }
                report.fixedTimeDistanceMeasurement?.let {
                    check(start.journeyKind == JourneyKind.EXTEND, "report.fixedTimeDistanceMeasurement", ValidationCodes.NOT_ALLOWED)
                    check(it.runId == id, "report.fixedTimeDistanceMeasurement.runId", ValidationCodes.MISMATCH)
                    check(
                        it.fixedDurationMs == goalSnapshot.goal?.durationMs,
                        "report.fixedTimeDistanceMeasurement.fixedDurationMs",
                        ValidationCodes.MISMATCH,
                    )
                    check(
                        it.fixedDurationMs <= tracking.movingMs && it.distanceMeters <= tracking.distanceMeters,
                        "report.fixedTimeDistanceMeasurement",
                        ValidationCodes.OUT_OF_RANGE,
                    )
                    notBefore(startedAt, it.reachedAt, "report.fixedTimeDistanceMeasurement.reachedAt")
                    notBefore(it.reachedAt, tracking.endedAt, "report.fixedTimeDistanceMeasurement.reachedAt")
                }
            }

            nested("judgement", judgement.validate())
            if (judgement.promotionApplied) check(kind == RunKind.CHALLENGE, "judgement.promotionApplied", ValidationCodes.NOT_ALLOWED)
            if (supplementedGroups.isNotEmpty()) check(!inProgress, "supplementedGroups", ValidationCodes.NOT_ALLOWED)
        }
}
