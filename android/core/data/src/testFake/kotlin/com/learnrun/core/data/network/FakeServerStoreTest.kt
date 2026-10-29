package com.learnrun.core.data.network

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.SignupConsentDto
import com.learnrun.core.data.network.dto.SignupDto
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toMutationDto
import com.learnrun.core.data.onboarding.remote.FakeOnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.stage.remote.FakeStageApi
import com.learnrun.core.data.stage.remote.StageLadderBatchDto
import com.learnrun.core.data.stage.remote.StageRemoteFixtures
import com.learnrun.core.data.stage.remote.toCreateDto
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** S15P31E104-342: fake flavor 가짜 서버가 앱을 다시 켠 뒤에도 같은 상태로 답한다. */
class FakeServerStoreTest {
    @TempDir
    lateinit var dir: File

    private val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), ZoneId.of("Asia/Seoul"))

    private fun store() = FakeServerStore(dir)

    private fun patch(vararg fields: Pair<String, JsonElement>) = ProfilePatchDto(UUID.randomUUID(), JsonObject(mapOf(*fields)))

    @Test
    fun `저장한 기반 서버 상태를 다시 만든 서버가 그대로 돌려준다`() =
        runTest {
            val first = FakeFoundationApi(clock, store = store())
            assertFalse(first.restored)
            first.requireSignup()
            val signup = SignupDto("러너", LocalDate.of(1995, 3, 1), listOf(SignupConsentDto("AI_FEEDBACK", "v1", true)))
            val tokens = first.signInGoogle(GoogleSignInDto(UUID.randomUUID(), "id-token", signup)).body()!!
            first.patchProfile(
                patch(
                    "experience" to JsonPrimitive("PAST"),
                    "weeklyFrequency" to JsonPrimitive(2),
                    "defaultPhonePosition" to JsonPrimitive("HAND"),
                ),
            )
            val run = RunFixtures.fullIntervalRun(RunFixtures.runId(1))
            val start = run.toMutationDto(RunSection.START, UUID.randomUUID(), 0)
            assertEquals(
                "APPLIED",
                first
                    .syncRuns(RunBatchDto.of(listOf(start)))
                    .body()!!
                    .results
                    .single()
                    .status,
            )
            val sample = SampleRunGenerator.generate(SampleScenario.FIRST_VALID, 153, clock, Id(first.userId))
            first.syncFoundation(
                FoundationMutationDto(
                    UUID.randomUUID(),
                    0,
                    null,
                    emptyList(),
                    sample.measurements.map { it.toDto() },
                    emptyList(),
                    emptyList(),
                ),
            )

            val restarted = FakeFoundationApi(clock, store = store())

            assertTrue(restarted.restored)
            assertEquals(first.getProfile().body(), restarted.getProfile().body())
            assertEquals(first.getFoundation().body(), restarted.getFoundation().body())
            assertEquals(first.getConsents().body(), restarted.getConsents().body())
            assertEquals(
                listOf(run.id.value),
                restarted
                    .listRuns(null, null)
                    .body()!!
                    .items
                    .map { it.id },
            )
            // 같은 mutation 재전송은 다시 적용하지 않는다.
            assertEquals(
                "DUPLICATE",
                restarted
                    .syncRuns(RunBatchDto.of(listOf(start)))
                    .body()!!
                    .results
                    .single()
                    .status,
            )
            // 가입한 계정이라 signup 없이 로그인되고, 마지막 refresh token도 그대로 쓸 수 있다.
            assertEquals(200, restarted.refreshSession(RefreshRequestDto(tokens.refreshToken)).code())
            assertEquals(200, restarted.signInGoogle(GoogleSignInDto(UUID.randomUUID(), "id-token")).code())
        }

    @Test
    fun `다시 켠 뒤 프로필 일부를 바꿔도 나머지 필드가 남는다`() =
        runTest {
            val first = FakeFoundationApi(clock, store = store())
            first.patchProfile(
                patch(
                    "experience" to JsonPrimitive("PAST"),
                    "weeklyFrequency" to JsonPrimitive(2),
                    "defaultPhonePosition" to JsonPrimitive("HAND"),
                ),
            )

            val restarted = FakeFoundationApi(clock, store = store())
            val fields =
                restarted
                    .patchProfile(patch("defaultPhonePosition" to JsonPrimitive("POCKET")))
                    .body()!!
                    .profile.fields

            assertEquals("PAST", fields.experience)
            assertEquals(2, fields.weeklyFrequency)
            assertEquals("POCKET", fields.defaultPhonePosition)
            assertEquals(
                2,
                restarted
                    .getProfile()
                    .body()!!
                    .profile.revision,
            )
        }

    @Test
    fun `저장 파일이 없거나 읽을 수 없으면 빈 서버로 시작한다`() =
        runTest {
            assertFalse(FakeFoundationApi(clock, store = store()).restored)
            File(dir, "foundation.json").writeText("{ broken")

            val api = FakeFoundationApi(clock, store = store())

            assertFalse(api.restored)
            assertEquals(
                0,
                api
                    .getProfile()
                    .body()!!
                    .profile.revision,
            )
        }

    @Test
    fun `온보딩 진행 상태와 mutation 결과를 다시 켠 뒤에도 돌려준다`() =
        runTest {
            val first = FakeOnboardingApi(clock, store = store())
            val current = first.getOnboarding().body()!!
            val body = OnboardingProgressMutationDto(UUID.randomUUID(), 0, current.fields().copy(lastSavedStep = "EXPERIENCE"))
            val saved = first.putOnboarding(body).body()!!

            val restarted = FakeOnboardingApi(clock, store = store())

            assertEquals(saved, restarted.getOnboarding().body())
            assertEquals(saved, restarted.putOnboarding(body).body())
        }

    @Test
    fun `스테이지 사다리와 mutation 영수증을 다시 켠 뒤에도 돌려준다`() =
        runTest {
            val owner = StageRemoteFixtures.user
            val foundation = FakeFoundationApi(clock = clock, userId = owner.value)
            val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 83, clock, owner)
            foundation.syncFoundation(
                FoundationMutationDto(
                    UUID.randomUUID(),
                    0,
                    null,
                    emptyList(),
                    sample.measurements.map { it.toDto() },
                    sample.ladderReservations.map { it.toDto() },
                    emptyList(),
                ),
            )
            val batch = StageLadderBatchDto(UUID.randomUUID(), listOf(sample.stageLadders.single().toCreateDto()))
            val first = FakeStageApi({ owner }, { foundation }, clock, store())
            assertEquals(
                "APPLIED",
                first
                    .syncLadders(batch)
                    .body()!!
                    .results
                    .single()
                    .status,
            )

            val restarted = FakeStageApi({ owner }, { foundation }, clock, store())

            assertEquals(first.listLadders().body(), restarted.listLadders().body())
            assertEquals(
                "DUPLICATE",
                restarted
                    .syncLadders(batch)
                    .body()!!
                    .results
                    .single()
                    .status,
            )
        }

    @Test
    fun `reload는 바뀐 저장 파일로 메모리 상태를 바꾼다`() =
        runTest {
            val running = FakeFoundationApi(clock, store = store())
            running.patchProfile(patch("weeklyFrequency" to JsonPrimitive(2)))
            val backup = File(dir, "foundation.json").readText()
            running.patchProfile(patch("weeklyFrequency" to JsonPrimitive(4)))

            // 015 반영 모드 되돌리기처럼 파일만 이전 내용으로 바꾼다.
            File(dir, "foundation.json").writeText(backup)
            running.reload()

            assertEquals(
                2,
                running
                    .getProfile()
                    .body()!!
                    .profile.fields.weeklyFrequency,
            )
            assertEquals(
                1,
                running
                    .getProfile()
                    .body()!!
                    .profile.revision,
            )
        }
}
