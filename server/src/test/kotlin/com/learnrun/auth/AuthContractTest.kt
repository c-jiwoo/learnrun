package com.learnrun.auth

import com.learnrun.support.EmbeddedPostgresSpringTest
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** T083: 인증·계정·프로필 endpoint를 openapi.yaml 1.1.0과 대조한다. 요청·응답 본문은 call()이 모두 검사한다. */
class AuthContractTest : EmbeddedPostgresSpringTest() {
    @Test
    fun `POST auth challenges는 인증 없이 201과 nonce를 돌려준다`() {
        val result = call(post("$API/auth/challenges"))

        assertEquals(201, result.response.status)
        val body = json(result)
        assertTrue(body["nonce"].asText().length >= 32)
        assertTrue(Instant.parse(body["expiresAt"].asText()).isAfter(clock.instant()))
    }

    @Test
    fun `POST auth google은 가입 뒤 TokenPair와 accountHint를 돌려준다`() {
        val result = signIn("google-contract", signup())

        assertEquals(200, result.response.status)
        val pair = json(result)
        assertEquals("Bearer", pair["tokenType"].asText())
        assertEquals(900, pair["expiresIn"].asInt())
        assertTrue(Regex("^[0-9a-f]{16}$").matches(pair["accountHint"].asText()))
        assertNotEquals(pair["accessToken"].asText(), pair["refreshToken"].asText())
    }

    @Test
    fun `신규 계정이 signup 없이 로그인하면 409 SIGNUP_REQUIRED다`() {
        val result = signIn("google-new")

        assertEquals(409, result.response.status)
        assertEquals("SIGNUP_REQUIRED", errorCode(result))
    }

    @Test
    fun `GoogleSignIn에 모르는 필드가 있으면 400이다`() {
        val challenge = createChallenge()
        val body =
            mapOf(
                "challengeId" to challenge["challengeId"].asText(),
                "idToken" to "x",
                "extra" to true,
            )

        val result = call(post("$API/auth/google"), body, checkRequest = false)

        assertEquals(400, result.response.status)
        assertEquals("VALIDATION_FAILED", errorCode(result))
    }

    @Test
    fun `POST auth refresh는 새 TokenPair를 돌려준다`() {
        val pair = signedUp()

        val result = refresh(pair["refreshToken"].asText())

        assertEquals(200, result.response.status)
        assertEquals(pair["userId"].asText(), json(result)["userId"].asText())
        assertEquals(pair["accountHint"].asText(), json(result)["accountHint"].asText())
    }

    @Test
    fun `POST auth logout은 204이고 인증이 필요하다`() {
        val pair = signedUp()

        assertEquals(401, call(post("$API/auth/logout")).response.status)
        val result = call(post("$API/auth/logout"), accessToken = pair["accessToken"].asText())

        assertEquals(204, result.response.status)
        assertEquals("", result.response.contentAsString)
    }

    @Test
    fun `POST me deletion-challenges는 201과 확인 token을 돌려준다`() {
        val pair = signedUp()

        val result = call(post("$API/me/deletion-challenges"), accessToken = pair["accessToken"].asText())

        assertEquals(201, result.response.status)
        val body = json(result)
        assertTrue(body["confirmationToken"].asText().isNotBlank())
        assertEquals(clock.instant().plusSeconds(300), Instant.parse(body["expiresAt"].asText()))
    }

    @Test
    fun `DELETE me는 확인 token 헤더를 받아 202 DeletionReceipt를 돌려준다`() {
        val pair = signedUp()
        val access = pair["accessToken"].asText()
        val token = json(call(post("$API/me/deletion-challenges"), accessToken = access))["confirmationToken"].asText()

        val result = call(delete("$API/me").header("X-Deletion-Confirmation", token), accessToken = access)

        assertEquals(202, result.response.status)
        val receipt = json(result)
        assertEquals(clock.instant(), Instant.parse(receipt["deletionRequestedAt"].asText()))
        assertEquals(clock.instant().plus(java.time.Duration.ofDays(30)), Instant.parse(receipt["purgeAt"].asText()))
    }

    @Test
    fun `DELETE me에 확인 헤더가 없으면 400이다`() {
        val pair = signedUp()

        val result = call(delete("$API/me"), accessToken = pair["accessToken"].asText())

        assertEquals(400, result.response.status)
    }

    @Test
    fun `GET me profile은 첫 사용자의 defaultPhonePosition을 null로 돌려준다`() {
        val pair = signedUp()

        val result = call(get("$API/me/profile"), accessToken = pair["accessToken"].asText())

        assertEquals(200, result.response.status)
        val view = json(result)
        assertEquals(pair["userId"].asText(), view["user"]["id"].asText())
        assertEquals("ACTIVE", view["user"]["status"].asText())
        assertTrue(view["user"]["deletionRequestedAt"].isNull)
        val fields = view["profile"]["fields"]
        assertEquals("러너", fields["nickname"].asText())
        assertTrue(fields.has("defaultPhonePosition") && fields["defaultPhonePosition"].isNull)
        assertEquals("PHONE", fields["defaultRunMode"].asText())
        assertTrue(fields["autoPause"].asBoolean())
        assertEquals(0, view["profile"]["revision"].asLong())
    }

    @Test
    fun `PATCH me profile은 defaultPhonePosition null을 받아 값을 지운다`() {
        val access = signedUp()["accessToken"].asText()
        patchProfile(access, mapOf("defaultPhonePosition" to "ARMBAND"))

        val result = patchProfile(access, mapOf("defaultPhonePosition" to null))

        assertEquals(200, result.response.status)
        val profile = json(result)["profile"]
        assertTrue(profile["fields"]["defaultPhonePosition"].isNull)
        assertEquals(2, profile["revision"].asLong())
    }

    @Test
    fun `PATCH me profile은 생략한 필드를 유지하고 명시적 null만 지운다`() {
        val access = signedUp()["accessToken"].asText()
        patchProfile(
            access,
            mapOf(
                "currentWeightKg" to 70.5,
                "birthYear" to 1990,
                "notificationTime" to "07:30:00",
                "notificationDays" to listOf(1, 3),
            ),
        )

        val fields = json(patchProfile(access, mapOf("currentWeightKg" to null, "nickname" to "새이름")))["profile"]["fields"]

        assertTrue(fields["currentWeightKg"].isNull)
        assertEquals(1990, fields["birthYear"].asInt())
        assertEquals("07:30:00", fields["notificationTime"].asText())
        assertEquals(listOf(1, 3), fields["notificationDays"].map { it.asInt() })
        assertEquals("새이름", fields["nickname"].asText())
        val user = json(call(get("$API/me/profile"), accessToken = access))["user"]
        assertEquals("새이름", user["nickname"].asText())
    }

    @Test
    fun `PATCH me profile 같은 mutationId 재전송은 다시 적용하지 않는다`() {
        val access = signedUp()["accessToken"].asText()
        val mutationId = UUID.randomUUID()
        val first = json(patchProfile(access, mapOf("autoPause" to false), mutationId))

        val again = json(patchProfile(access, mapOf("autoPause" to false), mutationId))

        assertEquals(first["profile"]["revision"].asLong(), again["profile"]["revision"].asLong())
        assertEquals(1, again["profile"]["revision"].asLong())
    }

    @Test
    fun `온보딩 뒤 축·목표·빈도 직접 변경은 422 RESERVATION_REQUIRED다`() {
        val access = signedUp()["accessToken"].asText()
        val onboarding =
            mapOf(
                "experience" to "NEW",
                "axis" to "RECORD",
                "targetDistanceMeters" to 5000.0,
                "goal" to mapOf("axis" to "RECORD", "distanceMeters" to 5000.0),
                "weeklyFrequency" to 3,
            )
        assertEquals(200, patchProfile(access, onboarding).response.status)

        val result = patchProfile(access, mapOf("weeklyFrequency" to 4))

        assertEquals(422, result.response.status)
        assertEquals("RESERVATION_REQUIRED", errorCode(result))
        assertEquals(3, json(call(get("$API/me/profile"), accessToken = access))["profile"]["fields"]["weeklyFrequency"].asInt())
    }

    @Test
    fun `PATCH me profile에 null을 허용하지 않는 필드의 null은 400이다`() {
        val access = signedUp()["accessToken"].asText()

        val result = patchProfile(access, mapOf("autoPause" to null), checkRequest = false)

        assertEquals(400, result.response.status)
        assertEquals("VALIDATION_FAILED", errorCode(result))
    }

    private fun patchProfile(
        access: String,
        fields: Map<String, Any?>,
        mutationId: UUID = UUID.randomUUID(),
        checkRequest: Boolean = true,
    ) = call(
        patch("$API/me/profile"),
        mapOf("mutationId" to mutationId.toString(), "fields" to fields),
        accessToken = access,
        checkRequest = checkRequest,
    )
}
