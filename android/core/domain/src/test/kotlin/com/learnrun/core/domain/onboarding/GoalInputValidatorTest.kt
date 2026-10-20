package com.learnrun.core.domain.onboarding

import com.learnrun.core.fixtures.onboarding.GoalInputCase
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Named
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** 서버 GoalInputPolicyTest와 같은 표(OnboardingFixtures.goalInputCases)를 읽는다(SC-004). */
class GoalInputValidatorTest {
    @ParameterizedTest
    @MethodSource("cases")
    fun `표본마다 기대한 위반 코드와 필드를 돌려준다`(case: GoalInputCase) {
        assertEquals(case.expected, GoalInputValidator.validate(case.axis, case.input, case.currentWeightKg))
    }

    companion object {
        @JvmStatic
        fun cases() = OnboardingFixtures.goalInputCases.map { Named.of(it.name, it) }
    }
}
