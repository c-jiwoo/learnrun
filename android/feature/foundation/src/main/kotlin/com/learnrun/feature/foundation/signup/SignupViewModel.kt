package com.learnrun.feature.foundation.signup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.NicknameAvailability
import com.learnrun.core.domain.port.NicknameChecker
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupConsent
import com.learnrun.core.domain.port.SignupInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId

enum class SignupStep {
    LOGIN,
    NICKNAME,
    BIRTH_DATE,
    CONSENT,
}

enum class NicknameError {
    LENGTH,

    /** 한글(완성형)·영문·숫자 밖의 글자가 남아 있다. 입력 중에 통과시킨 홑자모(ㄱ, ㅏ)가 여기에 걸린다. */
    CHARSET,

    /** 다른 사용자가 쓰고 있다(019 FR-002). */
    TAKEN,
}

enum class BirthDateError {
    INVALID,
    UNDER_AGE,
}

/** 화면에 이유와 재시도를 보여 줄 문제. */
enum class SignupProblem {
    OFFLINE,
    SERVER_UNAVAILABLE,
    NO_GOOGLE_ACCOUNT,
    DELETION_PENDING,

    // 가입 중에 동의 문구가 바뀌어 동의를 되돌렸다. 다시 체크해야 "동의하고 시작하기"가 풀린다.
    CONSENT_CHANGED,
    UNKNOWN,
}

enum class SignupResult {
    SIGNED_IN,
    SIGNED_UP,
}

data class SignupUiState(
    val step: SignupStep = SignupStep.LOGIN,
    val busy: Boolean = false,
    val nickname: String = "",
    val nicknameError: NicknameError? = null,
    // 입력을 멈춘 뒤 받은 중복 확인 결과(019 FR-003).
    val nicknameCheck: NicknameCheck? = null,
    // 허용하지 않는 글자를 쳐서 버렸을 때 잠깐 보이는 "한글·영문·숫자만" 안내.
    val nicknameCharsetHint: Boolean = false,
    val birthDate: String = "",
    val birthDateError: BirthDateError? = null,
    // 생년월일 단계에서 같이 받는 신체 정보(FR-005a). 모두 비워 둘 수 있다.
    val weightKg: String = "",
    val heightCm: String = "",
    val sex: Sex? = null,
    val bodyErrors: Set<BodyError> = emptySet(),
    val documents: List<ConsentDocument> = emptyList(),
    val aiFeedbackAgreed: Boolean = false,
    val trainingAgreed: Boolean = false,
    val showConsentRejected: Boolean = false,
    val problem: SignupProblem? = null,
    val finished: SignupResult? = null,
)

/**
 * 로그인 → 닉네임 → 생년월일 → 동의 → 가입(T096·T097). 생년월일은 만 14세 확인(FR-005)에만 쓰고 가입 요청에만 담는다.
 * 생년월일 단계에서 받은 체중·신장·성별(선택, FR-005a)은 가입을 마친 뒤 [bodyWriter]로 저장한다. 저장에 실패해도 가입은 끝난 것으로 본다.
 * 가입 중간 상태는 메모리에만 둔다. 앱이 종료되면 처음(로그인)부터, 닉네임은 빈 값으로 다시 시작하고(spec Edge Cases)
 * 서버에는 마지막 단계에서 한 번에 보내므로 반쯤 만든 계정이 남지 않는다.
 */
class SignupViewModel(
    private val auth: AuthRepository,
    private val credentials: GoogleCredentialRequester,
    private val consentDocuments: ConsentDocumentSource,
    private val clock: Clock = SystemClock,
    // 끝 인자는 신체 정보 저장이라 뒤따르는 람다로 넘길 수 있게 중복 확인을 앞에 둔다.
    nicknames: NicknameChecker = NicknameChecker { DomainResult.Success(NicknameAvailability.AVAILABLE) },
    private val bodyWriter: SignupBodyWriter = SignupBodyWriter { DomainResult.Success(Unit) },
) : ViewModel() {
    private val mutableState = MutableStateFlow(SignupUiState())
    val state: StateFlow<SignupUiState> = mutableState.asStateFlow()

    private val nicknameTracker =
        NicknameAvailabilityTracker(viewModelScope, nicknames) { check -> mutableState.update { it.copy(nicknameCheck = check) } }
    private var charsetHintJob: Job? = null

    // 문제가 난 동작. 재시도 버튼이 다시 부른다.
    private var lastAction: (() -> Unit)? = null

    // 로그인에서 409 SIGNUP_REQUIRED를 받은 credential. 서버가 challenge를 소모하지 않았으므로 가입 확정 때 다시 쓴다(019 FR-014).
    // 계정 선택 창을 두 번 띄우지 않으려는 것이다. 가입을 취소하거나 다시 로그인하면 버린다.
    private var signupCredential: GoogleCredential? = null

    fun signInWithGoogle() {
        launchAction(::signInWithGoogle) {
            signupCredential = null
            val credential = credential() ?: return@launchAction
            when (val result = auth.signIn(credential, signup = null)) {
                is DomainResult.Success -> {
                    mutableState.update { it.copy(finished = SignupResult.SIGNED_IN) }
                }

                is DomainResult.Failure -> {
                    val error = result.error
                    if (error is DomainError.Conflict && error.code == SIGNUP_REQUIRED) {
                        // 새 계정이면 이전 입력 없이 닉네임부터 받는다.
                        signupCredential = credential
                        mutableState.value = SignupUiState(step = SignupStep.NICKNAME)
                    } else {
                        fail(error)
                    }
                }
            }
        }
    }

    fun onNicknameChange(value: String) {
        mutableState.update { it.copy(nickname = value, nicknameError = liveNicknameError(value)) }
        nicknameTracker.onChange(value)
    }

    /** 닉네임 칸 필터가 허용하지 않는 글자를 버렸다. 안내를 잠깐 보여 준다(019 spec US1 시나리오 2). */
    fun onNicknameCharsRejected() {
        charsetHintJob?.cancel()
        mutableState.update { it.copy(nicknameCharsetHint = true) }
        charsetHintJob =
            viewModelScope.launch {
                delay(NicknameAvailabilityTracker.CHARSET_HINT_MS)
                mutableState.update { it.copy(nicknameCharsetHint = false) }
            }
    }

    /**
     * FR-002: 앞뒤 공백을 정리하고 NFC로 맞춘 뒤 2~12자, 한글·영문·숫자인지 본다. 그다음 서버에 중복을 물어 겹치면 넘어가지 않는다.
     * 확인하지 못하면(오프라인 등) 넘어가고, 마지막 가입 요청에서 서버가 다시 확인한다(409 NICKNAME_TAKEN).
     */
    fun submitNickname() {
        val normalized = User.normalizeNickname(state.value.nickname)
        User.nicknameViolation(normalized)?.toNicknameError()?.let { error ->
            mutableState.update { it.copy(nicknameError = error) }
            return
        }
        launchAction(::submitNickname) {
            when (nicknameTracker.confirm(normalized)) {
                NicknameAvailability.TAKEN -> {
                    mutableState.update { it.copy(nicknameError = NicknameError.TAKEN, nicknameCheck = NicknameCheck.TAKEN) }
                }

                NicknameAvailability.INVALID -> {
                    mutableState.update { it.copy(nicknameError = NicknameError.CHARSET) }
                }

                NicknameAvailability.AVAILABLE, null -> {
                    mutableState.update { it.copy(nickname = normalized, step = SignupStep.BIRTH_DATE) }
                }
            }
        }
    }

    /** 숫자 8자리(YYYYMMDD)만 받는다. 구분 기호는 지운다. */
    fun onBirthDateChange(value: String) =
        mutableState.update { it.copy(birthDate = value.filter(Char::isDigit).take(BIRTH_DATE_DIGITS), birthDateError = null) }

    /**
     * 만 14세 미만은 가입할 수 없다(FR-005). 최종 판단은 서버가 Asia/Seoul 날짜로 하고,
     * 여기서는 같은 기준으로 먼저 알려 동의까지 갔다가 거절되는 일을 줄인다. 생년월일은 가입 요청에만 담고 저장하지 않는다.
     */
    fun onWeightChange(value: String) =
        mutableState.update {
            it.copy(
                weightKg = bodyNumberText(value),
                bodyErrors =
                    it.bodyErrors - BodyError.WEIGHT,
            )
        }

    fun onHeightChange(value: String) =
        mutableState.update {
            it.copy(
                heightCm = bodyNumberText(value),
                bodyErrors =
                    it.bodyErrors - BodyError.HEIGHT,
            )
        }

    /** 같은 성별을 다시 누르면 고른 것을 푼다. */
    fun onSexChange(value: Sex) = mutableState.update { it.copy(sex = value.takeIf { sex -> sex != it.sex }) }

    fun submitBirthDate() {
        val birthDate = parseBirthDate(state.value.birthDate)
        val today = clock.now().atZone(AGE_ZONE).toLocalDate()
        val error =
            when {
                birthDate == null || birthDate.isAfter(today) -> BirthDateError.INVALID
                Period.between(birthDate, today).years < MIN_AGE -> BirthDateError.UNDER_AGE
                else -> null
            }
        val bodyErrors = state.value.bodyErrors()
        if (error != null || bodyErrors.isNotEmpty()) {
            mutableState.update { it.copy(birthDateError = error, bodyErrors = bodyErrors) }
            return
        }
        // 필수 동의 체크는 켠 채로 보여 준다. 끄면 "동의하고 시작하기"가 막힌다.
        mutableState.update { it.copy(step = SignupStep.CONSENT, aiFeedbackAgreed = true) }
        loadDocuments()
    }

    fun loadDocuments() {
        launchAction(::loadDocuments) {
            when (val result = consentDocuments.load()) {
                is DomainResult.Success -> mutableState.update { it.copy(documents = result.value) }
                is DomainResult.Failure -> fail(result.error)
            }
        }
    }

    /** 바뀐 동의 문구를 받아 보여 주고 체크가 꺼진 이유를 알린다. 받지 못하면 "다시 시도"가 이 일을 다시 한다. */
    private suspend fun loadChangedDocuments() {
        when (val result = consentDocuments.load()) {
            is DomainResult.Success -> {
                mutableState.update { it.copy(documents = result.value, problem = SignupProblem.CONSENT_CHANGED) }
            }

            is DomainResult.Failure -> {
                lastAction = ::retryChangedDocuments
                fail(result.error)
            }
        }
    }

    private fun retryChangedDocuments() = launchAction(::retryChangedDocuments) { loadChangedDocuments() }

    fun setAiFeedbackAgreed(agreed: Boolean) =
        mutableState.update {
            it.copy(aiFeedbackAgreed = agreed, problem = it.problem.takeUnless { p -> agreed && p == SignupProblem.CONSENT_CHANGED })
        }

    fun setTrainingAgreed(agreed: Boolean) = mutableState.update { it.copy(trainingAgreed = agreed) }

    /** AI 피드백 동의(필수) 없이는 서버에 보내지 않는다(FR-013, SC-009). */
    fun submitConsent() {
        val current = state.value
        if (!current.aiFeedbackAgreed) {
            mutableState.update { it.copy(showConsentRejected = true) }
            return
        }
        val birthDate = parseBirthDate(current.birthDate) ?: return mutableState.update { it.copy(step = SignupStep.BIRTH_DATE) }
        val aiVersion = versionOf(ConsentKind.AI_FEEDBACK)
        val trainingVersion = versionOf(ConsentKind.TRAINING)
        // 문구를 아직 못 받았으면 받는 것부터 다시 한다. 가입 요청에는 두 동의의 현재 버전이 다 있어야 한다(openapi Signup).
        if (aiVersion == null || trainingVersion == null) return loadDocuments()
        val input =
            SignupInput(
                nickname = current.nickname,
                birthDate = birthDate,
                consents =
                    listOf(
                        SignupConsent(ConsentKind.AI_FEEDBACK, aiVersion, agreed = true),
                        SignupConsent(ConsentKind.TRAINING, trainingVersion, current.trainingAgreed),
                    ),
            )
        launchAction(::submitConsent) {
            when (val result = signUp(input) ?: return@launchAction) {
                is DomainResult.Success -> {
                    signupCredential = null
                    // 신체 정보는 선택이라 저장에 실패해도 가입을 되돌리지 않는다.
                    current.body().takeUnless { it.isEmpty }?.let { bodyWriter.save(it) }
                    mutableState.update { it.copy(finished = SignupResult.SIGNED_UP) }
                }

                is DomainResult.Failure -> {
                    onSignupFailed(result.error)
                }
            }
        }
    }

    /**
     * 로그인에서 받은 credential로 가입을 확정한다. 그 challenge가 만료됐거나(10분) 서버가 받아 주지 않으면 그때만 계정 선택을 다시 띄운다.
     * 계정 선택을 닫았으면 null이다.
     */
    private suspend fun signUp(input: SignupInput): DomainResult<Session>? {
        val kept = signupCredential
        if (kept != null) {
            val result = auth.signIn(kept, input)
            if (!result.needsNewCredential()) return result
            signupCredential = null
        }
        val fresh = credential() ?: return null
        return auth.signIn(fresh, input)
    }

    // 보관한 challenge가 없거나 만료됐다(Validation REQUIRED challengeId), 또는 서버가 challenge를 거절했다(401).
    private fun DomainResult<*>.needsNewCredential(): Boolean {
        val error = (this as? DomainResult.Failure)?.error ?: return false
        return error == DomainError.Unauthenticated || (error is DomainError.Validation && error.field == CHALLENGE_FIELD)
    }

    /** "다시 동의": 동의 화면으로 돌아간다. */
    fun reconsent() = mutableState.update { it.copy(showConsentRejected = false) }

    /** "가입 취소": 입력한 값을 모두 버리고 로그인 화면으로 돌아간다. */
    fun cancelSignup() {
        lastAction = null
        signupCredential = null
        mutableState.value = SignupUiState()
    }

    fun back() {
        when (state.value.step) {
            SignupStep.LOGIN -> Unit
            SignupStep.NICKNAME -> cancelSignup()
            SignupStep.BIRTH_DATE -> mutableState.update { it.copy(step = SignupStep.NICKNAME, problem = null) }
            SignupStep.CONSENT -> mutableState.update { it.copy(step = SignupStep.BIRTH_DATE, problem = null) }
        }
    }

    fun retry() {
        lastAction?.invoke()
    }

    fun dismissProblem() = mutableState.update { it.copy(problem = null) }

    private suspend fun onSignupFailed(error: DomainError) {
        when {
            error is DomainError.ConsentRequired -> {
                mutableState.update { it.copy(showConsentRejected = true) }
            }

            error is DomainError.Validation && error.mentions("AGE", "BIRTH") -> {
                mutableState.update { it.copy(step = SignupStep.BIRTH_DATE, birthDateError = BirthDateError.UNDER_AGE) }
            }

            error is DomainError.Validation && error.mentions("NICKNAME") -> {
                val violation = User.nicknameViolation(state.value.nickname)
                mutableState.update {
                    it.copy(step = SignupStep.NICKNAME, nicknameError = violation?.toNicknameError() ?: NicknameError.LENGTH)
                }
            }

            // 닉네임 단계를 지난 뒤 다른 사람이 먼저 가입했다(019 FR-002).
            error is DomainError.Conflict && error.code == NICKNAME_TAKEN -> {
                mutableState.update {
                    it.copy(step = SignupStep.NICKNAME, nicknameError = NicknameError.TAKEN, nicknameCheck = NicknameCheck.TAKEN)
                }
            }

            // 가입 중에 동의 문구가 바뀌었으면 새 문구를 다시 받아 보여 준다(FR-015). 아직 가입 요청 작업 안이라 busy인 채로
            // loadDocuments()를 부르면 바로 끝나 옛 버전이 남으므로, 여기서 바로 받는다. 체크는 끄고 꺼진 이유를 알린다.
            error is DomainError.Conflict && error.code == CONSENT_VERSION_CHANGED -> {
                mutableState.update { it.copy(aiFeedbackAgreed = false, trainingAgreed = false) }
                loadChangedDocuments()
            }

            else -> {
                fail(error)
            }
        }
    }

    /** 계정 선택 결과. 닫았거나 실패했으면 상태를 정리하고 null이다. */
    private suspend fun credential(): GoogleCredential? =
        when (val result = credentials.request()) {
            is CredentialRequestResult.Obtained -> {
                result.credential
            }

            CredentialRequestResult.Cancelled -> {
                null
            }

            CredentialRequestResult.NoGoogleAccount -> {
                mutableState.update { it.copy(problem = SignupProblem.NO_GOOGLE_ACCOUNT) }
                null
            }

            is CredentialRequestResult.Failed -> {
                fail(result.error)
                null
            }
        }

    private fun fail(error: DomainError) = mutableState.update { it.copy(problem = problemOf(error)) }

    private fun launchAction(
        action: () -> Unit,
        block: suspend () -> Unit,
    ) {
        if (state.value.busy) return
        lastAction = action
        mutableState.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private fun versionOf(kind: ConsentKind): String? =
        state.value.documents
            .firstOrNull { it.kind == kind }
            ?.textVersion

    private fun DomainError.Validation.mentions(vararg words: String): Boolean =
        words.any { word -> code.contains(word, ignoreCase = true) || field?.contains(word, ignoreCase = true) == true }

    private fun problemOf(error: DomainError): SignupProblem =
        when {
            error == DomainError.Offline -> SignupProblem.OFFLINE

            error is DomainError.Unavailable -> SignupProblem.SERVER_UNAVAILABLE

            // 삭제 대기 계정은 403이다(openapi signInGoogle).
            error is DomainError.Conflict && isBlockedAccount(error.code) -> SignupProblem.DELETION_PENDING

            else -> SignupProblem.UNKNOWN
        }

    private fun isBlockedAccount(code: String): Boolean = code.contains("DELETION") || code == ACCOUNT_BLOCKED

    private fun parseBirthDate(digits: String): LocalDate? {
        if (digits.length != BIRTH_DATE_DIGITS) return null
        return try {
            LocalDate.of(digits.substring(0, 4).toInt(), digits.substring(4, 6).toInt(), digits.substring(6, 8).toInt())
        } catch (_: DateTimeException) {
            null
        }
    }

    private companion object {
        const val SIGNUP_REQUIRED = "SIGNUP_REQUIRED"
        const val CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED"
        const val NICKNAME_TAKEN = "NICKNAME_TAKEN"

        // core:data AuthRepositoryImpl.CHALLENGE_FIELD와 같은 값. 보관한 challenge가 없거나 만료됐다는 뜻이다.
        const val CHALLENGE_FIELD = "challengeId"
        const val ACCOUNT_BLOCKED = "ACCOUNT_BLOCKED"
        const val BIRTH_DATE_DIGITS = 8
        const val MIN_AGE = 14
        val AGE_ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }
}

private fun SignupUiState.bodyErrors(): Set<BodyError> =
    buildSet {
        if (parseBodyNumber(weightKg, WEIGHT_RANGE_KG) == BodyNumber.Invalid) add(BodyError.WEIGHT)
        if (parseBodyNumber(heightCm, HEIGHT_RANGE_CM) == BodyNumber.Invalid) add(BodyError.HEIGHT)
    }

private fun SignupUiState.body(): SignupBody =
    SignupBody(
        weightKg = (parseBodyNumber(weightKg, WEIGHT_RANGE_KG) as? BodyNumber.Value)?.value,
        heightCm = (parseBodyNumber(heightCm, HEIGHT_RANGE_CM) as? BodyNumber.Value)?.value,
        sex = sex,
    )
