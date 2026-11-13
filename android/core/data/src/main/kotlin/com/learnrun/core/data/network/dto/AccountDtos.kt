@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class, LocalTimeSerializer::class)

package com.learnrun.core.data.network.dto

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.AuthProvider
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.UserStatus
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.model.consent.EffectiveConsent
import com.learnrun.core.domain.port.DataResetReceipt
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

// openapi.yaml 1.1.0 인증·계정·프로필·동의 DTO. 토큰이 든 DTO는 toString에 값을 남기지 않는다.

/** 001 계약 1.8.0 `GET /nicknames/availability`. reason은 TAKEN·INVALID이고 쓸 수 있으면 null이다. */
@Serializable
data class NicknameAvailabilityDto(
    val available: Boolean,
    val reason: String? = null,
)

@Serializable
data class AuthChallengeDto(
    val challengeId: UUID,
    val nonce: String,
    val expiresAt: Instant,
)

@Serializable
class GoogleSignInDto(
    val challengeId: UUID,
    val idToken: String,
    // 기존 계정 로그인이면 키째 뺀다(additionalProperties: false).
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val signup: SignupDto? = null,
) {
    override fun toString(): String = "GoogleSignInDto(challengeId=$challengeId, idToken=***, signup=$signup)"
}

@Serializable
class SignupDto(
    val nickname: String,
    val birthDate: LocalDate,
    val consents: List<SignupConsentDto>,
) {
    override fun toString(): String = "SignupDto(nickname=$nickname, birthDate=***, consents=$consents)"
}

@Serializable
data class SignupConsentDto(
    val kind: String,
    val textVersion: String,
    val agreed: Boolean,
)

@Serializable
data class TokenPairDto(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Long,
    val userId: UUID,
    // 1.1.0. 1.0.0 응답에는 없다.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val accountHint: String? = null,
    // 001 US7 마지막 기록 초기화 시각. 초기화한 적이 없거나 이전 서버면 없다.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val dataResetAt: Instant? = null,
) {
    override fun toString(): String =
        "TokenPairDto(accessToken=***, refreshToken=***, tokenType=$tokenType, expiresIn=$expiresIn, userId=$userId)"
}

@Serializable
class RefreshRequestDto(
    val refreshToken: String,
) {
    override fun toString(): String = "RefreshRequestDto(refreshToken=***)"
}

@Serializable
class DeletionChallengeDto(
    val confirmationToken: String,
    val expiresAt: Instant,
) {
    override fun toString(): String = "DeletionChallengeDto(confirmationToken=***, expiresAt=$expiresAt)"
}

@Serializable
data class DataResetReceiptDto(
    val resetAt: Instant,
)

@Serializable
data class DeletionReceiptDto(
    val deletionRequestedAt: Instant,
    val purgeAt: Instant,
)

/** openapi User. purgeAt·accountHint는 이 schema에 없어 다른 응답에서 채운다. */
@Serializable
data class UserDto(
    val id: UUID,
    val provider: String,
    val nickname: String,
    val createdAt: Instant,
    val deletionRequestedAt: Instant?,
    val status: String,
    // 001 US7 마지막 기록 초기화 시각(FR-036). 이전 서버 응답에는 없다.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val dataResetAt: Instant? = null,
    // 001 1.8.0(019 FR-019). 본인 프로필 사진 주소. 이전 서버 응답에는 없다.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val avatarUrl: String? = null,
)

@Serializable
data class ProfileFieldsDto(
    val nickname: String,
    val experience: String?,
    val continuousRunAnswerMinutes: Int?,
    val axis: String?,
    val targetDistanceMeters: Double?,
    val goal: GoalDto?,
    val weeklyFrequency: Int?,
    val currentWeightKg: Double?,
    val birthYear: Int?,
    val defaultRunMode: String,
    // 1.1.0부터 nullable.
    val defaultPhonePosition: String?,
    val notificationTime: LocalTime?,
    val notificationDays: List<Int>,
    val friendNotificationPublic: Boolean,
    // 1.2.0(014) 선택 필드. 1.1.0 서버 응답에는 없으므로 기본값을 둔다.
    val friendNotificationReceive: Boolean = true,
    val friendSharePromptedAt: Instant? = null,
    // 1.3.0 선택 필드. 이전 서버 응답에는 없으므로 null로 읽는다.
    val heightCm: Double? = null,
    val sex: String? = null,
    // 1.5.0(018) 선택 필드. 이전 서버 응답에는 없으므로 기본값(켜짐)으로 읽는다.
    val weeklyReportNotificationReceive: Boolean = true,
)

@Serializable
data class ProfileDto(
    val userId: UUID,
    val fields: ProfileFieldsDto,
    val watchConnected: Boolean,
    val revision: Long,
    val updatedAt: Instant,
)

/** `PUT /me/avatar` 응답(001 1.8.0). */
@Serializable
data class AvatarSavedDto(
    val avatarUrl: String,
)

@Serializable
data class ProfileViewDto(
    val user: UserDto,
    val profile: ProfileDto,
)

/** 생략은 유지, 명시한 null은 삭제라 필드를 JsonObject로 직접 만든다. */
@Serializable
data class ProfilePatchDto(
    val mutationId: UUID,
    val fields: JsonObject,
)

@Serializable
data class ConsentDocumentDto(
    val kind: String,
    val textVersion: String,
    val effectiveAt: Instant,
    val requiredForSignup: Boolean,
    val text: String,
)

@Serializable
data class ConsentRecordDto(
    val id: UUID,
    val kind: String,
    val textVersion: String,
    val agreedAt: Instant,
    val withdrawnAt: Instant?,
    val withdrawalObservedAt: Instant?,
    val serverReceivedAt: Instant,
)

@Serializable
data class ConsentCreateDto(
    val mutationId: UUID,
    val kind: String,
    val textVersion: String,
    // 1.1.0. 기기에서 동의한 시각. 서버가 서버 시각을 넘지 않는 범위에서 agreedAt으로 쓴다.
    val agreedObservedAt: Instant? = null,
)

@Serializable
data class ConsentWithdrawDto(
    val mutationId: UUID,
    val observedAt: Instant,
)

@Serializable
data class EffectiveConsentDto(
    val kind: String,
    val status: String,
    val consentId: UUID?,
)

@Serializable
data class ConsentViewDto(
    val records: List<ConsentRecordDto>,
    val effective: List<EffectiveConsentDto>,
)

@Serializable
data class ErrorDto(
    val error: ErrorBodyDto,
)

/** 서버 오류에는 token·건강 수치·개인정보가 없다. details는 code별 부가 정보다. */
@Serializable
data class ErrorBodyDto(
    val code: String,
    val message: String,
    val traceId: String,
    val details: JsonObject = JsonObject(emptyMap()),
)

/** 프로필 복원 결과. openapi Profile의 revision·updatedAt은 Room user_profiles에 둔다. */
data class RestoredProfile(
    val user: User,
    val profile: UserProfile,
    val revision: Long,
    val updatedAt: Instant,
)

data class RestoredConsents(
    val records: List<ConsentRecord>,
    val state: ConsentState,
)

// 도메인 ↔ DTO

fun TokenPairDto.toSession(): DomainResult<Session> =
    decodeWire {
        if (accountHint != null && !ACCOUNT_HINT.matches(accountHint)) fail(ValidationCodes.INVALID_FORMAT, "accountHint")
        Session(userId.toId(), accountHint)
    }

private val ACCOUNT_HINT = Regex("^[0-9a-f]{16}$")

fun SignupInput.toDto(): SignupDto =
    SignupDto(
        nickname,
        birthDate,
        consents.map {
            SignupConsentDto(it.kind.name, it.textVersion, it.agreed)
        },
    )

fun DeletionChallengeDto.toDomain(): DeletionChallenge = DeletionChallenge(confirmationToken, expiresAt)

fun DeletionReceiptDto.toDomain(): DeletionReceipt = DeletionReceipt(deletionRequestedAt, purgeAt)

fun DataResetReceiptDto.toDomain(): DataResetReceipt = DataResetReceipt(resetAt)

/** [accountHint]는 로그인 응답, [purgeAt]은 삭제 응답에서 받아 둔 값이다. */
fun UserDto.toDomain(
    accountHint: String?,
    purgeAt: Instant? = null,
): DomainResult<User> =
    decodeWire {
        user(this@toDomain, accountHint, purgeAt)
    }

internal fun WireScope.user(
    dto: UserDto,
    accountHint: String?,
    purgeAt: Instant?,
): User =
    valid(
        User(
            id = dto.id.toId(),
            provider = code<AuthProvider>(dto.provider, "provider"),
            nickname = dto.nickname,
            createdAt = dto.createdAt,
            deletionRequestedAt = dto.deletionRequestedAt,
            status = code<UserStatus>(dto.status, "status"),
            purgeAt = purgeAt,
            accountHint = accountHint,
            avatarUrl = dto.avatarUrl,
        ).validate(),
    )

fun ProfileViewDto.toDomain(
    accountHint: String?,
    currentYear: Int = LocalDate.now().year,
): DomainResult<RestoredProfile> =
    decodeWire {
        val user = nested("user") { user(this@toDomain.user, accountHint, purgeAt = null) }
        val fields = profile.fields
        val restored =
            nested("profile.fields") {
                UserProfile(
                    userId = profile.userId.toId(),
                    experience = codeOrNull<Experience>(fields.experience, "experience"),
                    continuousRunAnswerMinutes = fields.continuousRunAnswerMinutes,
                    axis = codeOrNull<Axis>(fields.axis, "axis"),
                    targetDistanceMeters = fields.targetDistanceMeters,
                    goal = goalOrNull(fields.goal, "goal"),
                    weeklyFrequency = fields.weeklyFrequency,
                    currentWeightKg = fields.currentWeightKg,
                    birthYear = fields.birthYear,
                    defaultRunMode = code<RunMode>(fields.defaultRunMode, "defaultRunMode"),
                    defaultPhonePosition = codeOrNull<PhonePosition>(fields.defaultPhonePosition, "defaultPhonePosition"),
                    notificationTime = fields.notificationTime,
                    notificationDays = fields.notificationDays.toSet(),
                    watchConnected = profile.watchConnected,
                    friendNotificationPublic = fields.friendNotificationPublic,
                    friendNotificationReceive = fields.friendNotificationReceive,
                    friendSharePromptedAt = fields.friendSharePromptedAt,
                    heightCm = fields.heightCm,
                    sex = codeOrNull<Sex>(fields.sex, "sex"),
                    weeklyReportNotificationReceive = fields.weeklyReportNotificationReceive,
                ).let { valid(it.validate(currentYear)) }
            }
        RestoredProfile(user, restored, profile.revision, profile.updatedAt)
    }

/** [ProfilePatch]에서 [Patch.Set]인 필드만 담는다. */
fun ProfilePatch.toPatchDto(mutationId: UUID): ProfilePatchDto {
    val fields = linkedMapOf<String, JsonElement>()

    fun <T> put(
        name: String,
        patch: Patch<T>,
        serializer: KSerializer<T>,
    ) {
        if (patch is Patch.Set) fields[name] = NetworkJson.json.encodeToJsonElement(serializer, patch.value)
    }

    put("nickname", nickname, String.serializer())
    put("experience", experience.map { it?.name }, String.serializer().nullable)
    put("continuousRunAnswerMinutes", continuousRunAnswerMinutes, Int.serializer().nullable)
    put("axis", axis.map { it?.name }, String.serializer().nullable)
    put("targetDistanceMeters", targetDistanceMeters, Double.serializer().nullable)
    put("goal", goal.map { it?.toDto() }, GoalDto.serializer().nullable)
    put("weeklyFrequency", weeklyFrequency, Int.serializer().nullable)
    put("currentWeightKg", currentWeightKg, Double.serializer().nullable)
    put("birthYear", birthYear, Int.serializer().nullable)
    put("defaultRunMode", defaultRunMode.map { it.name }, String.serializer())
    put("defaultPhonePosition", defaultPhonePosition.map { it?.name }, String.serializer().nullable)
    put("notificationTime", notificationTime, LocalTimeSerializer.nullable)
    put("notificationDays", notificationDays.map { it.toSortedSet() }, SetSerializer(Int.serializer()))
    put("friendNotificationPublic", friendNotificationPublic, Boolean.serializer())
    put("friendNotificationReceive", friendNotificationReceive, Boolean.serializer())
    put("friendSharePromptedAt", friendSharePromptedAt, InstantSerializer)
    put("heightCm", heightCm, Double.serializer().nullable)
    put("sex", sex.map { it?.name }, String.serializer().nullable)
    put("weeklyReportNotificationReceive", weeklyReportNotificationReceive, Boolean.serializer())
    // openapi에서는 ProfileFields로 보내지만 응답은 ProfileDto.watchConnected로 돌아온다.
    put("watchConnected", watchConnected, Boolean.serializer())
    return ProfilePatchDto(mutationId, JsonObject(fields))
}

private fun <T, R> Patch<T>.map(transform: (T) -> R): Patch<R> =
    when (this) {
        Patch.Keep -> Patch.Keep
        is Patch.Set -> Patch.Set(transform(value))
    }

fun ConsentRecordDto.toDomain(userId: Id): DomainResult<ConsentRecord> = decodeWire { consentRecord(this@toDomain, userId) }

internal fun WireScope.consentRecord(
    dto: ConsentRecordDto,
    userId: Id,
): ConsentRecord =
    valid(
        ConsentRecord(
            id = dto.id.toId(),
            userId = userId,
            kind = code<ConsentKind>(dto.kind, "kind"),
            textVersion = dto.textVersion,
            agreedAt = dto.agreedAt,
            withdrawnAt = dto.withdrawnAt,
            withdrawalObservedAt = dto.withdrawalObservedAt,
            serverReceivedAt = dto.serverReceivedAt,
        ).validate(),
    )

/** 서버가 계산한 효력을 그대로 쓴다. offline 철회 대기(awaitingSync)는 로컬 기록으로 다시 계산한다. */
fun ConsentViewDto.toDomain(userId: Id): DomainResult<RestoredConsents> =
    decodeWire {
        val restored = each("records", records) { consentRecord(it, userId) }
        val effective =
            each("effective", effective) { item ->
                val kind = code<ConsentKind>(item.kind, "kind")
                EffectiveConsent(kind, code<ConsentStatus>(item.status, "status"), item.consentId?.toId(), awaitingSync = false)
            }
        RestoredConsents(restored, ConsentState(effective.associateBy { it.kind }))
    }

/** 종류별 현재 문구 버전. [ConsentState.from]의 currentVersions로 쓴다. 모르는 종류는 건너뛴다. */
fun List<ConsentDocumentDto>.currentVersions(): Map<ConsentKind, String> =
    mapNotNull { doc -> ConsentKind.entries.firstOrNull { it.name == doc.kind }?.let { it to doc.textVersion } }.toMap()
