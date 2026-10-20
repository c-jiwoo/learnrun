package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant

class OnboardingProgressTransitionTest {
    private val userId = Id.parse("2d7a4c1e-8b3f-4a6d-9e0c-5f1b2a3c4d5e").getOrNull()!!
    private val startedAt = Instant.parse("2026-10-19T00:00:00Z")
    private val later = startedAt.plusSeconds(60)

    // 맞춤 질문까지 저장했으면 답도 남아 있다.
    private fun progressAt(step: OnboardingStep?): OnboardingProgress =
        OnboardingProgress.start(userId, startedAt).copy(
            lastSavedStep = step,
            runAnswerChoice = RunAnswerChoice.UNDER_5.takeIf { step != null && step >= OnboardingStep.RUN_ANSWER },
        )

    private fun DomainResult<*>.validationCode(): String? = (errorOrNull() as? DomainError.Validation)?.code

    @Nested
    inner class Advance {
        @Test
        fun `단계를 저장하면 lastSavedStep과 lastSavedAt이 바뀐다`() {
            val saved = progressAt(null).advance(OnboardingStep.EXPERIENCE, later).getOrNull()!!

            assertEquals(OnboardingStep.EXPERIENCE, saved.lastSavedStep)
            assertEquals(later, saved.lastSavedAt)
            assertEquals(startedAt, saved.startedAt)
            assertNull(saved.completedAt)
        }

        @Test
        fun `뒤로 가서 앞 단계를 다시 저장해도 lastSavedStep은 줄지 않는다`() {
            val saved = progressAt(OnboardingStep.GOAL).advance(OnboardingStep.EXPERIENCE, later).getOrNull()!!

            assertEquals(OnboardingStep.GOAL, saved.lastSavedStep)
            assertEquals(later, saved.lastSavedAt)
        }

        @Test
        fun `COMPLETED로 가면 completedAt이 저장 시각이다`() {
            val completed = progressAt(OnboardingStep.REMINDER).advance(OnboardingStep.COMPLETED, later).getOrNull()!!

            assertEquals(OnboardingStep.COMPLETED, completed.lastSavedStep)
            assertEquals(later, completed.completedAt)
            assertTrue(completed.isCompleted)
        }

        @ParameterizedTest
        @EnumSource(OnboardingStep::class)
        fun `COMPLETED 이후에는 어떤 단계도 저장하지 않는다`(step: OnboardingStep) {
            val completed = progressAt(OnboardingStep.REMINDER).advance(OnboardingStep.COMPLETED, startedAt).getOrNull()!!

            val result = completed.advance(step, later)

            assertEquals(ValidationCodes.INVALID_TRANSITION, result.validationCode())
        }
    }

    @Nested
    inner class ResumeStep {
        @Test
        fun `아무것도 저장하지 않았으면 경험 단계부터 보여 준다`() {
            assertEquals(OnboardingStep.EXPERIENCE, progressAt(null).resumeStep())
        }

        @Test
        fun `재진입하면 마지막으로 저장한 단계의 다음 단계를 보여 준다`() {
            assertEquals(OnboardingStep.RUN_ANSWER, progressAt(OnboardingStep.EXPERIENCE).resumeStep())
            assertEquals(OnboardingStep.GOAL, progressAt(OnboardingStep.RUN_ANSWER).resumeStep())
            assertEquals(OnboardingStep.WEEKLY_FREQUENCY, progressAt(OnboardingStep.GOAL).resumeStep())
            assertEquals(OnboardingStep.REMINDER, progressAt(OnboardingStep.WEEKLY_FREQUENCY).resumeStep())
        }

        @Test
        fun `알림 단계까지 저장했으면 완료 처리만 남는다`() {
            assertEquals(OnboardingStep.COMPLETED, progressAt(OnboardingStep.REMINDER).resumeStep())
        }

        @Test
        fun `경험을 바꿔 맞춤 질문 답이 지워졌으면 맞춤 질문부터 다시 보여 준다`() {
            val cleared = progressAt(OnboardingStep.GOAL).copy(runAnswerChoice = null)

            assertEquals(OnboardingStep.RUN_ANSWER, cleared.resumeStep())
        }

        @Test
        fun `완료했으면 온보딩을 다시 보여 주지 않는다`() {
            val completed = progressAt(OnboardingStep.REMINDER).advance(OnboardingStep.COMPLETED, later).getOrNull()!!

            assertNull(completed.resumeStep())
        }
    }
}
