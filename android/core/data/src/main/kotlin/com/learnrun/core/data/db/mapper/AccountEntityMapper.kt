package com.learnrun.core.data.db.mapper

import com.learnrun.core.data.db.entity.ConsentRecordEntity
import com.learnrun.core.data.db.entity.GoalChangeReservationEntity
import com.learnrun.core.data.db.entity.LadderReplacementHistoryEntity
import com.learnrun.core.data.db.entity.LadderReservationEntity
import com.learnrun.core.data.db.entity.MeasurementResultEntity
import com.learnrun.core.data.db.entity.PermissionStateEntity
import com.learnrun.core.data.db.entity.StageStateEntity
import com.learnrun.core.data.db.entity.UserEntity
import com.learnrun.core.data.db.entity.UserProfileEntity
import com.learnrun.core.data.db.entity.toColumns
import com.learnrun.core.data.network.dto.goalChangeValueFromJson
import com.learnrun.core.data.network.dto.toJsonText
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import java.time.Instant

// 계정·프로필·스테이지 쪽 도메인 ↔ Room entity.

fun User.toEntity(): UserEntity =
    UserEntity(id.toString(), provider, nickname, createdAt, deletionRequestedAt, status, purgeAt, accountHint, avatarUrl)

fun UserEntity.toDomain(): User =
    User(id.toId(), provider, nickname, createdAt, deletionRequestedAt, status, purgeAt, accountHint, avatarUrl)

/** [revision]·[updatedAt]은 서버가 준 값이다. 로컬에서만 바꿀 때는 저장된 값을 그대로 넘긴다. */
fun UserProfile.toEntity(
    revision: Long?,
    updatedAt: Instant?,
): UserProfileEntity =
    UserProfileEntity(
        userId = userId.toString(),
        experience = experience,
        continuousRunAnswerMinutes = continuousRunAnswerMinutes,
        axis = axis,
        targetDistanceMeters = targetDistanceMeters,
        goal = goal?.toColumns(),
        weeklyFrequency = weeklyFrequency,
        currentWeightKg = currentWeightKg,
        birthYear = birthYear,
        defaultRunMode = defaultRunMode,
        defaultPhonePosition = defaultPhonePosition,
        notificationTime = notificationTime,
        notificationDays = notificationDays,
        watchConnected = watchConnected,
        friendNotificationPublic = friendNotificationPublic,
        friendNotificationReceive = friendNotificationReceive,
        friendSharePromptedAt = friendSharePromptedAt,
        heightCm = heightCm,
        sex = sex,
        weeklyReportNotificationReceive = weeklyReportNotificationReceive,
        revision = revision,
        updatedAt = updatedAt,
    )

fun UserProfileEntity.toDomain(): UserProfile =
    UserProfile(
        userId = userId.toId(),
        experience = experience,
        continuousRunAnswerMinutes = continuousRunAnswerMinutes,
        axis = axis,
        targetDistanceMeters = targetDistanceMeters,
        goal = goal?.toDomain(),
        weeklyFrequency = weeklyFrequency,
        currentWeightKg = currentWeightKg,
        birthYear = birthYear,
        defaultRunMode = defaultRunMode,
        defaultPhonePosition = defaultPhonePosition,
        notificationTime = notificationTime,
        notificationDays = notificationDays,
        watchConnected = watchConnected,
        friendNotificationPublic = friendNotificationPublic,
        friendNotificationReceive = friendNotificationReceive,
        friendSharePromptedAt = friendSharePromptedAt,
        heightCm = heightCm,
        sex = sex,
        weeklyReportNotificationReceive = weeklyReportNotificationReceive,
    )

fun GoalChangeReservation.toEntity(): GoalChangeReservationEntity =
    GoalChangeReservationEntity(
        id = id.toString(),
        userId = userId.toString(),
        field = field,
        previousValue = previousValue.toJsonText(),
        newValue = newValue.toJsonText(),
        changedAt = changedAt,
        effectiveOn = effectiveOn,
        zoneId = zoneId,
        status = status,
        appliedAt = appliedAt,
        cancelledAt = cancelledAt,
    )

/** 이전·새 값 JSON이 field와 맞지 않으면 Validation으로 돌려준다. */
fun GoalChangeReservationEntity.toDomain(): DomainResult<GoalChangeReservation> =
    goalChangeValueFromJson(field, previousValue).flatMap { previous ->
        goalChangeValueFromJson(field, newValue).map { next ->
            GoalChangeReservation(
                id = id.toId(),
                userId = userId.toId(),
                field = field,
                previousValue = previous,
                newValue = next,
                changedAt = changedAt,
                effectiveOn = effectiveOn,
                zoneId = zoneId,
                status = status,
                appliedAt = appliedAt,
                cancelledAt = cancelledAt,
            )
        }
    }

fun ConsentRecord.toEntity(): ConsentRecordEntity =
    ConsentRecordEntity(id.toString(), userId.toString(), kind, textVersion, agreedAt, withdrawnAt, withdrawalObservedAt, serverReceivedAt)

fun ConsentRecordEntity.toDomain(): ConsentRecord =
    ConsentRecord(id.toId(), userId.toId(), kind, textVersion, agreedAt, withdrawnAt, withdrawalObservedAt, serverReceivedAt)

fun PermissionState.toEntity(): PermissionStateEntity =
    PermissionStateEntity(
        deviceId.toString(),
        location,
        activity,
        notification,
        batteryGuideSeen,
        locationCanRequest,
        activityApplicable,
        notificationApplicable,
        observedAt,
    )

fun PermissionStateEntity.toDomain(): PermissionState =
    PermissionState(
        deviceId.toId(),
        location,
        activity,
        notification,
        batteryGuideSeen,
        locationCanRequest,
        activityApplicable,
        notificationApplicable,
        observedAt,
    )

fun StageState.toEntity(): StageStateEntity =
    StageStateEntity(
        userId = userId.toString(),
        currentStageNumber = currentStageNumber,
        reachedAt = reachedAt,
        axis = axis,
        maintenanceGoal = maintenanceGoal.toColumns(),
        challengeGoal = challengeGoal?.toColumns(),
        targetPace = targetPace.toColumns(),
        ladderId = ladderId.toString(),
        firstStageNumber = firstStageNumber,
        firstStageGoal = firstStageGoal.toColumns(),
        assessmentId = assessmentId.toString(),
        weeklyCompletedRuns = weeklyCompletedRuns,
        belongingWeek = belongingWeek,
        journeyId = journeyId?.toString(),
        journeyKind = journeyKind,
    )

fun StageStateEntity.toDomain(): StageState =
    StageState(
        userId = userId.toId(),
        currentStageNumber = currentStageNumber,
        reachedAt = reachedAt,
        axis = axis,
        maintenanceGoal = maintenanceGoal.toDomain(),
        challengeGoal = challengeGoal?.toDomain(),
        targetPace = targetPace.toDomain(),
        ladderId = ladderId.toId(),
        firstStageNumber = firstStageNumber,
        firstStageGoal = firstStageGoal.toDomain(),
        assessmentId = assessmentId.toId(),
        weeklyCompletedRuns = weeklyCompletedRuns,
        belongingWeek = belongingWeek,
        journeyId = journeyId?.toId(),
        journeyKind = journeyKind,
    )

fun MeasurementResult.toEntity(): MeasurementResultEntity =
    MeasurementResultEntity(
        id = id.toString(),
        userId = userId.toString(),
        runId = runId.toString(),
        type = type,
        configuration = configuration,
        sustainedMs = sustainedMs,
        distanceMeters = distanceMeters,
        comfortablePaceSecPerKm = comfortablePaceSecPerKm,
        endReason = endReason,
        perceivedExertion = perceivedExertion,
        valid = valid,
        invalidReason = invalidReason,
        measuredAt = measuredAt,
        axis = axis,
        goal = goal?.toColumns(),
        estimatedTargetTimeMs = estimatedTargetTimeMs,
        stageRuleVersion = stageRuleVersion,
    )

fun MeasurementResultEntity.toDomain(): MeasurementResult =
    MeasurementResult(
        id = id.toId(),
        userId = userId.toId(),
        runId = runId.toId(),
        type = type,
        configuration = configuration,
        sustainedMs = sustainedMs,
        distanceMeters = distanceMeters,
        comfortablePaceSecPerKm = comfortablePaceSecPerKm,
        endReason = endReason,
        perceivedExertion = perceivedExertion,
        valid = valid,
        invalidReason = invalidReason,
        measuredAt = measuredAt,
        axis = axis,
        goal = goal?.toDomain(),
        estimatedTargetTimeMs = estimatedTargetTimeMs,
        stageRuleVersion = stageRuleVersion,
    )

fun LadderReservation.toEntity(): LadderReservationEntity =
    LadderReservationEntity(
        id = id.toString(),
        userId = userId.toString(),
        measurementId = measurementId.toString(),
        axis = axis,
        goal = goal?.toColumns(),
        recommendedFirstGoal = recommendedFirstGoal.toColumns(),
        reason = reason,
        recommendedPace = recommendedPace.toColumns(),
        choice = choice,
        selectedFirstGoal = selectedFirstGoal?.toColumns(),
        selectedAt = selectedAt,
        boundary = boundary,
        status = status,
        appliedLadderId = appliedLadderId?.toString(),
        startStageNumber = startStageNumber,
        appliedAt = appliedAt,
        appliedWeek = appliedWeek,
        appliedJourneyId = appliedJourneyId?.toString(),
        journeyKind = journeyKind,
    )

fun LadderReservationEntity.toDomain(): LadderReservation =
    LadderReservation(
        id = id.toId(),
        userId = userId.toId(),
        measurementId = measurementId.toId(),
        axis = axis,
        goal = goal?.toDomain(),
        recommendedFirstGoal = recommendedFirstGoal.toDomain(),
        reason = reason,
        recommendedPace = recommendedPace.toDomain(),
        choice = choice,
        selectedFirstGoal = selectedFirstGoal?.toDomain(),
        selectedAt = selectedAt,
        boundary = boundary,
        status = status,
        appliedLadderId = appliedLadderId?.toId(),
        startStageNumber = startStageNumber,
        appliedAt = appliedAt,
        appliedWeek = appliedWeek,
        appliedJourneyId = appliedJourneyId?.toId(),
        journeyKind = journeyKind,
    )

fun LadderReplacementHistory.toEntity(): LadderReplacementHistoryEntity =
    LadderReplacementHistoryEntity(
        id = id.toString(),
        userId = userId.toString(),
        previousLadderId = previousLadderId.toString(),
        newLadderId = newLadderId.toString(),
        reason = reason,
        referenceRunId = referenceRunId?.toString(),
        goalChangeReservationId = goalChangeReservationId?.toString(),
        selectedAt = selectedAt,
        appliedAt = appliedAt,
        appliedWeek = appliedWeek,
        previousLastStageNumber = previousLastStageNumber,
        newStartStageNumber = newStartStageNumber,
        newAxis = newAxis,
        newGoal = newGoal.toColumns(),
        profileChangeId = profileChangeId?.toString(),
        previousJourneyId = previousJourneyId?.toString(),
        newJourneyId = newJourneyId?.toString(),
        newJourneyKind = newJourneyKind,
        referenceMeasurementId = referenceMeasurementId?.toString(),
    )

fun LadderReplacementHistoryEntity.toDomain(): LadderReplacementHistory =
    LadderReplacementHistory(
        id = id.toId(),
        userId = userId.toId(),
        previousLadderId = previousLadderId.toId(),
        newLadderId = newLadderId.toId(),
        reason = reason,
        referenceRunId = referenceRunId?.toId(),
        goalChangeReservationId = goalChangeReservationId?.toId(),
        selectedAt = selectedAt,
        appliedAt = appliedAt,
        appliedWeek = appliedWeek,
        previousLastStageNumber = previousLastStageNumber,
        newStartStageNumber = newStartStageNumber,
        newAxis = newAxis,
        newGoal = newGoal.toDomain(),
        profileChangeId = profileChangeId?.toId(),
        previousJourneyId = previousJourneyId?.toId(),
        newJourneyId = newJourneyId?.toId(),
        newJourneyKind = newJourneyKind,
        referenceMeasurementId = referenceMeasurementId?.toId(),
    )
