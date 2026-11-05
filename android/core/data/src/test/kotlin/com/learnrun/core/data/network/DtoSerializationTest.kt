package com.learnrun.core.data.network

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentViewDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunMutationDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.TokenPairDto
import com.learnrun.core.data.network.dto.TrackingDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toPatchDto
import com.learnrun.core.data.network.dto.toSession
import com.learnrun.core.data.network.dto.toStartDto
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class DtoSerializationTest {
    private val json = NetworkJson.json
    private val userId = RunFixtures.USER_ID

    @Test
    fun `Instant는 밀리초로 잘라 보내 Room에 저장한 값과 같게 한다`() {
        val micro = Instant.parse("2026-10-30T01:02:03.255480123Z")

        val encoded = json.encodeToJsonElement(InstantSerializer, micro).jsonPrimitive.content

        assertEquals("2026-10-30T01:02:03.255Z", encoded)
        assertEquals(Instant.ofEpochMilli(micro.toEpochMilli()), json.decodeFromString(InstantSerializer, "\"$encoded\""))
    }

    @Test
    fun `TokenPair 1_1_0 accountHint를 읽고 1_0_0 응답은 null로 읽는다`() {
        val v110 =
            """
            {"accessToken":"a","refreshToken":"r","tokenType":"Bearer","expiresIn":900,
             "userId":"11111111-1111-4111-8111-111111111111","accountHint":"0123456789abcdef"}
            """.trimIndent()
        val v100 =
            """
            {"accessToken":"a","refreshToken":"r","tokenType":"Bearer","expiresIn":900,
             "userId":"11111111-1111-4111-8111-111111111111"}
            """.trimIndent()

        val session = json.decodeFromString<TokenPairDto>(v110).toSession().getOrNull()!!
        assertEquals(userId, session.userId)
        assertEquals("0123456789abcdef", session.accountHint)
        assertNull(
            json
                .decodeFromString<TokenPairDto>(v100)
                .toSession()
                .getOrNull()!!
                .accountHint,
        )
    }

    @Test
    fun `토큰 DTO의 toString에 토큰 값이 나오지 않는다`() {
        val dto = TokenPairDto("secret-access", "secret-refresh", "Bearer", 900, UUID.randomUUID(), null)
        assertFalse(dto.toString().contains("secret"))
    }

    @Test
    fun `run 1_1_0 전체 값이 camelCase·UTC·소문자 UUID로 나가고 그대로 돌아온다`() {
        val record = RunFixtures.fullIntervalRun()
        val dto =
            RunDto(
                id = record.id.value,
                userId = record.userId.value,
                contractVersion = NetworkJson.CONTRACT_VERSION,
                start = record.toStartDto(),
                tracking = record.tracking.toDto(),
                report = record.report!!.toDto(),
                judgement = record.judgement.toDto(),
                sectionRevisions = SectionRevisionsDto(1, 3, 1, 1),
                revision = 6,
                updatedAt = Instant.parse("2026-10-19T10:00:00Z"),
            )

        val text = json.encodeToString(RunDto.serializer(), dto)
        val tree = json.parseToJsonElement(text).jsonObject

        assertEquals("2026-10-19T09:00:00.123Z", tree["start"]!!.jsonObject["startedAt"]!!.jsonPrimitive.content)
        assertEquals(record.id.toString(), tree["id"]!!.jsonPrimitive.content)
        val tracking = tree["tracking"]!!.jsonObject
        assertTrue("goalCompletedAt" in tracking && "trackingRuleVersion" in tracking && "intervalSummary" in tracking)
        assertEquals(
            "HEADWIND",
            tracking["segments"]!!
                .jsonArray[1]
                .jsonObject["kind"]!!
                .jsonPrimitive.content,
        )
        // 1.1.0을 쓰는 쪽은 deprecated 필드를 null로 보낸다.
        assertEquals(JsonNull, tree["start"]!!.jsonObject["checkIn"]!!.jsonObject["painArea"])
        assertEquals(JsonNull, tree["report"]!!.jsonObject["splitPaceVariationSecPerKm"])

        val back = json.decodeFromString(RunDto.serializer(), text).toDomain()
        // 서버 Run에는 보충 묶음 적용 여부가 없어 복원하면 빈 집합이다.
        assertEquals(DomainResult.Success(record.copy(syncState = SyncState.SYNCED, supplementedGroups = emptySet())), back)
    }

    @Test
    fun `RFC3339 offset 시각은 UTC Instant로 읽는다`() {
        val dto = json.decodeFromString<TrackingDto>(minimalTracking(endedAt = "\"2026-10-19T18:30:00+09:00\""))
        assertEquals(Instant.parse("2026-10-19T09:30:00Z"), dto.endedAt)
    }

    @Test
    fun `알 수 없는 선택 필드는 무시한다`() {
        val text = run100.replace("\"revision\":3", "\"revision\":3,\"futureField\":{\"x\":1}")
        assertTrue(json.decodeFromString<RunDto>(text).toDomain() is DomainResult.Success)
    }

    @Test
    fun `알 수 없는 enum은 원문을 보존하고 도메인으로 바꾸지 않는다`() {
        val text = run100.replace("\"trackingEndReason\":\"USER\"", "\"trackingEndReason\":\"BATTERY_DIED\"")

        val dto = json.decodeFromString<RunDto>(text)

        assertEquals("BATTERY_DIED", dto.tracking!!.trackingEndReason)
        val again = json.parseToJsonElement(json.encodeToString(RunDto.serializer(), dto)).jsonObject
        assertEquals("BATTERY_DIED", again["tracking"]!!.jsonObject["trackingEndReason"]!!.jsonPrimitive.content)
        assertEquals(DomainError.Validation(ValidationCodes.UNKNOWN_CODE, "tracking.trackingEndReason"), dto.toDomain().errorOrNull())
    }

    @Test
    fun `contractVersion 1_0_0 payload는 1_1_0 필드를 null·빈 목록으로 읽는다`() {
        val record = json.decodeFromString<RunDto>(run100).toDomain().getOrNull()!!

        assertNull(record.start.autoPause)
        assertTrue(record.tracking.segments.isEmpty())
        assertNull(record.tracking.completed)
        assertNull(record.tracking.goalCompletedAt)
        assertNull(record.tracking.cadenceValid)
        assertNull(record.tracking.trackingRuleVersion)
        assertNull(record.tracking.intervalSummary)
        assertNull(record.tracking.fatigueEvaluation)
        assertNull(record.report!!.splitPaceCv)
        assertNull(record.report!!.improvement)
        assertNull(record.report!!.gapSource)
        assertNull(record.report!!.elevationProfile)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `deprecated painArea와 splitPaceVariationSecPerKm를 읽는다`() {
        val record = json.decodeFromString<RunDto>(run100).toDomain().getOrNull()!!

        assertEquals("KNEE", record.checkIn!!.painArea)
        assertEquals(listOf("KNEE"), record.checkIn!!.painAreas)
        assertEquals(12.5, record.report!!.splitPaceVariationSecPerKm)
    }

    @Test
    fun `run batch는 contractVersion 1_1_0으로 보내고 autoPause를 담는다`() {
        val record = RunFixtures.fullIntervalRun()
        val start = record.toStartDto()
        val batch =
            RunBatchDto.of(
                listOf(
                    RunMutationDto(
                        mutationId = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"),
                        runId = record.id.value,
                        section = RunSection.START,
                        baseRevision = 0,
                        payload =
                            json.encodeToJsonElement(
                                start.let {
                                    com.learnrun.core.data.network.dto.RunStartDto
                                        .serializer()
                                },
                                start,
                            ),
                    ),
                ),
            )

        val tree = json.parseToJsonElement(json.encodeToString(RunBatchDto.serializer(), batch)).jsonObject

        assertEquals("1.1.0", tree["contractVersion"]!!.jsonPrimitive.content)
        val item = tree["items"]!!.jsonArray[0].jsonObject
        assertEquals("start", item["section"]!!.jsonPrimitive.content)
        assertEquals(
            true,
            item["payload"]!!
                .jsonObject["autoPause"]!!
                .jsonPrimitive.content
                .toBoolean(),
        )
    }

    @Test
    fun `autoPause가 없는 시작 조건은 키를 빼고 보낸다`() {
        val start = RunFixtures.freshAssessmentRun().toStartDto()
        val tree =
            json
                .encodeToJsonElement(
                    com.learnrun.core.data.network.dto.RunStartDto
                        .serializer(),
                    start,
                ).jsonObject
        assertFalse("autoPause" in tree)
        assertEquals(JsonNull, tree["checkIn"])
    }

    @Test
    fun `프로필 1_1_0 nullable defaultPhonePosition을 읽는다`() {
        val view = json.decodeFromString<ProfileViewDto>(profileView(defaultPhonePosition = "null"))
        val restored = view.toDomain(accountHint = "0123456789abcdef").getOrNull()!!

        assertNull(restored.profile.defaultPhonePosition)
        assertEquals("0123456789abcdef", restored.user.accountHint)
        assertEquals(setOf(1, 3, 5), restored.profile.notificationDays)
        assertEquals(4L, restored.revision)

        val armband = json.decodeFromString<ProfileViewDto>(profileView(defaultPhonePosition = "\"ARMBAND\"")).toDomain(null)
        assertEquals(PhonePosition.ARMBAND, armband.getOrNull()!!.profile.defaultPhonePosition)
    }

    @Test
    fun `프로필 patch는 생략한 필드를 빼고 명시한 null은 null로 보낸다`() {
        val patch =
            ProfilePatch(
                nickname = Patch.Set("달리미"),
                currentWeightKg = Patch.Set(null),
                defaultPhonePosition = Patch.Set(null),
                notificationDays = Patch.Set(setOf(2, 4)),
            )
        val dto = patch.toPatchDto(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000009"))
        val fields = json.encodeToJsonElement(dto).jsonObject["fields"]!!.jsonObject

        assertEquals(setOf("nickname", "currentWeightKg", "defaultPhonePosition", "notificationDays"), fields.keys)
        assertEquals(JsonNull, fields["currentWeightKg"])
        assertEquals(JsonPrimitive("달리미"), fields["nickname"])
        assertEquals(listOf(2, 4), fields["notificationDays"]!!.jsonArray.map { it.jsonPrimitive.int })
    }

    @Test
    fun `워치 연결 여부는 fields의 watchConnected로 보낸다`() {
        val dto = ProfilePatch(watchConnected = Patch.Set(true)).toPatchDto(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000013"))
        val fields = json.encodeToJsonElement(dto).jsonObject["fields"]!!.jsonObject

        assertEquals(setOf("watchConnected"), fields.keys)
        assertEquals(JsonPrimitive(true), fields["watchConnected"])
    }

    @Test
    fun `프로필 1_2_0 친구 필드가 없으면 받기 켜짐·질문 시각 null로 읽는다`() {
        val restored = json.decodeFromString<ProfileViewDto>(profileView(defaultPhonePosition = "null")).toDomain(null).getOrNull()!!

        assertEquals(true, restored.profile.friendNotificationReceive)
        assertNull(restored.profile.friendSharePromptedAt)
    }

    @Test
    fun `프로필 1_2_0 친구 필드를 읽고 patch로 보낸다`() {
        val withFriends =
            profileView(defaultPhonePosition = "null").replace(
                "\"friendNotificationPublic\":false}",
                "\"friendNotificationPublic\":true,\"friendNotificationReceive\":false," +
                    "\"friendSharePromptedAt\":\"2026-10-26T01:00:00+09:00\"}",
            )
        val restored = json.decodeFromString<ProfileViewDto>(withFriends).toDomain(null).getOrNull()!!

        assertEquals(false, restored.profile.friendNotificationReceive)
        assertEquals(Instant.parse("2026-10-25T16:00:00Z"), restored.profile.friendSharePromptedAt)

        val dto =
            ProfilePatch(
                friendNotificationReceive = Patch.Set(false),
                friendSharePromptedAt = Patch.Set(Instant.parse("2026-10-26T01:02:03Z")),
            ).toPatchDto(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000014"))
        val fields = json.encodeToJsonElement(dto).jsonObject["fields"]!!.jsonObject

        assertEquals(setOf("friendNotificationReceive", "friendSharePromptedAt"), fields.keys)
        assertEquals(JsonPrimitive(false), fields["friendNotificationReceive"])
        assertEquals(JsonPrimitive("2026-10-26T01:02:03Z"), fields["friendSharePromptedAt"])
    }

    @Test
    fun `프로필 1_3_0 신장·성별이 없으면 null로 읽는다`() {
        val restored = json.decodeFromString<ProfileViewDto>(profileView(defaultPhonePosition = "null")).toDomain(null).getOrNull()!!

        assertNull(restored.profile.heightCm)
        assertNull(restored.profile.sex)
    }

    @Test
    fun `프로필 1_3_0 신장·성별을 읽고 patch로 보낸다`() {
        val withBody =
            profileView(defaultPhonePosition = "null").replace(
                "\"friendNotificationPublic\":false}",
                "\"friendNotificationPublic\":false,\"heightCm\":172.5,\"sex\":\"UNSPECIFIED\"}",
            )
        val restored = json.decodeFromString<ProfileViewDto>(withBody).toDomain(null).getOrNull()!!

        assertEquals(172.5, restored.profile.heightCm)
        assertEquals(Sex.UNSPECIFIED, restored.profile.sex)

        val dto =
            ProfilePatch(heightCm = Patch.Set(180.3), sex = Patch.Set(Sex.FEMALE))
                .toPatchDto(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000015"))
        val fields = json.encodeToJsonElement(dto).jsonObject["fields"]!!.jsonObject

        assertEquals(setOf("heightCm", "sex"), fields.keys)
        assertEquals(JsonPrimitive(180.3), fields["heightCm"])
        assertEquals(JsonPrimitive("FEMALE"), fields["sex"])
    }

    @Test
    fun `프로필 1_5_0 주간 리포트 알림이 없으면 켜짐으로 읽고 patch로 보낸다`() {
        val older = json.decodeFromString<ProfileViewDto>(profileView(defaultPhonePosition = "null")).toDomain(null).getOrNull()!!
        assertEquals(true, older.profile.weeklyReportNotificationReceive)

        val withWeekly =
            profileView(defaultPhonePosition = "null").replace(
                "\"friendNotificationPublic\":false}",
                "\"friendNotificationPublic\":false,\"weeklyReportNotificationReceive\":false}",
            )
        val restored = json.decodeFromString<ProfileViewDto>(withWeekly).toDomain(null).getOrNull()!!
        assertEquals(false, restored.profile.weeklyReportNotificationReceive)

        val dto =
            ProfilePatch(weeklyReportNotificationReceive = Patch.Set(false))
                .toPatchDto(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000018"))
        val fields = json.encodeToJsonElement(dto).jsonObject["fields"]!!.jsonObject

        assertEquals(setOf("weeklyReportNotificationReceive"), fields.keys)
        assertEquals(JsonPrimitive(false), fields["weeklyReportNotificationReceive"])
    }

    @Test
    fun `신장·성별 Set(null)은 삭제라 null로 보낸다`() {
        val dto =
            ProfilePatch(heightCm = Patch.Set(null), sex = Patch.Set(null))
                .toPatchDto(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000016"))
        val fields = json.encodeToJsonElement(dto).jsonObject["fields"]!!.jsonObject

        assertEquals(JsonNull, fields["heightCm"])
        assertEquals(JsonNull, fields["sex"])
    }

    @Test
    fun `모르는 성별 코드와 범위 밖 신장은 프로필 복원을 거절한다`() {
        val unknownSex =
            profileView(defaultPhonePosition = "null").replace(
                "\"friendNotificationPublic\":false}",
                "\"friendNotificationPublic\":false,\"sex\":\"OTHER\"}",
            )
        val tooTall =
            profileView(defaultPhonePosition = "null").replace(
                "\"friendNotificationPublic\":false}",
                "\"friendNotificationPublic\":false,\"heightCm\":250.1}",
            )

        assertEquals(
            DomainError.Validation(ValidationCodes.UNKNOWN_CODE, "profile.fields.sex"),
            json.decodeFromString<ProfileViewDto>(unknownSex).toDomain(null).errorOrNull(),
        )
        assertEquals(
            DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "profile.fields.heightCm"),
            json.decodeFromString<ProfileViewDto>(tooTall).toDomain(null).errorOrNull(),
        )
    }

    @Test
    fun `기반 상태 1_1_0 challengeGoal null과 estimatedTargetTimeMs를 읽는다`() {
        val state = json.decodeFromString<FoundationStateDto>(foundation).toDomain(userId).getOrNull()!!

        assertNull(state.stage!!.challengeGoal)
        assertEquals(1_500_000L, state.measurements.single().estimatedTargetTimeMs)
        assertEquals(Goal(Axis.RECORD, distanceMeters = 5000.0), state.measurements.single().goal)
        val changes = state.goalChanges.associate { it.field to it.newValue }
        assertEquals(GoalChangeValue.AxisValue(Axis.DISTANCE), changes[com.learnrun.core.domain.model.GoalChangeField.AXIS])
        assertEquals(GoalChangeValue.WeeklyFrequency(4), changes[com.learnrun.core.domain.model.GoalChangeField.WEEKLY_FREQUENCY])
        assertEquals(9L, state.revision)
    }

    @Test
    fun `기반 상태 1_0_0 측정 결과는 estimatedTargetTimeMs를 null로 읽는다`() {
        val v100 = foundation.replace(",\"estimatedTargetTimeMs\":1500000", "")
        val state = json.decodeFromString<FoundationStateDto>(v100).toDomain(userId).getOrNull()!!
        assertNull(state.measurements.single().estimatedTargetTimeMs)
    }

    @Test
    fun `기반 상태를 다시 보내면 같은 JSON 모양이다`() {
        val dto = json.decodeFromString<FoundationStateDto>(foundation)
        val back = json.decodeFromString<FoundationStateDto>(json.encodeToString(FoundationStateDto.serializer(), dto))
        assertEquals(dto, back)
        val goalChange = json.encodeToJsonElement(FoundationStateDto.serializer(), dto).jsonObject["goalChanges"]!!.jsonArray[0]
        assertEquals(JsonPrimitive("RECORD"), goalChange.jsonObject["previousValue"])
    }

    @Test
    fun `동의 효력과 이력을 읽는다`() {
        val view = json.decodeFromString<ConsentViewDto>(consentView).toDomain(userId).getOrNull()!!
        assertEquals(ConsentStatus.RECONSENT_REQUIRED, view.state.of(ConsentKind.AI_FEEDBACK).status)
        assertEquals(ConsentStatus.NOT_GRANTED, view.state.of(ConsentKind.TRAINING).status)
        assertEquals(Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000001")), view.records.single().id)
    }

    @Test
    fun `동의 생성 1_1_0 agreedObservedAt을 UTC로 보내고 필드 없는 이전 outbox payload는 null로 읽는다`() {
        val mutationId = UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000001")
        val dto = ConsentCreateDto(mutationId, "AI_FEEDBACK", "v1", Instant.parse("2026-10-20T09:00:00+09:00"))

        val encoded = json.encodeToJsonElement(ConsentCreateDto.serializer(), dto).jsonObject

        assertEquals(JsonPrimitive("2026-10-20T00:00:00Z"), encoded["agreedObservedAt"])
        val legacy = json.decodeFromString<ConsentCreateDto>("""{"mutationId":"$mutationId","kind":"AI_FEEDBACK","textVersion":"v1"}""")
        assertNull(legacy.agreedObservedAt)
    }

    private fun minimalTracking(endedAt: String = "null") =
        """
        {"endedAt":$endedAt,"elapsedMs":0,"movingMs":0,"maxContinuousMovingMs":null,"durationGoalAchieved":null,
         "distanceMeters":0,"averagePaceSecPerKm":null,"routePoints":[],"splits":[],"gapSplits":[],"cadenceSamples":[],
         "stepCount":null,"pauses":[],"weather":[],"heartRateSamples":null,"fatigueSignals":[],"voiceLogs":[],
         "intervals":null,"trackingEndReason":null}
        """.trimIndent()

    private val run100 =
        """
        {"id":"aaaaaaaa-aaaa-4aaa-8aaa-000000000005","userId":"11111111-1111-4111-8111-111111111111","contractVersion":"1.0.0",
         "start":{"kind":"MAINTENANCE",
           "goalSnapshot":{"kind":"STAGE","goal":{"axis":"DISTANCE","distanceMeters":3000},"ladderId":"22222222-2222-4222-8222-222222222222",
             "stageNumber":2,"assessmentConfiguration":null,"safetyLimitMs":null},
           "mode":"PHONE","startedAt":"2026-10-19T09:00:00Z","axis":"DISTANCE","targetDistanceMeters":null,
           "ladderId":"22222222-2222-4222-8222-222222222222","currentStageNumber":2,"selectedStageNumber":2,
           "challengeStageNumber":null,"challengeGoal":null,"targetPace":{"fastSecPerKm":360,"slowSecPerKm":420},
           "zoneId":"Asia/Seoul","localDate":"2026-10-19","belongingWeek":"2026-10-19","weightKg":70.5,"weightSource":"PROFILE",
           "phonePosition":"POCKET",
           "checkIn":{"pain":true,"painArea":"KNEE","fatigue":2,"recordedAt":"2026-10-19T08:59:00Z"},
           "aiConsentId":null,"trainingConsentId":null},
         "tracking":{"endedAt":"2026-10-19T09:30:00Z","elapsedMs":1800000,"movingMs":1700000,"maxContinuousMovingMs":null,
           "durationGoalAchieved":null,"distanceMeters":3100.5,"averagePaceSecPerKm":548.3,
           "routePoints":[{"seq":0,"at":"2026-10-19T09:00:01Z","latitude":37.5,"longitude":127.0,"altitudeMeters":null,"accuracyMeters":5}],
           "splits":[{"index":0,"distanceMeters":1000,"movingMs":540000,"paceSecPerKm":540}],"gapSplits":[],
           "cadenceSamples":[],"stepCount":null,"pauses":[{"startedAt":"2026-10-19T09:10:00Z","endedAt":"2026-10-19T09:11:00Z","kind":"AUTO"}],
           "weather":[],"heartRateSamples":null,"fatigueSignals":[],"voiceLogs":[],"intervals":null,"trackingEndReason":"USER"},
         "report":{"perceivedExertion":3,"inRangeTimeRatio":0.7,"splitPaceVariationSecPerKm":12.5,"passed":true,"calories":null,
           "targetDistanceMeasurement":null,"recommendation":null,"ruleVersion":"009-0"},
         "judgement":{"status":"PASSED","finalizedAt":"2026-10-19T09:31:00Z","promotionApplied":false,"stageRunRecognized":true},
         "sectionRevisions":{"start":1,"tracking":2,"report":1,"judgement":1},"revision":3,"updatedAt":"2026-10-19T09:31:00Z"}
        """.trimIndent()

    private fun profileView(defaultPhonePosition: String) =
        """
        {"user":{"id":"11111111-1111-4111-8111-111111111111","provider":"GOOGLE","nickname":"달리미","createdAt":"2026-10-01T00:00:00Z",
           "deletionRequestedAt":null,"status":"ACTIVE"},
         "profile":{"userId":"11111111-1111-4111-8111-111111111111",
           "fields":{"nickname":"달리미","experience":"NEW","continuousRunAnswerMinutes":10,"axis":"RECORD","targetDistanceMeters":5000,
             "goal":{"axis":"RECORD","distanceMeters":5000},"weeklyFrequency":3,"currentWeightKg":null,"birthYear":1995,
             "defaultRunMode":"PHONE","defaultPhonePosition":$defaultPhonePosition,"autoPause":true,"notificationTime":"07:30:00",
             "notificationDays":[1,3,5],"friendNotificationPublic":false},
           "watchConnected":false,"revision":4,"updatedAt":"2026-10-19T00:00:00Z"}}
        """.trimIndent()

    private val foundation =
        """
        {"revision":9,"updatedAt":"2026-10-19T00:00:00Z",
         "stage":{"currentStageNumber":12,"reachedAt":"2026-10-12T00:00:00Z","axis":"RECORD",
           "maintenanceGoal":{"axis":"RECORD","distanceMeters":5000,"targetTimeMs":1500000},"challengeGoal":null,
           "targetPace":{"fastSecPerKm":290,"slowSecPerKm":310},"ladderId":"22222222-2222-4222-8222-222222222222",
           "firstStageNumber":1,"firstStageGoal":{"axis":"RECORD","distanceMeters":5000},
           "assessmentId":"eeeeeeee-eeee-4eee-8eee-000000000001","weeklyCompletedRuns":1,"belongingWeek":"2026-10-19"},
         "goalChanges":[
           {"id":"ffffffff-ffff-4fff-8fff-000000000001","field":"AXIS","previousValue":"RECORD","newValue":"DISTANCE",
            "changedAt":"2026-10-19T01:00:00Z","effectiveOn":"2026-10-26","zoneId":"Asia/Seoul","status":"PENDING","appliedAt":null,"cancelledAt":null},
           {"id":"ffffffff-ffff-4fff-8fff-000000000002","field":"WEEKLY_FREQUENCY","previousValue":3,"newValue":4,
            "changedAt":"2026-10-19T01:00:00Z","effectiveOn":"2026-10-26","zoneId":"Asia/Seoul","status":"PENDING","appliedAt":null,"cancelledAt":null}],
         "measurements":[
           {"id":"eeeeeeee-eeee-4eee-8eee-000000000001","runId":"aaaaaaaa-aaaa-4aaa-8aaa-000000000007","type":"FIRST","configuration":"COMFORTABLE",
            "sustainedMs":900000,"distanceMeters":3000,"comfortablePaceSecPerKm":300,"endReason":"SAFETY_LIMIT","perceivedExertion":3,
            "valid":true,"invalidReason":null,"measuredAt":"2026-10-01T00:30:00Z","axis":"RECORD",
            "goal":{"axis":"RECORD","distanceMeters":5000},"estimatedTargetTimeMs":1500000}],
         "ladderReservations":[],"ladderHistory":[]}
        """.trimIndent()

    private val consentView =
        """
        {"records":[{"id":"dddddddd-dddd-4ddd-8ddd-000000000001","kind":"AI_FEEDBACK","textVersion":"v1","agreedAt":"2026-10-01T00:00:00Z",
           "withdrawnAt":null,"withdrawalObservedAt":null,"serverReceivedAt":"2026-10-01T00:00:01Z"}],
         "effective":[{"kind":"AI_FEEDBACK","status":"RECONSENT_REQUIRED","consentId":"dddddddd-dddd-4ddd-8ddd-000000000001"},
           {"kind":"TRAINING","status":"NOT_GRANTED","consentId":null}]}
        """.trimIndent()
}
