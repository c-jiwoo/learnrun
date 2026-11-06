package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.enumCode
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.map
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalTime

class CommonTypesTest {
    private fun DomainResult<*>.validationCode(): String? = (errorOrNull() as? DomainError.Validation)?.code

    private fun DomainResult<*>.validationField(): String? = (errorOrNull() as? DomainError.Validation)?.field

    @Nested
    inner class PaceRangeRules {
        @Test
        fun `NaN과 Infinity는 거절한다`() {
            assertEquals(ValidationCodes.NOT_FINITE, PaceRange(Double.NaN, 400.0).validate().validationCode())
            assertEquals(ValidationCodes.NOT_FINITE, PaceRange(300.0, Double.POSITIVE_INFINITY).validate().validationCode())
            assertEquals("fastSecPerKm", PaceRange(Double.NaN, 400.0).validate().validationField())
        }

        @Test
        fun `fast는 0보다 커야 한다`() {
            assertEquals(ValidationCodes.OUT_OF_RANGE, PaceRange(0.0, 400.0).validate().validationCode())
            assertEquals(ValidationCodes.OUT_OF_RANGE, PaceRange(-1.0, 400.0).validate().validationCode())
        }

        @Test
        fun `fast가 slow보다 크면 거절하고 같으면 허용한다`() {
            assertEquals(ValidationCodes.OUT_OF_RANGE, PaceRange(401.0, 400.0).validate().validationCode())
            val same = PaceRange(400.0, 400.0)
            assertEquals(DomainResult.Success(same), same.validate())
        }
    }

    @Nested
    inner class GoalRules {
        @Test
        fun `시간 고정 목표 거리와 거리 고정 목표 기록을 함께 받는다`() {
            listOf(
                Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3970.0),
                Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_559_000),
            ).forEach { assertInstanceOf(DomainResult.Success::class.java, it.validate()) }
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 0.0).validate().validationCode(),
            )
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 0).validate().validationCode(),
            )
        }

        @Test
        fun `RECORD는 distanceMeters가 필수이고 targetTimeMs는 선택이다`() {
            assertEquals(ValidationCodes.REQUIRED, Goal(Axis.RECORD).validate().validationCode())
            assertEquals("distanceMeters", Goal(Axis.RECORD).validate().validationField())
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.RECORD, distanceMeters = 5000.0).validate())
            assertInstanceOf(
                DomainResult.Success::class.java,
                Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_800_000).validate(),
            )
        }

        @Test
        fun `WEIGHT는 targetWeightKg와 periodWeeks가 각각 선택이다`() {
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.WEIGHT).validate())
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.WEIGHT, targetWeightKg = 60.5).validate())
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.WEIGHT, periodWeeks = 8).validate())
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.WEIGHT, targetWeightKg = 60.5, periodWeeks = 8).validate())
        }

        @Test
        fun `DURATION과 DISTANCE는 해당 값 하나만 채운다`() {
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.DURATION, durationMs = 1_200_000).validate())
            assertEquals(ValidationCodes.REQUIRED, Goal(Axis.DURATION).validate().validationCode())
            assertInstanceOf(DomainResult.Success::class.java, Goal(Axis.DISTANCE, distanceMeters = 3000.0).validate())
            assertEquals(ValidationCodes.REQUIRED, Goal(Axis.DISTANCE).validate().validationCode())
        }

        @Test
        fun `축에 맞지 않는 값은 거절한다`() {
            val cases =
                listOf(
                    Goal(Axis.RECORD, distanceMeters = 5000.0, durationMs = 1000) to "durationMs",
                    Goal(Axis.WEIGHT, distanceMeters = 5000.0) to "distanceMeters",
                    Goal(Axis.DURATION, durationMs = 1000, targetTimeMs = 1000) to "targetTimeMs",
                    Goal(Axis.DISTANCE, distanceMeters = 3000.0, targetWeightKg = 60.0) to "targetWeightKg",
                    Goal(Axis.DISTANCE, distanceMeters = 3000.0, periodWeeks = 4) to "periodWeeks",
                )
            cases.forEach { (goal, field) ->
                val result = goal.validate()
                assertEquals(ValidationCodes.NOT_ALLOWED, result.validationCode(), goal.toString())
                assertEquals(field, result.validationField(), goal.toString())
            }
        }

        @Test
        fun `값 범위와 NaN을 검사한다`() {
            assertEquals(ValidationCodes.NOT_FINITE, Goal(Axis.DISTANCE, distanceMeters = Double.NaN).validate().validationCode())
            assertEquals(
                ValidationCodes.NOT_FINITE,
                Goal(Axis.WEIGHT, targetWeightKg = Double.POSITIVE_INFINITY).validate().validationCode(),
            )
            assertEquals(ValidationCodes.OUT_OF_RANGE, Goal(Axis.DURATION, durationMs = 0).validate().validationCode())
            assertEquals(ValidationCodes.OUT_OF_RANGE, Goal(Axis.WEIGHT, periodWeeks = 0).validate().validationCode())
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 0).validate().validationCode(),
            )
        }
    }

    @Nested
    inner class NullAndZero {
        private val userId = Id.parse("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b").getOrNull()!!

        private fun profile() = UserProfile.initial(userId)

        @Test
        fun `체중 null은 미입력이고 0은 잘못된 값이다`() {
            assertInstanceOf(DomainResult.Success::class.java, profile().validate(currentYear = 2026))
            assertNull(profile().currentWeightKg)
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                profile().copy(currentWeightKg = 0.0).validate(currentYear = 2026).validationCode(),
            )
        }

        @Test
        fun `신장은 100~250cm·0_1 단위만 받고 null은 미입력이다`() {
            assertNull(profile().heightCm)
            listOf(100.0, 172.5, 250.0).forEach {
                assertInstanceOf(DomainResult.Success::class.java, profile().copy(heightCm = it).validate(currentYear = 2026))
            }
            listOf(99.9, 250.1, 0.0).forEach {
                assertEquals(ValidationCodes.OUT_OF_RANGE, profile().copy(heightCm = it).validate(currentYear = 2026).validationCode())
            }
            assertEquals("heightCm", profile().copy(heightCm = 99.9).validate(currentYear = 2026).validationField())
            assertEquals(
                ValidationCodes.INVALID_FORMAT,
                profile().copy(heightCm = 170.05).validate(currentYear = 2026).validationCode(),
            )
            assertEquals(ValidationCodes.NOT_FINITE, profile().copy(heightCm = Double.NaN).validate(currentYear = 2026).validationCode())
        }

        @Test
        fun `성별 null은 미입력이고 UNSPECIFIED는 고른 값이다`() {
            assertNull(profile().sex)
            Sex.entries.forEach {
                assertInstanceOf(DomainResult.Success::class.java, profile().copy(sex = it).validate(currentYear = 2026))
            }
        }

        @Test
        fun `달리기 답 0분은 null과 다른 유효한 값이다`() {
            assertInstanceOf(
                DomainResult.Success::class.java,
                profile().copy(continuousRunAnswerMinutes = 0).validate(currentYear = 2026),
            )
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                profile().copy(continuousRunAnswerMinutes = -1).validate(currentYear = 2026).validationCode(),
            )
        }

        @Test
        fun `RECORD 프로필은 목표 거리가 필요하고 goal 거리와 같아야 한다`() {
            val base = profile().copy(axis = Axis.RECORD)
            assertEquals(ValidationCodes.REQUIRED, base.validate(2026).validationCode())
            val ok = base.copy(targetDistanceMeters = 5000.0, goal = Goal(Axis.RECORD, distanceMeters = 5000.0))
            assertInstanceOf(DomainResult.Success::class.java, ok.validate(2026))
            assertEquals(
                ValidationCodes.MISMATCH,
                ok.copy(goal = Goal(Axis.RECORD, distanceMeters = 10000.0)).validate(2026).validationCode(),
            )
            assertEquals(
                ValidationCodes.MISMATCH,
                ok.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 5000.0)).validate(2026).validationCode(),
            )
        }

        @Test
        fun `주간 빈도 범위와 알림 요일을 검사한다`() {
            assertEquals(ValidationCodes.OUT_OF_RANGE, profile().copy(weeklyFrequency = 0).validate(2026).validationCode())
            assertEquals(ValidationCodes.OUT_OF_RANGE, profile().copy(weeklyFrequency = 8).validate(2026).validationCode())
            assertEquals(
                ValidationCodes.OUT_OF_RANGE,
                profile().copy(notificationTime = LocalTime.of(7, 0), notificationDays = setOf(0)).validate(2026).validationCode(),
            )
            assertEquals(
                ValidationCodes.REQUIRED,
                profile().copy(notificationTime = LocalTime.of(7, 0)).validate(2026).validationCode(),
            )
            assertEquals(ValidationCodes.OUT_OF_RANGE, profile().copy(birthYear = 2027).validate(2026).validationCode())
        }

        @Test
        fun `첫 사용자 기본값은 data-model 2절을 따른다`() {
            val initial = profile()
            assertEquals(RunMode.PHONE, initial.defaultRunMode)
            assertNull(initial.defaultPhonePosition)
            assertEquals(false, initial.watchConnected)
            assertEquals(emptySet<Int>(), initial.notificationDays)
        }
    }

    @Nested
    inner class IdAndCodes {
        @Test
        fun `Id는 UUIDv4 문자열만 받는다`() {
            val text = "6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"
            assertEquals(text, Id.parse(text).getOrNull()?.toString())
            assertEquals(ValidationCodes.INVALID_FORMAT, Id.parse("6f1c2a3b-4d5e-1f60-8a7b-9c0d1e2f3a4b").validationCode())
            assertEquals(ValidationCodes.INVALID_FORMAT, Id.parse("1-1-1-1-1").validationCode())
            assertEquals(ValidationCodes.INVALID_FORMAT, Id.parse("").validationCode())
        }

        @Test
        fun `코드 목록 밖 enum 값은 거절한다`() {
            assertEquals(DomainResult.Success(Axis.RECORD), enumCode<Axis>("RECORD", "axis"))
            val unknown = enumCode<Axis>("SPEED", "axis")
            assertEquals(DomainError.Validation(ValidationCodes.UNKNOWN_CODE, "axis"), unknown.errorOrNull())
        }
    }

    @Test
    fun `DomainResult map과 flatMap은 실패를 그대로 넘긴다`() {
        val ok: DomainResult<Int> = DomainResult.Success(2)
        assertEquals(DomainResult.Success(4), ok.map { it * 2 })
        val failure: DomainResult<Int> = DomainResult.Failure(DomainError.Offline)
        assertEquals(failure, failure.map { it * 2 })
        assertEquals(DomainError.Offline, ok.flatMap { failure }.errorOrNull())
    }
}
