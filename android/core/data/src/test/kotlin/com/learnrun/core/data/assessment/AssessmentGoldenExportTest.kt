package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.domain.stage.DefaultLadderRules
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

/**
 * T061 준비: golden 표본을 실제 003 저장 흐름에 넣어 outbox의 `foundation:sync` 본문을 `shared/assessment/golden-foundation-sync.json`으로 남긴다.
 * 서버 GoldenSyncAcceptanceTest가 이 파일을 그대로 sync해 받는지와 `GET /me/foundation` 값이 같은지 본다(quickstart 4-4·4-5).
 * 파일과 지금 출력이 다르면 실패한다. 표본·규칙을 바꿨으면 환경 변수 LEARNRUN_UPDATE_GOLDEN=true로 한 번 돌려 파일을 새로 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentGoldenExportTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(61)
    private val golden = File("../../../shared/assessment/golden-foundation-sync.json")
    private lateinit var account: TestAccount
    private lateinit var repository: AssessmentRepositoryImpl
    private val runs = mutableListOf<RunRecord>()

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking {
            account.db.userProfileDao().upsert(
                UserProfile.initial(account.userId).copy(weeklyFrequency = 3).toEntity(null, null),
            )
        }
        val outbox = OutboxWriter(ids)
        val stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(), ids)
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                clock,
                ids,
                stages,
                ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                DefaultLadderRules(),
                DefaultLadderReplacementRule(),
            )
    }

    @After
    fun tearDown() = account.close()

    private suspend fun insert(
        spec: AssessmentRunSpec,
        seed: Long,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.userProfileDao().upsert(
            UserProfile
                .initial(account.userId)
                .copy(
                    axis = spec.axis,
                    goal = spec.goal,
                    targetDistanceMeters = spec.targetDistanceMeters,
                    weeklyFrequency = 3,
                ).toEntity(null, null),
        )
        account.db.runDao().upsertAggregate(run.toAggregate())
        runs += run
        return run
    }

    @Test
    @Ignore("[1.6.0-보류] 1.5.0 RECORD 축 golden 표본 전제(004 T108에서 RECORD 예약 거절). 003 T119에서 새 golden 표본으로 다시 씀")
    fun `golden 표본의 foundation sync 본문이 공유 파일과 같다`() =
        runTest {
            // 1. 첫 유효 측정 전 무효 측정들. 예약을 만들지 않는다.
            AssessmentFixtures.US3_INVALID.forEachIndexed { index, sample ->
                assertTrue(repository.saveInvalid(insert(sample.spec, seed = 100L + index).id) is DomainResult.Success)
            }
            // 2. 첫 유효 측정(기록 줄이기, 예상 기록) → 기본으로 시작해 첫 StageState.
            val first = repository.saveValid(insert(AssessmentFixtures.RECORD_3KM.spec, seed = 200).id, perceivedExertion = 2).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.choose(first.id, LadderChoice.DEFAULT))
            // 3. 고르지 않은 재측정들. 새 제안마다 앞선 대기 제안이 취소된다. 목표 없는 측정(goal=null)도 들어 있다.
            AssessmentFixtures.US1
                .filter { it.expected.valid && it != AssessmentFixtures.RECORD_3KM }
                .forEachIndexed {
                    index,
                    sample,
                    ->
                    repository.saveValid(insert(sample.spec, seed = 300L + index).id, perceivedExertion = 3)
                }
            // 4. 재측정 새로 짜기(조금 쉽게) → RESERVED, 다음 재측정에서 지금 스테이지 유지 → KEPT와 앞선 RESERVED 취소.
            val reserve =
                repository
                    .saveValid(
                        insert(AssessmentFixtures.SHORT_STOP_10S.spec, seed = 400).id,
                        perceivedExertion = 4,
                    ).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.choose(reserve.id, LadderChoice.EASIER))
            val keep = repository.saveValid(insert(AssessmentFixtures.USER_12MIN.spec, seed = 401).id, perceivedExertion = 3).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.choose(keep.id, LadderChoice.KEEP))

            val exported = export()
            if (System.getenv("LEARNRUN_UPDATE_GOLDEN") == "true" || !golden.exists()) {
                golden.parentFile.mkdirs()
                golden.writeText(exported)
            }
            assertEquals(golden.readText().replace("\r\n", "\n"), exported)
        }

    private suspend fun export(): String {
        val mutations =
            account
                .outbox()
                .filter { it.kind == OutboxKind.FOUNDATION }
                .map { Json.parseToJsonElement(it.payload) }
        val root =
            JsonObject(
                mapOf(
                    "description" to
                        JsonPrimitive("003 golden 표본을 Android 저장 흐름에 넣어 만든 foundation:sync 본문. AssessmentGoldenExportTest가 만든다."),
                    "runs" to
                        JsonArray(
                            runs.map {
                                JsonObject(
                                    mapOf(
                                        "id" to JsonPrimitive(it.id.toString()),
                                        "startedAt" to JsonPrimitive(it.startedAt.toString()),
                                    ),
                                )
                            },
                        ),
                    "mutations" to JsonArray(mutations),
                ),
            )
        return PRETTY.encodeToString(JsonObject.serializer(), root) + "\n"
    }

    private companion object {
        val PRETTY =
            Json {
                prettyPrint = true
                prettyPrintIndent = "  "
            }
    }
}
