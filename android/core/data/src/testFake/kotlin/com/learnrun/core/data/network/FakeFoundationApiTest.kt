package com.learnrun.core.data.network

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.network.dto.ConsentCreateDto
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
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.SocketTimeoutException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class FakeFoundationApiTest {
    @Test
    fun `새 RECORD 기록과 폐기된 예약 값은 거절하고 기반 상태를 바꾸지 않는다`() =
        runTest {
            val base = RunFixtures.fullRun()
            val run = base.copy(start = base.start.copy(axis = Axis.RECORD, targetDistanceMeters = 5000.0))
            val result =
                api
                    .syncRuns(
                        RunBatchDto.of(listOf(run.toMutationDto(RunSection.START, mutationId(), 0))),
                    ).body()!!
                    .results
                    .single()
            assertEquals("REJECTED", result.status)
            assertEquals("INVALID_TRANSITION", result.error!!.error.code)
            assertNull(api.storedRun(run.id.value))
            val sample =
                SampleRunGenerator.generate(
                    SampleScenario.FIRST_VALID,
                    42,
                    FixedClock(Instant.parse("2026-11-06T00:00:00Z"), ZoneOffset.UTC),
                    Id(api.userId),
                )
            val reservation = sample.ladderReservations.single().toDto()
            val invalid =
                listOf(
                    reservation.copy(choice = "EASIER"),
                    reservation.copy(choice = "KEEP"),
                    reservation.copy(status = "RESERVED"),
                    reservation.copy(status = "KEPT"),
                    reservation.copy(boundary = "NEXT_STAGE_RUN"),
                    reservation.copy(axis = "RECORD"),
                )
            for (row in invalid) {
                val response =
                    api.syncFoundation(
                        FoundationMutationDto(mutationId(), 0, null, emptyList(), emptyList(), listOf(row), emptyList()),
                    )
                assertEquals(422, response.code())
                assertEquals(0L, api.getFoundation().body()!!.revision)
            }
        }

    @Test
    fun `스테이지 전에는 주간 빈도를 바로 바꾸고 스테이지 뒤에는 주간 빈도만 잠근다`() =
        runTest {
            val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), ZoneId.of("Asia/Seoul"))
            val sample =
                SampleRunGenerator.generate(
                    SampleScenario.FIRST_VALID,
                    153,
                    clock,
                    Id(api.userId),
                )

            fun patch(vararg fields: Pair<String, JsonElement>) = ProfilePatchDto(UUID.randomUUID(), JsonObject(mapOf(*fields)))
            assertEquals(200, api.patchProfile(patch("weeklyFrequency" to JsonPrimitive(3))).code())
            val stage = requireNotNull(sample.stageState)
            api.syncFoundation(
                FoundationMutationDto(
                    UUID.randomUUID(),
                    0,
                    stage.toDto().let {
                        it.copy(
                            axis = "DISTANCE",
                            maintenanceGoal = it.maintenanceGoal.copy(axis = "DISTANCE"),
                            challengeGoal = it.challengeGoal?.copy(axis = "DISTANCE"),
                            firstStageGoal = it.firstStageGoal.copy(axis = "DISTANCE"),
                        )
                    },
                    emptyList(),
                    emptyList(),
                    emptyList(),
                    emptyList(),
                ),
            )
            val rejected = api.patchProfile(patch("weeklyFrequency" to JsonPrimitive(4)))
            assertEquals(422, rejected.code())
            assertEquals(
                3,
                api
                    .getProfile()
                    .body()!!
                    .profile.fields.weeklyFrequency,
            )
            assertEquals(200, api.patchProfile(patch("axis" to JsonPrimitive("DISTANCE"))).code())
            assertEquals(200, api.patchProfile(patch("goal" to JsonNull)).code())
        }

    private val api = FakeFoundationApi()

    private fun mutationId() = UUID.randomUUID()

    private fun distanceRun(n: Int) =
        RunFixtures.fullRun(RunFixtures.runId(n)).let {
            it.copy(
                start = it.start.copy(axis = Axis.DISTANCE, challengeGoal = it.start.challengeGoal?.copy(axis = Axis.DISTANCE)),
                goalSnapshot = it.goalSnapshot.copy(goal = it.goalSnapshot.goal?.copy(axis = Axis.DISTANCE)),
            )
        }

    @Test
    fun `로그인 응답에 accountHint를 담고 신규 계정은 signup을 요구한다`() =
        runTest {
            api.requireSignup()
            val challenge = api.createAuthChallenge().body()!!.challengeId

            assertEquals(409, api.signInGoogle(GoogleSignInDto(challenge, "id-token")).code())

            val signup = SignupDto("러너", LocalDate.of(2000, 1, 1), listOf(SignupConsentDto("AI_FEEDBACK", "v1", true)))
            val tokens = api.signInGoogle(GoogleSignInDto(challenge, "id-token", signup)).body()!!
            assertEquals("0123456789abcdef", tokens.accountHint)
        }

    @Test
    fun `세션이 만료되면 refresh 전까지 401이다`() =
        runTest {
            val tokens = api.signInGoogle(GoogleSignInDto(UUID.randomUUID(), "t")).body()!!
            api.expireSession()

            assertEquals(401, api.getProfile().code())
            assertEquals(200, api.refreshSession(RefreshRequestDto(tokens.refreshToken)).code())
            assertEquals(200, api.getProfile().code())
            // 이미 쓴 refresh token은 거절한다.
            assertEquals(401, api.refreshSession(RefreshRequestDto(tokens.refreshToken)).code())
        }

    @Test
    fun `429와 timeout을 한 번씩 재현한다`() =
        runTest {
            api.failNext(
                FakeFoundationApi.Endpoint.GET_FOUNDATION,
                FakeFoundationApi.Failure.Http(429, "RATE_LIMITED", Duration.ofSeconds(30)),
            )
            api.failNext(FakeFoundationApi.Endpoint.GET_FOUNDATION, FakeFoundationApi.Failure.Timeout)

            val limited = api.getFoundation()
            assertEquals(429, limited.code())
            assertEquals("30", limited.headers()["Retry-After"])
            assertThrows<SocketTimeoutException> { api.getFoundation() }
            assertEquals(200, api.getFoundation().code())
        }

    @Test
    fun `run 영역 revision 충돌·부분 성공·중복 전송을 항목별로 돌려준다`() =
        runTest {
            val first = distanceRun(1)
            val second = distanceRun(2)
            api.rejectRuns(second.id.value)
            val startFirst = first.toMutationDto(RunSection.START, mutationId(), 0)

            val result =
                api
                    .syncRuns(RunBatchDto.of(listOf(startFirst, second.toMutationDto(RunSection.START, mutationId(), 0))))
                    .body()!!
                    .results
            assertEquals(listOf("APPLIED", "REJECTED"), result.map { it.status })
            assertEquals("1.1.0", api.storedRun(first.id.value)!!.contractVersion)

            assertEquals(
                "DUPLICATE",
                api
                    .syncRuns(RunBatchDto.of(listOf(startFirst)))
                    .body()!!
                    .results
                    .single()
                    .status,
            )

            api.bumpRunRevision(first.id.value, RunSection.TRACKING)
            val stale = api.syncRuns(RunBatchDto.of(listOf(first.toMutationDto(RunSection.TRACKING, mutationId(), 0)))).body()!!
            assertEquals("CONFLICT", stale.results.single().status)
            assertEquals(1L, stale.results.single().sectionRevision)
            val fresh = api.syncRuns(RunBatchDto.of(listOf(first.toMutationDto(RunSection.TRACKING, mutationId(), 1)))).body()!!
            assertEquals("APPLIED", fresh.results.single().status)
        }

    @Test
    fun `기반 상태 baseRevision이 다르면 409다`() =
        runTest {
            api.bumpFoundationRevision()
            val mutation = FoundationMutationDto(mutationId(), 0, null, emptyList(), emptyList(), emptyList(), emptyList())

            assertEquals(409, api.syncFoundation(mutation).code())
            assertEquals(200, api.syncFoundation(mutation.copy(baseRevision = 1)).code())
        }

    @Test
    fun `1_1_0 agreedObservedAt은 서버 시각을 넘지 않는 범위에서 agreedAt이 된다`() =
        runTest {
            val now = Instant.parse("2026-10-20T00:00:00Z")
            val fake = FakeFoundationApi(clock = FixedClock(now, ZoneOffset.UTC))
            val observed = now.minusSeconds(600)

            val offline = fake.recordConsent(ConsentCreateDto(mutationId(), "AI_FEEDBACK", "v1", observed)).body()!!
            val ahead = fake.recordConsent(ConsentCreateDto(mutationId(), "TRAINING", "v1", now.plusSeconds(600))).body()!!
            val legacy =
                FakeFoundationApi(clock = FixedClock(now, ZoneOffset.UTC))
                    .recordConsent(ConsentCreateDto(mutationId(), "AI_FEEDBACK", "v1"))
                    .body()!!

            assertEquals(observed, offline.agreedAt)
            assertEquals(now, offline.serverReceivedAt)
            assertEquals(now, ahead.agreedAt)
            assertEquals(now, legacy.agreedAt)
        }

    @Test
    fun `동의 문구 버전이 바뀌면 이전 버전 동의는 409이고 효력은 재동의 필요다`() =
        runTest {
            assertEquals(201, api.recordConsent(ConsentCreateDto(mutationId(), "TRAINING", "v1")).code())
            api.publishConsentDocument("TRAINING", "v2")

            assertEquals(
                "v2",
                api
                    .getConsentDocuments()
                    .body()!!
                    .single { it.kind == "TRAINING" }
                    .textVersion,
            )
            assertEquals(409, api.recordConsent(ConsentCreateDto(mutationId(), "TRAINING", "v1")).code())
            assertEquals(
                "RECONSENT_REQUIRED",
                api
                    .getConsents()
                    .body()!!
                    .effective
                    .single { it.kind == "TRAINING" }
                    .status,
            )
        }

    @Test
    fun `프로필 patch는 생략한 필드를 유지하고 명시한 null로 지운다`() =
        runTest {
            val fields = JsonObject(mapOf("currentWeightKg" to JsonPrimitive(70.0), "defaultPhonePosition" to JsonPrimitive("HAND")))
            api.patchProfile(ProfilePatchDto(mutationId(), fields))

            val view = api.patchProfile(ProfilePatchDto(mutationId(), JsonObject(mapOf("currentWeightKg" to JsonNull)))).body()!!

            assertNull(view.profile.fields.currentWeightKg)
            assertEquals("HAND", view.profile.fields.defaultPhonePosition)
            assertEquals(2L, view.profile.revision)
        }

    @Test
    fun `기록 초기화는 목표·경험 값을 지우고 신체 정보·현재 체중·프로필 사진은 남긴다`() =
        runTest {
            val fields =
                JsonObject(
                    mapOf(
                        "experience" to JsonPrimitive("NEW"),
                        "weeklyFrequency" to JsonPrimitive(3),
                        "currentWeightKg" to JsonPrimitive(61.5),
                        "birthYear" to JsonPrimitive(1995),
                        "heightCm" to JsonPrimitive(172.5),
                        "sex" to JsonPrimitive("FEMALE"),
                    ),
                )
            api.patchProfile(ProfilePatchDto(mutationId(), fields))
            val avatarUrl = api.putAvatar(byteArrayOf(1, 2, 3).toRequestBody()).body()!!.avatarUrl
            val token = api.createDataResetChallenge().body()!!.confirmationToken

            assertEquals(200, api.resetData(token).code())

            val view = api.getProfile().body()!!
            assertNull(view.profile.fields.experience)
            assertNull(view.profile.fields.weeklyFrequency)
            assertEquals(61.5, view.profile.fields.currentWeightKg)
            assertEquals(1995, view.profile.fields.birthYear)
            assertEquals(172.5, view.profile.fields.heightCm)
            assertEquals("FEMALE", view.profile.fields.sex)
            assertEquals(avatarUrl, view.user.avatarUrl)
            assertEquals(200, api.getAvatar(avatarUrl).code())
        }
}
