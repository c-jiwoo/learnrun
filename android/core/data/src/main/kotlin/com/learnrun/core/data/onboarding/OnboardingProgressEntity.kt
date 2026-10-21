package com.learnrun.core.data.onboarding

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import java.time.Instant
import java.util.UUID

/** 002 data-model 2절. revision·updated_at·change_seq는 001 동기화 메타데이터로 서버가 발급하며 받기 전에는 null이다. */
@Entity(tableName = "onboarding_progress")
data class OnboardingProgressEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "last_saved_step") val lastSavedStep: OnboardingStep?,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "last_saved_at") val lastSavedAt: Instant?,
    @ColumnInfo(name = "completed_at") val completedAt: Instant?,
    @ColumnInfo(name = "run_answer_choice") val runAnswerChoice: RunAnswerChoice?,
    @ColumnInfo(name = "recommended_axis") val recommendedAxis: Axis?,
    @ColumnInfo(name = "axis_kept_default") val axisKeptDefault: Boolean?,
    @ColumnInfo(name = "recommended_weekly_frequency") val recommendedWeeklyFrequency: Int?,
    @ColumnInfo(name = "weekly_frequency_kept_default") val weeklyFrequencyKeptDefault: Boolean?,
    @ColumnInfo(name = "reminder_outcome") val reminderOutcome: ReminderOutcome?,
    @ColumnInfo(name = "revision") val revision: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
    @ColumnInfo(name = "change_seq") val changeSeq: Long?,
) {
    fun toDomain(): OnboardingProgress =
        OnboardingProgress(
            userId = Id(UUID.fromString(userId)),
            lastSavedStep = lastSavedStep,
            startedAt = startedAt,
            lastSavedAt = lastSavedAt,
            completedAt = completedAt,
            runAnswerChoice = runAnswerChoice,
            recommendedAxis = recommendedAxis,
            axisKeptDefault = axisKeptDefault,
            recommendedWeeklyFrequency = recommendedWeeklyFrequency,
            weeklyFrequencyKeptDefault = weeklyFrequencyKeptDefault,
            reminderOutcome = reminderOutcome,
        )
}

/** 로컬 변경은 서버가 준 메타데이터를 그대로 두고 값만 바꾼다. */
fun OnboardingProgress.toEntity(previous: OnboardingProgressEntity?): OnboardingProgressEntity =
    OnboardingProgressEntity(
        userId = userId.toString(),
        lastSavedStep = lastSavedStep,
        startedAt = startedAt,
        lastSavedAt = lastSavedAt,
        completedAt = completedAt,
        runAnswerChoice = runAnswerChoice,
        recommendedAxis = recommendedAxis,
        axisKeptDefault = axisKeptDefault,
        recommendedWeeklyFrequency = recommendedWeeklyFrequency,
        weeklyFrequencyKeptDefault = weeklyFrequencyKeptDefault,
        reminderOutcome = reminderOutcome,
        revision = previous?.revision,
        updatedAt = previous?.updatedAt,
        changeSeq = previous?.changeSeq,
    )
