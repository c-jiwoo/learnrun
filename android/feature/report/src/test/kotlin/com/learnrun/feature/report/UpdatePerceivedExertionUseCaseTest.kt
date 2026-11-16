package com.learnrun.feature.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.domain.report.PerceivedExertionWriter
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.RunRepositoryPerceivedExertionWriter
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T049: 체감 강도 저장 use case. supplementReport로 perceivedExertion만 바꾸고 확정 값(비율·통과·실측 기록·칼로리)은 그대로 둔다.
// 결과 화면과 011 상세가 같은 use case를 쓴다. 측정 기록(003)과 report가 아직 없는 기록은 쓰지 않는다.
class UpdatePerceivedExertionUseCaseTest {
    private val runs = MutableStateFlow<RunRecord?>(null)
    private val supplements = mutableListOf<ReportResult>()

    private val repository: RunRepository =
        object : RunRepository by InMemoryRunRepository(
            ResultFixtures.RUN_ID,
            FixedClock(Instant.EPOCH, ZoneId.of("Asia/Seoul")),
            SeededIdGenerator(1),
        ) {
            override fun observe(id: RunId): Flow<RunRecord?> = runs

            override suspend fun supplementReport(
                id: RunId,
                result: ReportResult,
            ): DomainResult<Unit> {
                supplements += result
                runs.value = runs.value?.copy(report = result.report)
                return DomainResult.Success(Unit)
            }
        }

    private val update = UpdatePerceivedExertionUseCase(RunRepositoryPerceivedExertionWriter(repository))

    private val finalized =
        record(
            axis = Axis.RECORD,
            report =
                report(
                    ratio = 0.91,
                    cv = 0.05,
                    passed = true,
                    caloriesKcal = 324.7,
                    measurement =
                        TargetDistanceMeasurement(
                            runId = ResultFixtures.RUN_ID,
                            targetDistanceMeters = 5_000.0,
                            movingMs = 1_500_000,
                            reachedAt = ResultFixtures.STARTED_AT.plusSeconds(1_500),
                            calculatedAt = ResultFixtures.STARTED_AT.plusSeconds(1_800),
                            ruleVersion = "report-1.0.0",
                        ),
                ),
        )

    @Test
    fun `힘들어요를 고르면 체감 강도 4만 바꾸고 확정 값은 그대로다`() =
        runTest {
            runs.value = finalized

            val result = update(ResultFixtures.RUN_ID, 4)

            assertEquals(DomainResult.Success(Unit), result)
            val saved = runs.value!!.report!!
            assertEquals(4, saved.perceivedExertion)
            // 체감 강도만 다르고 나머지 report 영역은 같다.
            assertEquals(finalized.report!!.copy(perceivedExertion = 4), saved)
            assertEquals(1, supplements.size)
        }

    @Test
    fun `이미 고른 값을 다른 표정으로 바꾸려 하면 거절하고 처음 값을 그대로 둔다`() =
        runTest {
            runs.value = finalized.copy(report = finalized.report!!.copy(perceivedExertion = 2))

            val result = update(ResultFixtures.RUN_ID, 5)

            assertEquals(DomainResult.Failure(DomainError.Conflict(PerceivedExertionRule.ALREADY_CHOSEN)), result)
            assertEquals(2, runs.value!!.report!!.perceivedExertion)
            assertTrue(supplements.isEmpty())
        }

    @Test
    fun `같은 값을 다시 고르면 저장하지 않는다`() =
        runTest {
            runs.value = finalized.copy(report = finalized.report!!.copy(perceivedExertion = 3))

            assertEquals(DomainResult.Success(Unit), update(ResultFixtures.RUN_ID, 3))
            assertTrue(supplements.isEmpty())
        }

    @Test
    fun `기록 상세에서 다시 연 기록도 고르지 않았으면 같은 use case로 고르고 확정 값은 다시 계산하지 않는다`() =
        runTest {
            // 기록 상세는 결과 화면 ViewModel 없이 PerceivedExertionWriter port만으로 이 use case를 만든다.
            val fromRecords = UpdatePerceivedExertionUseCase(RunRepositoryPerceivedExertionWriter(repository))
            runs.value = finalized

            fromRecords(ResultFixtures.RUN_ID, 1)

            val saved = runs.value!!.report!!
            assertEquals(1, saved.perceivedExertion)
            assertEquals(0.91, saved.inRangeTimeRatio)
            assertEquals(true, saved.passed)
            assertEquals(1_500_000L, saved.targetDistanceMeasurement?.movingMs)
            assertEquals(324.7, saved.calories?.caloriesKcal)
        }

    @Test
    fun `1~5 밖의 값은 저장하지 않는다`() =
        runTest {
            runs.value = finalized

            listOf(0, 6).forEach { level ->
                assertEquals(
                    DomainResult.Failure(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "perceivedExertion")),
                    update(ResultFixtures.RUN_ID, level),
                )
            }
            assertTrue(supplements.isEmpty())
        }

    @Test
    fun `측정 기록은 003이 체감 강도를 맡아 여기서 쓰지 않는다`() =
        runTest {
            runs.value = record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "kind")),
                update(ResultFixtures.RUN_ID, 3),
            )
            assertTrue(supplements.isEmpty())
        }

    @Test
    fun `종료 처리가 report를 쓰기 전이면 저장하지 않는다`() =
        runTest {
            runs.value = record(report = null)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "report")),
                update(ResultFixtures.RUN_ID, 3),
            )
            assertTrue(supplements.isEmpty())
        }

    @Test
    fun `기록이 없으면 저장하지 않는다`() =
        runTest {
            assertEquals(
                DomainResult.Failure(DomainError.Conflict(UpdatePerceivedExertionUseCase.RUN_NOT_FOUND)),
                update(ResultFixtures.RUN_ID, 3),
            )
        }

    @Test
    fun `저장 port가 실패하면 그 실패를 그대로 돌려준다`() =
        runTest {
            val failing =
                UpdatePerceivedExertionUseCase(
                    PerceivedExertionWriter { _, _ -> DomainResult.Failure(DomainError.Unavailable()) },
                )

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), failing(ResultFixtures.RUN_ID, 3))
        }

    @Test
    fun `범위 밖 값은 저장 port를 부르지 않는다`() =
        runTest {
            var calls = 0
            val counting =
                UpdatePerceivedExertionUseCase(
                    PerceivedExertionWriter { _, _ ->
                        calls++
                        DomainResult.Success(Unit)
                    },
                )

            counting(ResultFixtures.RUN_ID, 0)

            assertEquals(0, calls)
        }
}
