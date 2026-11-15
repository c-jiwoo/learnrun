@file:UseSerializers(UuidSerializer::class, InstantSerializer::class)

package com.learnrun.core.data.network

import com.learnrun.core.data.network.dto.AuthChallengeDto
import com.learnrun.core.data.network.dto.AvatarSavedDto
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentDocumentDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.ConsentViewDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.DataResetReceiptDto
import com.learnrun.core.data.network.dto.DeletionChallengeDto
import com.learnrun.core.data.network.dto.DeletionReceiptDto
import com.learnrun.core.data.network.dto.EffectiveConsentDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.JudgementDto
import com.learnrun.core.data.network.dto.NicknameAvailabilityDto
import com.learnrun.core.data.network.dto.ProfileDto
import com.learnrun.core.data.network.dto.ProfileFieldsDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.ReportDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunMutationDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.TokenPairDto
import com.learnrun.core.data.network.dto.TrackingDto
import com.learnrun.core.data.network.dto.UserDto
import com.learnrun.core.data.network.dto.UuidSerializer
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.User
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import retrofit2.Response
import java.net.SocketTimeoutException
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * 서버 없이 쓰는 [FoundationApi](fake flavor 전용). 실제 서버와 같은 DTO·상태 코드·오류 code를 돌려준다.
 * 운영 보장(Google 서명 검증, 다중 기기 병합 등)을 대신하지 않는다(android-interfaces.md Fake와 실제 서버의 경계).
 *
 * 재현할 수 있는 상황:
 * - revision 충돌: 영역·기반 상태 baseRevision이 서버 값과 다르면 run은 항목 CONFLICT, foundation은 409
 * - 401: [expireSession] 뒤 인증 endpoint는 [refreshSession]을 부를 때까지 401
 * - 429·503·timeout: [failNext]로 다음 호출 한 번을 실패시킨다
 * - 부분 성공: [rejectRuns]에 넣은 run의 mutation만 REJECTED(422)
 * - 동의 문구 버전 변경: [publishConsentDocument] 뒤 이전 버전 동의는 409 CONSENT_VERSION_CHANGED
 * - 로그인 응답 accountHint: [accountHint]
 * - run 변경분: 저장·[bumpRunRevision]마다 changeSeq를 올리고 GET /me/runs는 cursor 뒤 변경분을 changeSeq 순서로 준다
 *
 * [store]가 있으면 상태를 바꾸는 호출마다 계정·프로필·동의·기록·기반 상태와 mutation 결과를 파일에 저장하고, 만들 때 읽어 온다
 * (S15P31E104-342). 실패 주입·세션 만료 같은 시나리오 조작은 저장하지 않는다.
 */
class FakeFoundationApi(
    private val clock: Clock = SystemClock,
    val accountHint: String? = "0123456789abcdef",
    val userId: UUID = UUID.fromString("00000000-0000-4000-8000-000000000001"),
    private val store: FakeServerStore? = null,
) : FoundationApi {
    enum class Endpoint {
        CREATE_AUTH_CHALLENGE,
        SIGN_IN_GOOGLE,
        REFRESH_SESSION,
        LOGOUT,
        CREATE_DELETION_CHALLENGE,
        DELETE_ACCOUNT,
        CREATE_DATA_RESET_CHALLENGE,
        RESET_DATA,
        GET_PROFILE,
        PATCH_PROFILE,
        GET_CONSENT_DOCUMENTS,
        GET_NICKNAME_AVAILABILITY,
        PUT_AVATAR,
        DELETE_AVATAR,
        GET_AVATAR,
        GET_CONSENTS,
        RECORD_CONSENT,
        WITHDRAW_CONSENT,
        SYNC_RUNS,
        LIST_RUNS,
        GET_FOUNDATION,
        SYNC_FOUNDATION,
    }

    sealed interface Failure {
        data class Http(
            val code: Int,
            val errorCode: String,
            val retryAfter: Duration? = null,
        ) : Failure

        data object Timeout : Failure
    }

    private val lock = Any()
    private val failures = mutableMapOf<Endpoint, ArrayDeque<Failure>>()
    private var accountExists = true
    private var sessionExpired = false
    private var tokenSeq = 0
    private var currentRefreshToken: String? = null
    private val rejectedRunIds = mutableSetOf<UUID>()
    private val appliedMutations = mutableMapOf<UUID, BatchItemResultDto>()
    private val profileMutations = mutableSetOf<UUID>()
    private val consentResponses = mutableMapOf<UUID, ConsentRecordDto>()
    private val runs = linkedMapOf<UUID, RunDto>()
    private val runChangeSeqs = mutableMapOf<UUID, Long>()
    private var changeSeq = 0L
    private var deletionToken: String? = null
    private var resetToken: String? = null
    private var dataResetAt: Instant? = null

    private val documents =
        linkedMapOf(
            "AI_FEEDBACK" to ConsentDocumentDto("AI_FEEDBACK", "v1", Instant.EPOCH, requiredForSignup = true, text = "AI 피드백 동의 v1"),
            "TRAINING" to ConsentDocumentDto("TRAINING", "v1", Instant.EPOCH, requiredForSignup = false, text = "학습 데이터 동의 v1"),
        )
    private val consents = mutableListOf<ConsentRecordDto>()

    // 다른 계정이 쓰는 닉네임(소문자). 서버처럼 영문 대소문자를 무시하고 겹침을 본다. 데모에서 겹침을 바로 볼 수 있게 하나를 넣어 둔다.
    private val takenNicknames = mutableSetOf(TAKEN_DEMO_NICKNAME.lowercase())

    private var user = UserDto(userId, "GOOGLE", "러너", Instant.EPOCH, null, "ACTIVE")
    private var profile =
        ProfileDto(
            userId = userId,
            fields = defaultProfileFields("러너"),
            watchConnected = false,
            revision = 0,
            updatedAt = Instant.EPOCH,
        )
    private var foundation = FoundationStateDto(0, Instant.EPOCH, null)

    /** [store]에 저장된 상태로 시작했는지. 처음 실행이면 false다. */
    val restored: Boolean = store?.read(STORE_NAME, StoredState.serializer())?.also(::restore) != null

    // 시나리오 조작

    /** [endpoint]의 다음 호출 한 번을 [failure]로 실패시킨다. 여러 번 부르면 순서대로 쓴다. */
    fun failNext(
        endpoint: Endpoint,
        failure: Failure,
    ) = synchronized(lock) { failures.getOrPut(endpoint) { ArrayDeque() }.addLast(failure) }

    /** access token 만료. refresh 전까지 인증 endpoint는 401이다. */
    fun expireSession() = synchronized(lock) { sessionExpired = true }

    /** 신규 가입 흐름을 재현한다. signup 없이 로그인하면 409 SIGNUP_REQUIRED. */
    fun requireSignup() = synchronized(lock) { accountExists = false }

    /** 다른 계정이 [nicknames]를 쓰고 있는 상황. 가입·프로필 저장은 409 NICKNAME_TAKEN, 중복 확인은 TAKEN이다. */
    fun takeNicknames(vararg nicknames: String) = synchronized(lock) { nicknames.forEach { takenNicknames += it.lowercase() } }

    fun rejectRuns(vararg runIds: UUID) = synchronized(lock) { rejectedRunIds += runIds }

    /** 새 동의 문구 버전 발효. 이전 버전 동의는 RECONSENT_REQUIRED로 보인다. */
    fun publishConsentDocument(
        kind: String,
        textVersion: String,
        text: String = "$kind $textVersion",
    ) = synchronized(lock) {
        val previous = documents.getValue(kind)
        documents[kind] = previous.copy(textVersion = textVersion, effectiveAt = clock.now(), text = text)
    }

    /** 다른 기기에서 기록이 바뀐 상황. 영역 revision을 올려 다음 전송을 충돌시킨다. */
    fun bumpRunRevision(
        runId: UUID,
        section: RunSection,
    ) = synchronized(lock) {
        val run = runs.getValue(runId)
        saveRun(run.withSectionRevision(section, run.sectionRevision(section) + 1, clock.now()))
    }

    fun bumpFoundationRevision() =
        synchronized(lock) {
            foundation =
                foundation.copy(revision = foundation.revision + 1, updatedAt = clock.now())
        }

    fun storedRun(runId: UUID): RunDto? = synchronized(lock) { runs[runId] }

    // FoundationApi

    override suspend fun createAuthChallenge(): Response<AuthChallengeDto> =
        call(Endpoint.CREATE_AUTH_CHALLENGE, auth = false) {
            Response.success(201, AuthChallengeDto(UUID.randomUUID(), UUID.randomUUID().toString(), clock.now().plusSeconds(300)))
        }

    override suspend fun signInGoogle(body: GoogleSignInDto): Response<TokenPairDto> =
        call(Endpoint.SIGN_IN_GOOGLE, auth = false) {
            when {
                !accountExists && body.signup == null -> {
                    error(409, "SIGNUP_REQUIRED")
                }

                !accountExists -> {
                    val signup = requireNotNull(body.signup)
                    val ai = signup.consents.firstOrNull { it.kind == "AI_FEEDBACK" }
                    if (ai?.agreed != true) return@call error(422, "CONSENT_REQUIRED")
                    if (signup.nickname.lowercase() in takenNicknames) return@call error(409, "NICKNAME_TAKEN", field = "nickname")
                    accountExists = true
                    user = user.copy(nickname = signup.nickname, createdAt = clock.now())
                    profile = profile.copy(fields = profile.fields.copy(nickname = signup.nickname))
                    signup.consents.filter { it.agreed }.forEach { addConsent(it.kind, it.textVersion) }
                    Response.success(issueTokens())
                }

                user.status == "DELETION_PENDING" -> {
                    error(403, "ACCOUNT_DELETION_PENDING")
                }

                else -> {
                    Response.success(issueTokens())
                }
            }
        }

    override suspend fun refreshSession(body: RefreshRequestDto): Response<TokenPairDto> =
        call(Endpoint.REFRESH_SESSION, auth = false) {
            if (body.refreshToken != currentRefreshToken || user.status != "ACTIVE") {
                currentRefreshToken = null
                error(401, "REFRESH_REJECTED")
            } else {
                sessionExpired = false
                Response.success(issueTokens())
            }
        }

    override suspend fun logout(): Response<Unit> =
        call(Endpoint.LOGOUT) {
            currentRefreshToken = null
            Response.success(204, Unit)
        }

    override suspend fun createDeletionChallenge(): Response<DeletionChallengeDto> =
        call(Endpoint.CREATE_DELETION_CHALLENGE) {
            val token = UUID.randomUUID().toString()
            deletionToken = token
            Response.success(201, DeletionChallengeDto(token, clock.now().plusSeconds(300)))
        }

    override suspend fun deleteAccount(confirmationToken: String): Response<DeletionReceiptDto> =
        call(Endpoint.DELETE_ACCOUNT) {
            if (confirmationToken != deletionToken) return@call error(422, "DELETION_CONFIRMATION_INVALID")
            val now = clock.now()
            deletionToken = null
            currentRefreshToken = null
            user = user.copy(status = "DELETION_PENDING", deletionRequestedAt = now)
            Response.success(202, DeletionReceiptDto(now, now.plus(Duration.ofDays(30))))
        }

    override suspend fun createDataResetChallenge(): Response<DeletionChallengeDto> =
        call(Endpoint.CREATE_DATA_RESET_CHALLENGE) {
            val token = UUID.randomUUID().toString()
            resetToken = token
            Response.success(201, DeletionChallengeDto(token, clock.now().plusSeconds(300)))
        }

    /**
     * 서버 AccountResetService처럼 계정·닉네임·동의·프로필 사진·신체 정보는 남기고 기록·기반 상태·나머지 프로필 값을 지운다. 세션은 그대로다.
     * 같은 fake 서버 파일을 쓰는 온보딩·스테이지 fake도 [FakeServerStore.dataReset]으로 비운다.
     */
    override suspend fun resetData(confirmationToken: String): Response<DataResetReceiptDto> =
        resetFoundation(confirmationToken).also { if (it.isSuccessful) store?.dataReset() }

    private fun resetFoundation(confirmationToken: String): Response<DataResetReceiptDto> =
        call(Endpoint.RESET_DATA) {
            if (confirmationToken != resetToken) return@call error(422, "DATA_RESET_CONFIRMATION_INVALID")
            val now = clock.now()
            resetToken = null
            dataResetAt = now
            user = user.copy(dataResetAt = now)
            runs.clear()
            runChangeSeqs.clear()
            appliedMutations.clear()
            profileMutations.clear()
            // 가입 때만 받는 신체 정보와 현재 체중은 남긴다(FR-031). 프로필 사진은 user에 있어 그대로다.
            val kept = profile.fields
            val fields =
                defaultProfileFields(user.nickname).copy(
                    currentWeightKg = kept.currentWeightKg,
                    birthYear = kept.birthYear,
                    heightCm = kept.heightCm,
                    sex = kept.sex,
                )
            profile = profile.copy(fields = fields, watchConnected = false, revision = 0, updatedAt = now)
            foundation = FoundationStateDto(0, now, null)
            Response.success(DataResetReceiptDto(now))
        }

    override suspend fun getProfile(): Response<ProfileViewDto> =
        call(Endpoint.GET_PROFILE) { Response.success(ProfileViewDto(user, profile)) }

    override suspend fun patchProfile(body: ProfilePatchDto): Response<ProfileViewDto> =
        call(Endpoint.PATCH_PROFILE) {
            if (body.mutationId in profileMutations) return@call Response.success(ProfileViewDto(user, profile))
            if ("weeklyFrequency" in body.fields && foundation.stage != null) {
                return@call error(422, "RESERVATION_REQUIRED", field = "weeklyFrequency")
            }
            val nickname = body.fields["nickname"]?.jsonPrimitive?.content
            if (nickname != null && nickname.lowercase() in takenNicknames) {
                return@call error(409, "NICKNAME_TAKEN", field = "nickname")
            }
            val current = json.encodeToJsonElement(ProfileFieldsDto.serializer(), profile.fields).jsonObject
            // 서버처럼 watchConnected는 fields가 아니라 Profile에 반영한다.
            val watchConnected = body.fields[WATCH_CONNECTED]?.jsonPrimitive?.boolean ?: profile.watchConnected
            val merged = json.decodeFromJsonElement<ProfileFieldsDto>(JsonObject(current + (body.fields - WATCH_CONNECTED)))
            profileMutations += body.mutationId
            profile =
                profile.copy(fields = merged, watchConnected = watchConnected, revision = profile.revision + 1, updatedAt = clock.now())
            user = user.copy(nickname = merged.nickname)
            Response.success(ProfileViewDto(user, profile))
        }

    // 사진 바이트는 기기 저장소에 두지 않는다. 앱을 다시 켜면 주소만 남고 받기는 404라 이니셜로 보인다.
    private var avatarBytes: ByteArray? = null

    override suspend fun putAvatar(jpeg: RequestBody): Response<AvatarSavedDto> =
        call(Endpoint.PUT_AVATAR) {
            val bytes = Buffer().also { jpeg.writeTo(it) }.readByteArray()
            if (bytes.size > AVATAR_MAX_BYTES) return@call error(413, "AVATAR_TOO_LARGE")
            avatarBytes = bytes
            val url = "/api/v1/me/avatar?v=${bytes.contentHashCode().toUInt().toString(16)}"
            user = user.copy(avatarUrl = url)
            Response.success(AvatarSavedDto(url))
        }

    override suspend fun deleteAvatar(): Response<Unit> =
        call(Endpoint.DELETE_AVATAR) {
            avatarBytes = null
            user = user.copy(avatarUrl = null)
            Response.success(204, Unit)
        }

    override suspend fun getAvatar(url: String): Response<ResponseBody> =
        call(Endpoint.GET_AVATAR) {
            val bytes = avatarBytes?.takeIf { url == user.avatarUrl } ?: return@call error(404, "NOT_FOUND")
            Response.success(bytes.toResponseBody("image/jpeg".toMediaType()))
        }

    override suspend fun getConsentDocuments(): Response<List<ConsentDocumentDto>> =
        call(Endpoint.GET_CONSENT_DOCUMENTS, auth = false) { Response.success(documents.values.toList()) }

    override suspend fun getNicknameAvailability(nickname: String): Response<NicknameAvailabilityDto> =
        call(Endpoint.GET_NICKNAME_AVAILABILITY, auth = false) {
            val normalized = User.normalizeNickname(nickname)
            val body =
                when {
                    !User.NICKNAME_PATTERN.matches(normalized) -> NicknameAvailabilityDto(available = false, reason = "INVALID")
                    normalized.lowercase() in takenNicknames -> NicknameAvailabilityDto(available = false, reason = "TAKEN")
                    else -> NicknameAvailabilityDto(available = true)
                }
            Response.success(body)
        }

    override suspend fun getConsents(): Response<ConsentViewDto> = call(Endpoint.GET_CONSENTS) { Response.success(consentView()) }

    override suspend fun recordConsent(body: ConsentCreateDto): Response<ConsentRecordDto> =
        call(Endpoint.RECORD_CONSENT) {
            consentResponses[body.mutationId]?.let { return@call Response.success(201, it) }
            val document = documents[body.kind] ?: return@call error(400, "INVALID_CONSENT_KIND")
            if (document.textVersion != body.textVersion) return@call error(409, "CONSENT_VERSION_CHANGED")
            // 서버와 같이 같은 종류·버전의 활성 행이 있으면 새로 만들지 않고 그 행을 준다.
            val record =
                consents.firstOrNull { it.kind == body.kind && it.textVersion == body.textVersion && it.withdrawnAt == null }
                    ?: addConsent(body.kind, body.textVersion, agreedAt(body, document))
            consentResponses[body.mutationId] = record
            Response.success(201, record)
        }

    override suspend fun withdrawConsent(
        consentId: UUID,
        body: ConsentWithdrawDto,
    ): Response<ConsentRecordDto> =
        call(Endpoint.WITHDRAW_CONSENT) {
            val index = consents.indexOfFirst { it.id == consentId }
            if (index < 0) return@call error(404, "CONSENT_NOT_FOUND")
            val record = consents[index]
            // 재시도는 같은 결과다.
            if (record.withdrawnAt != null) return@call Response.success(record)
            // 효력 시각은 기기 시각과 서버 수신 시각 중 이른 쪽이고 동의 시각보다 앞서지 않는다(서버 ConsentService).
            val withdrawnAt = maxOf(minOf(body.observedAt, clock.now()), record.agreedAt)
            val withdrawn = record.copy(withdrawnAt = withdrawnAt, withdrawalObservedAt = body.observedAt)
            consents[index] = withdrawn
            Response.success(withdrawn)
        }

    override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> =
        call(Endpoint.SYNC_RUNS) {
            if (body.items.size > MAX_BATCH) return@call error(413, "PAYLOAD_TOO_LARGE")
            Response.success(BatchResultDto(body.items.map { applyRunMutation(it, body.contractVersion) }))
        }

    override suspend fun listRuns(
        cursor: String?,
        limit: Int?,
    ): Response<RunPageDto> =
        call(Endpoint.LIST_RUNS) {
            val from = cursor?.toLongOrNull() ?: 0
            if (cursor != null && cursor.toLongOrNull() == null) return@call error(410, "CURSOR_EXPIRED")
            val changed = runChangeSeqs.entries.filter { it.value > from }.sortedBy { it.value }
            val page = changed.take((limit ?: MAX_BATCH).coerceIn(1, MAX_BATCH))
            val next = page.lastOrNull()?.value ?: from
            Response.success(RunPageDto(page.map { runs.getValue(it.key) }, next.toString(), hasMore = page.size < changed.size))
        }

    override suspend fun getFoundation(): Response<FoundationStateDto> = call(Endpoint.GET_FOUNDATION) { Response.success(foundation) }

    override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> =
        call(Endpoint.SYNC_FOUNDATION) {
            if (body.baseRevision != foundation.revision) return@call error(409, "REVISION_CONFLICT")
            if (body.stage?.axis == "RECORD" && body.stage != foundation.stage) return@call error(422, "INVALID_TRANSITION")
            val existingIds = foundation.ladderReservations.map { it.id }.toSet()
            if (body.ladderReservations.any {
                    it.id !in existingIds && (
                        it.axis == "RECORD" || it.choice in setOf("EASIER", "KEEP") ||
                            it.status in setOf("RESERVED", "KEPT") || it.boundary == "NEXT_STAGE_RUN"
                    )
                }
            ) {
                return@call error(422, "INVALID_TRANSITION")
            }
            foundation =
                FoundationStateDto(
                    revision = foundation.revision + 1,
                    updatedAt = clock.now(),
                    // stage=null은 유지, 목록은 id 기준 upsert이고 누락된 행을 지우지 않는다.
                    stage = body.stage ?: foundation.stage,
                    goalChanges = upsert(foundation.goalChanges, body.goalChanges) { it.id },
                    measurements = upsert(foundation.measurements, body.measurements) { it.id },
                    ladderReservations = upsert(foundation.ladderReservations, body.ladderReservations) { it.id },
                    ladderHistory = upsert(foundation.ladderHistory, body.ladderHistory) { it.id },
                    journeys = upsert(foundation.journeys, body.journeys) { it.id },
                )
            Response.success(foundation)
        }

    // 내부

    private inline fun <T> call(
        endpoint: Endpoint,
        auth: Boolean = true,
        block: () -> Response<T>,
    ): Response<T> =
        synchronized(lock) {
            when (val failure = failures[endpoint]?.removeFirstOrNull()) {
                is Failure.Http -> return error(failure.code, failure.errorCode, failure.retryAfter)
                Failure.Timeout -> throw SocketTimeoutException("fake timeout: $endpoint")
                null -> Unit
            }
            if (auth && sessionExpired) return error(401, "UNAUTHENTICATED")
            if (auth && user.status != "ACTIVE") return error(403, "ACCOUNT_DELETION_PENDING")
            block().also { if (endpoint !in READS) persist() }
        }

    private fun persist() {
        store?.write(
            STORE_NAME,
            StoredState.serializer(),
            StoredState(
                accountExists = accountExists,
                tokenSeq = tokenSeq,
                currentRefreshToken = currentRefreshToken,
                deletionToken = deletionToken,
                dataResetAt = dataResetAt,
                user = user,
                profile = profile,
                foundation = foundation,
                documents = documents.values.toList(),
                consents = consents.toList(),
                consentResponses = consentResponses.toMap(),
                profileMutations = profileMutations.toSet(),
                runs = runs.values.toList(),
                runChangeSeqs = runChangeSeqs.toMap(),
                changeSeq = changeSeq,
                appliedMutations = appliedMutations.toMap(),
            ),
        )
    }

    /** [store] 파일을 다시 읽어 메모리 상태를 바꾼다. 015 반영 모드 되돌리기 뒤에 부른다. 파일이 없으면 그대로 둔다. */
    fun reload() = synchronized(lock) { store?.read(STORE_NAME, StoredState.serializer())?.let(::restore) }

    private fun restore(state: StoredState) {
        consents.clear()
        consentResponses.clear()
        profileMutations.clear()
        runs.clear()
        runChangeSeqs.clear()
        appliedMutations.clear()
        accountExists = state.accountExists
        tokenSeq = state.tokenSeq
        currentRefreshToken = state.currentRefreshToken
        deletionToken = state.deletionToken
        dataResetAt = state.dataResetAt
        user = state.user
        profile = state.profile
        foundation = state.foundation
        documents.clear()
        state.documents.forEach { documents[it.kind] = it }
        consents += state.consents
        consentResponses += state.consentResponses
        profileMutations += state.profileMutations
        state.runs.forEach { runs[it.id] = it }
        runChangeSeqs += state.runChangeSeqs
        changeSeq = state.changeSeq
        appliedMutations += state.appliedMutations
    }

    private fun issueTokens(): TokenPairDto {
        tokenSeq += 1
        val refresh = "fake-refresh-$tokenSeq"
        currentRefreshToken = refresh
        return TokenPairDto("fake-access-$tokenSeq", refresh, "Bearer", 900, userId, accountHint, dataResetAt)
    }

    private fun addConsent(
        kind: String,
        textVersion: String,
        agreedAt: Instant = clock.now(),
    ): ConsentRecordDto {
        val now = clock.now()
        val record = ConsentRecordDto(UUID.randomUUID(), kind, textVersion, agreedAt, null, null, now)
        consents += record
        return record
    }

    // 서버 ConsentService와 같다. 기기 시각은 서버 시각을 넘지 않고 문구 발효·이전 동의 시각보다 앞서지 않는다.
    private fun agreedAt(
        body: ConsentCreateDto,
        document: ConsentDocumentDto,
    ): Instant {
        val now = clock.now()
        val observed = body.agreedObservedAt ?: return now
        val previous = consents.filter { it.kind == body.kind }.maxOfOrNull { it.agreedAt }
        return listOfNotNull(minOf(observed, now), document.effectiveAt, previous).max()
    }

    private fun consentView(): ConsentViewDto {
        val effective =
            documents.values.map { doc ->
                // 서버·ConsentState와 같은 순서다. 시각이 같으면 id 문자열이 큰 행이 최신이다.
                val latest =
                    consents
                        .filter { it.kind == doc.kind }
                        .maxWithOrNull(compareBy({ it.agreedAt }, { it.serverReceivedAt }, { it.id.toString() }))
                val status =
                    when {
                        latest == null -> "NOT_GRANTED"
                        latest.withdrawnAt != null -> "WITHDRAWN"
                        latest.textVersion != doc.textVersion -> "RECONSENT_REQUIRED"
                        else -> "GRANTED"
                    }
                EffectiveConsentDto(doc.kind, status, latest?.id)
            }
        return ConsentViewDto(consents.toList(), effective)
    }

    private fun applyRunMutation(
        item: RunMutationDto,
        contractVersion: String,
    ): BatchItemResultDto {
        appliedMutations[item.mutationId]?.let { return it.copy(status = "DUPLICATE") }
        val now = clock.now()
        if (item.runId in rejectedRunIds) return rejected(item, now, 422, "RUN_VALIDATION_FAILED")
        val existing = runs[item.runId]
        val result =
            when (item.section) {
                RunSection.START -> {
                    if (existing != null) return conflict(item, existing, "START_ALREADY_EXISTS")
                    val start = json.decodeFromJsonElement<RunStartDto>(item.payload)
                    if (start.axis == "RECORD") return rejected(item, now, 422, "INVALID_TRANSITION")
                    val created =
                        RunDto(item.runId, userId, contractVersion, start, null, null, null, SectionRevisionsDto(1, 0, 0, 0), 1, now)
                    saveRun(created)
                    applied(item, created, RunSection.START)
                }

                else -> {
                    if (existing == null) return rejected(item, now, 404, "RUN_NOT_FOUND")
                    if (item.baseRevision != existing.sectionRevision(item.section)) return conflict(item, existing, "REVISION_CONFLICT")
                    val updated =
                        when (item.section) {
                            RunSection.TRACKING -> existing.copy(tracking = json.decodeFromJsonElement<TrackingDto>(item.payload))
                            RunSection.REPORT -> existing.copy(report = json.decodeFromJsonElement<ReportDto>(item.payload))
                            RunSection.JUDGEMENT -> existing.copy(judgement = json.decodeFromJsonElement<JudgementDto>(item.payload))
                            RunSection.START -> existing
                        }.copy(contractVersion = contractVersion)
                            .withSectionRevision(item.section, item.baseRevision + 1, now)
                    saveRun(updated)
                    applied(item, updated, item.section)
                }
            }
        appliedMutations[item.mutationId] = result
        return result
    }

    private fun saveRun(run: RunDto) {
        runs[run.id] = run
        runChangeSeqs[run.id] = ++changeSeq
    }

    private fun applied(
        item: RunMutationDto,
        run: RunDto,
        section: RunSection,
    ) = BatchItemResultDto(item.mutationId, item.runId, "APPLIED", run.revision, run.sectionRevision(section), run.updatedAt, null)

    private fun conflict(
        item: RunMutationDto,
        run: RunDto,
        code: String,
    ) = BatchItemResultDto(
        item.mutationId,
        item.runId,
        "CONFLICT",
        run.revision,
        run.sectionRevision(item.section),
        run.updatedAt,
        errorDto(code),
    )

    private fun rejected(
        item: RunMutationDto,
        now: Instant,
        status: Int,
        code: String,
    ) = BatchItemResultDto(item.mutationId, item.runId, "REJECTED", null, null, now, errorDto(code, status))

    private fun RunDto.sectionRevision(section: RunSection): Long =
        when (section) {
            RunSection.START -> sectionRevisions.start
            RunSection.TRACKING -> sectionRevisions.tracking
            RunSection.REPORT -> sectionRevisions.report
            RunSection.JUDGEMENT -> sectionRevisions.judgement
        }

    private fun RunDto.withSectionRevision(
        section: RunSection,
        value: Long,
        now: Instant,
    ): RunDto {
        val revisions =
            when (section) {
                RunSection.START -> sectionRevisions.copy(start = value)
                RunSection.TRACKING -> sectionRevisions.copy(tracking = value)
                RunSection.REPORT -> sectionRevisions.copy(report = value)
                RunSection.JUDGEMENT -> sectionRevisions.copy(judgement = value)
            }
        return copy(sectionRevisions = revisions, revision = revision + 1, updatedAt = now)
    }

    private fun <T, K> upsert(
        current: List<T>,
        incoming: List<T>,
        key: (T) -> K,
    ): List<T> {
        val merged = LinkedHashMap<K, T>()
        current.forEach { merged[key(it)] = it }
        incoming.forEach { merged[key(it)] = it }
        return merged.values.toList()
    }

    private fun errorDto(
        code: String,
        status: Int? = null,
    ) = ErrorDto(ErrorBodyDto(code, code.lowercase().replace('_', ' '), "fake-${UUID.randomUUID()}", statusDetails(status)))

    private fun statusDetails(status: Int?): JsonObject =
        if (status == null) JsonObject(emptyMap()) else JsonObject(mapOf("status" to JsonPrimitive(status)))

    private fun <T> error(
        code: Int,
        errorCode: String,
        retryAfter: Duration? = null,
        field: String? = null,
    ): Response<T> {
        val dto =
            errorDto(errorCode).let { dto ->
                if (field == null) dto else dto.copy(error = dto.error.copy(details = JsonObject(mapOf("field" to JsonPrimitive(field)))))
            }
        val body = json.encodeToString(ErrorDto.serializer(), dto).toResponseBody(JSON)
        val raw =
            okhttp3.Response
                .Builder()
                .code(code)
                .message(errorCode)
                .protocol(Protocol.HTTP_1_1)
                .request(Request.Builder().url("http://fake.learnrun/api/v1/").build())
                .apply { retryAfter?.let { header("Retry-After", it.seconds.toString()) } }
                .build()
        return Response.error(body, raw)
    }

    @Serializable
    private data class StoredState(
        val accountExists: Boolean,
        val tokenSeq: Int,
        val currentRefreshToken: String?,
        val deletionToken: String?,
        // 001 US7. 이전 빌드가 저장한 파일에는 없다.
        val dataResetAt: Instant? = null,
        val user: UserDto,
        val profile: ProfileDto,
        val foundation: FoundationStateDto,
        val documents: List<ConsentDocumentDto>,
        val consents: List<ConsentRecordDto>,
        val consentResponses: Map<UUID, ConsentRecordDto>,
        val profileMutations: Set<UUID>,
        val runs: List<RunDto>,
        val runChangeSeqs: Map<UUID, Long>,
        val changeSeq: Long,
        val appliedMutations: Map<UUID, BatchItemResultDto>,
    )

    companion object {
        /** fake 서버에서 다른 계정이 쓰고 있는 닉네임. 가입·프로필에서 겹침 안내를 바로 볼 수 있다. */
        const val TAKEN_DEMO_NICKNAME = "달리는러너"

        private const val STORE_NAME = FakeServerStore.FOUNDATION

        private fun defaultProfileFields(nickname: String) =
            ProfileFieldsDto(
                nickname = nickname,
                experience = null,
                continuousRunAnswerMinutes = null,
                axis = null,
                targetDistanceMeters = null,
                goal = null,
                weeklyFrequency = null,
                currentWeightKg = null,
                birthYear = null,
                defaultRunMode = "PHONE",
                defaultPhonePosition = null,
                notificationTime = null,
                notificationDays = emptyList(),
            )

        private const val AVATAR_MAX_BYTES = 512 * 1024

        private val READS =
            setOf(
                Endpoint.CREATE_AUTH_CHALLENGE,
                Endpoint.GET_PROFILE,
                Endpoint.GET_AVATAR,
                Endpoint.GET_CONSENT_DOCUMENTS,
                Endpoint.GET_CONSENTS,
                Endpoint.LIST_RUNS,
                Endpoint.GET_FOUNDATION,
            )
        private const val MAX_BATCH = 100
        private const val WATCH_CONNECTED = "watchConnected"
        private val JSON = "application/json".toMediaType()
        private val json = NetworkJson.json
    }
}
