package com.learnrun.core.fixtures

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T110. quickstart 4-1·4-2: 004·009·011이 같은 표본·같은 profile 값을 읽는다(FR-021, SC-005).
class SharedSampleConsistencyTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))

    private fun clock() = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), seoul)

    private fun generate() = SampleRunGenerator.generate(SampleScenario.MAINTENANCE, seed = 42, clock = clock(), owner = owner)

    private fun repositories(bundle: SampleBundle) = InMemoryRepositories(owner, clock(), SeededIdGenerator(7), bundle.consentVersions)

    @Test
    fun `MAINTENANCE seed 42를 두 번 만들면 id·수치·시각이 같다`() {
        val first = generate()
        val second = generate()

        assertEquals(first, second)
        assertEquals(first.generatedIds(), second.generatedIds())
        assertInstanceOf(DomainResult.Success::class.java, first.validate())
    }

    @Test
    fun `004·009·011이 읽는 거리·시간·평균 페이스·케이던스·통과 여부가 한 값이다`() =
        runTest {
            val bundle = generate()
            val expected = bundle.runs.single { it.kind == RunKind.MAINTENANCE }
            val repositories = repositories(bundle)
            assertInstanceOf(DomainResult.Success::class.java, bundle.seedInto(repositories.asSampleRepositories()))

            // 009 리포트는 run 하나, 011 기록 목록은 페이지, 004 판정은 저장된 판정 결과를 읽는다.
            val report = notNull(repositories.run.observe(expected.id).first())
            val history =
                repositories.run
                    .observePage(RunQuery())
                    .first()
                    .single { it.id == expected.id }
            val judged = notNull(repositories.run.records().singleOrNull { it.id == expected.id })

            val values = listOf(report, history, judged).map { RunReading.of(it) }
            assertEquals(1, values.toSet().size, "소비자마다 읽은 값이 다르다: $values")
            assertEquals(RunReading.of(expected), values.first())
            // 같은 표본을 다시 만들어 넣어도 같은 값을 읽는다.
            val again = repositories(generate()).also { generate().seedInto(it.asSampleRepositories()) }
            assertEquals(values.first(), RunReading.of(notNull(again.run.observe(expected.id).first())))
            assertEquals(JudgementStatus.PASSED, values.first().judgement)
        }

    @Test
    fun `축 DISTANCE·빈도 3은 스테이지 화면과 설정이 같은 observe 값으로 읽는다`() =
        runTest {
            val bundle = generate()
            val repositories = repositories(bundle)
            bundle.seedInto(repositories.asSampleRepositories())
            val saved =
                repositories.profile.patch(
                    ProfilePatch(axis = Patch.Set(Axis.DISTANCE), targetDistanceMeters = Patch.Set(null), weeklyFrequency = Patch.Set(3)),
                )
            assertInstanceOf(DomainResult.Success::class.java, saved)

            // 004 스테이지 화면과 설정 화면은 따로 구독해도 같은 ProfileRepository.observe()를 읽는다.
            val stageScreen = repositories.profile.observe().first()
            val settings = repositories.profile.observe().first()

            assertEquals(stageScreen, settings)
            assertEquals(Axis.DISTANCE, stageScreen.axis)
            assertEquals(3, stageScreen.weeklyFrequency)
            assertEquals(Axis.DISTANCE, settings.axis)
            assertEquals(3, settings.weeklyFrequency)
        }

    /** 소비자가 공통으로 읽는 값. 케이던스는 표본 평균 spm이다. */
    private data class RunReading(
        val distanceMeters: Double,
        val movingMs: Long,
        val elapsedMs: Long,
        val averagePaceSecPerKm: Double?,
        val averageCadenceSpm: Double?,
        val passed: Boolean?,
        val judgement: JudgementStatus,
    ) {
        companion object {
            fun of(run: RunRecord) =
                RunReading(
                    distanceMeters = run.tracking.distanceMeters,
                    movingMs = run.tracking.movingMs,
                    elapsedMs = run.tracking.elapsedMs,
                    averagePaceSecPerKm = run.tracking.averagePaceSecPerKm,
                    averageCadenceSpm =
                        run.tracking.cadenceSamples
                            .map { it.spm }
                            .takeIf { it.isNotEmpty() }
                            ?.average(),
                    passed = run.report?.passed,
                    judgement = run.judgement.status,
                )
        }
    }

    private fun <T : Any> notNull(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
