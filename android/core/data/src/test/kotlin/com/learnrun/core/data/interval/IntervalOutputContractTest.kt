package com.learnrun.core.data.interval

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toStartDto
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.fixtures.interval.IntervalSamples
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.UUID

/**
 * 007 T038. 007이 만든 `intervals`·`intervalSummary`(IntervalSamples, IntervalSummaryCalculator 결과)가
 * Room 저장과 001 계약 1.1.0 OpenAPI 직렬화에서 값·코드 그대로 오가는지 본다.
 * 코드 목록은 `specs/001-foundation/contracts/openapi.yaml`의 enum과 직접 비교한다.
 * Robolectric 4.17은 SDK 37을 지원하지 않아 sdk 36으로 돌린다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntervalOutputContractTest {
    private lateinit var db: LearnRunDatabase
    private val json = NetworkJson.json
    private val openApi by lazy { File(OPENAPI).readLines() }

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `인터벌 코드 목록이 001 OpenAPI enum과 같다`() {
        assertEquals(enumOf("Interval", "kind"), IntervalKind.entries.map { it.name })
        assertEquals(enumOf("Interval", "excludedReason"), IntervalExcludedReason.entries.map { it.name } + "null")
        assertEquals(enumOf("IntervalSummary", "variant"), IntervalVariant.entries.map { it.name })
        assertEquals(enumOf("IntervalSummary", "source"), IntervalSource.entries.map { it.name })
        assertEquals(enumOf("IntervalAdjustment", "reason"), IntervalAdjustmentReason.entries.map { it.name })
    }

    @Test
    fun `직렬화한 인터벌 JSON 키가 OpenAPI required와 같다`() {
        val tracking = trackingJson(adjusted())

        val summary = tracking["intervalSummary"]!!.jsonObject
        assertEquals(requiredOf("IntervalSummary").toSet(), summary.keys)
        assertEquals(
            requiredOf("IntervalAdjustment").toSet(),
            summary["adjustments"]!!
                .jsonArray
                .first()
                .jsonObject.keys,
        )
        tracking["intervals"]!!.jsonArray.forEach { assertEquals(requiredOf("Interval").toSet(), it.jsonObject.keys) }
    }

    @Test
    fun `완료·미완료·제외·심박 일부 기록이 Room과 OpenAPI를 그대로 오간다`() =
        runTest {
            samples().forEach { (name, record) ->
                assertEquals(name, record, roomRoundTrip(record))
                assertEquals(name, DomainResult.Success(record.asServerCopy()), wireRoundTrip(record))
            }
        }

    @Test
    fun `excludedReason 모든 코드가 같은 문자열로 나가고 그대로 돌아온다`() =
        runTest {
            val record = allExcludedReasons()
            val reasons = record.tracking.intervals!!.mapNotNull { it.excludedReason }
            assertEquals(IntervalExcludedReason.entries.toSet(), reasons.toSet())

            assertEquals(record, roomRoundTrip(record))
            assertEquals(DomainResult.Success(record.asServerCopy()), wireRoundTrip(record))
            val codes =
                trackingJson(record)["intervals"]!!
                    .jsonArray
                    .mapNotNull {
                        it.jsonObject["excludedReason"]
                            ?.jsonPrimitive
                            ?.takeIf { p -> p.isString }
                            ?.content
                    }
            assertEquals(reasons.map { it.name }, codes)
        }

    @Test
    fun `IntervalAdjustment 사유·페이스·순서가 그대로 오간다`() =
        runTest {
            val record = adjusted()

            assertEquals(record, roomRoundTrip(record))
            assertEquals(DomainResult.Success(record.asServerCopy()), wireRoundTrip(record))
            val adjustments = trackingJson(record)["intervalSummary"]!!.jsonObject["adjustments"]!!.jsonArray
            assertEquals(listOf("FATIGUE", "OVERLOAD"), adjustments.map { it.jsonObject["reason"]!!.jsonPrimitive.content })
        }

    private fun samples(): List<Pair<String, RunRecord>> =
        IntervalSamples.USERS.map { "completed ${it.name}" to IntervalSamples.completed(it) } +
            listOf(
                "unfinished" to IntervalSamples.unfinished(),
                "withExcluded" to IntervalSamples.withExcluded(),
                "heartRatePartial" to IntervalSamples.heartRatePartial(),
                "adjusted" to adjusted(),
            )

    // 빠른·회복 구간에 제외 사유를 하나씩 돌려 붙인다. 값 조합의 의미가 아니라 코드가 오가는지만 본다.
    private fun allExcludedReasons(): RunRecord {
        val record = IntervalSamples.completed()
        val reasons = IntervalExcludedReason.entries
        var next = 0
        val intervals =
            record.tracking.intervals!!.map { interval ->
                if ((interval.kind != IntervalKind.FAST && interval.kind != IntervalKind.RECOVERY) || next >= reasons.size) {
                    interval
                } else {
                    interval.copy(excluded = true, excludedReason = reasons[next++], inRangeTimeRatio = null)
                }
            }
        return record.copy(tracking = record.tracking.copy(intervals = intervals))
    }

    // 008 피로·과부하로 빠른 구간 목표를 늦춘 조정 2건(007 FR-027). IntervalSamples에는 조정 기록이 없어 여기서 붙인다.
    private fun adjusted(): RunRecord {
        val record = IntervalSamples.completed()
        val summary = record.tracking.intervalSummary!!
        val adjustments =
            listOf(
                IntervalAdjustment(
                    at = IntervalSamples.STARTED_AT.plusSeconds(600),
                    reason = IntervalAdjustmentReason.FATIGUE,
                    signalId = Id(UUID.fromString("00000000-0007-4000-8000-000000000001")),
                    segmentIndex = 5,
                    fromPace = IntervalSamples.FAST_PACE,
                    toPace = PaceRange(410.0, 440.0),
                ),
                IntervalAdjustment(
                    at = IntervalSamples.STARTED_AT.plusSeconds(840),
                    reason = IntervalAdjustmentReason.OVERLOAD,
                    signalId = Id(UUID.fromString("00000000-0007-4000-8001-000000000002")),
                    segmentIndex = 7,
                    fromPace = null,
                    toPace = null,
                ),
            )
        val intervals =
            record.tracking.intervals!!.map { interval ->
                if (interval.index == 5) {
                    interval.copy(adjusted = true, originalTargetPace = interval.targetPace, targetPace = PaceRange(410.0, 440.0))
                } else {
                    interval
                }
            }
        return record.copy(
            tracking =
                record.tracking.copy(
                    intervals = intervals,
                    intervalSummary =
                        summary.copy(
                            adjustmentCount = 2,
                            adjustments = adjustments,
                            finishSuggestedAt = Instant.parse("2026-10-19T22:20:00Z"),
                        ),
                ),
        )
    }

    private suspend fun roomRoundTrip(record: RunRecord): RunRecord {
        db.runDao().upsertAggregate(record.toAggregate())
        return db.runDao().getAggregate(record.id.toString())!!.toDomain()
    }

    private fun wireRoundTrip(record: RunRecord): DomainResult<RunRecord> =
        json.decodeFromString(RunDto.serializer(), json.encodeToString(RunDto.serializer(), record.toRunDto())).toDomain()

    private fun trackingJson(record: RunRecord): JsonObject =
        json
            .parseToJsonElement(json.encodeToString(RunDto.serializer(), record.toRunDto()))
            .jsonObject["tracking"]!!
            .jsonObject

    private fun RunRecord.toRunDto() =
        RunDto(
            id = id.value,
            userId = userId.value,
            contractVersion = NetworkJson.CONTRACT_VERSION,
            start = toStartDto(),
            tracking = tracking.toDto(),
            report = report?.toDto(),
            judgement = judgement.toDto(),
            sectionRevisions = SectionRevisionsDto(1, 1, 0, 0),
            revision = 1,
            updatedAt = Instant.parse("2026-10-19T23:00:00Z"),
        )

    // 서버 Run에는 동기화 상태·보충 묶음 적용 여부가 없어 복원하면 SYNCED·빈 집합이다.
    private fun RunRecord.asServerCopy() = copy(syncState = SyncState.SYNCED, supplementedGroups = emptySet())

    // openapi.yaml components.schemas의 [schema] 블록 줄들(4칸 들여쓴 이름부터 다음 4칸 이름 전까지).
    private fun schemaLines(schema: String): List<String> {
        val start = openApi.indexOfFirst { it == "    $schema:" }
        check(start >= 0) { "openapi.yaml에 $schema 스키마가 없다" }
        val rest = openApi.drop(start + 1)
        return rest.takeWhile { it.isBlank() || it.startsWith("      ") }
    }

    private fun requiredOf(schema: String): List<String> =
        schemaLines(schema)
            .first { it.trimStart().startsWith("required:") }
            .let(::bracketList)

    // `name: {..., enum: [...]}` 한 줄 형식과, 속성 아래 `enum: [...]` 줄 형식 둘 다 읽는다.
    private fun enumOf(
        schema: String,
        property: String,
    ): List<String> {
        val lines = schemaLines(schema)
        val at = lines.indexOfFirst { it.trimStart().startsWith("$property:") }
        check(at >= 0) { "$schema.$property 속성이 없다" }
        val line = lines[at]
        val enumLine =
            if ("enum:" in line) {
                line
            } else {
                lines.drop(at + 1).takeWhile { it.startsWith("          ") }.first { it.trimStart().startsWith("enum:") }
            }
        return bracketList(enumLine.substringAfter("enum:"))
    }

    private fun bracketList(text: String): List<String> =
        text
            .substringAfter("[")
            .substringBefore("]")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private companion object {
        const val OPENAPI = "../../../specs/001-foundation/contracts/openapi.yaml"
    }
}
