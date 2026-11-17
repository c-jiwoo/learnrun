package com.learnrun.feature.foundation.signup

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.NicknameAvailability
import com.learnrun.core.domain.port.NicknameChecker
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupConsent
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.UnsyncedPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// T087과 같은 검증을 기기 없이 ViewModel로 확인한다.
@OptIn(ExperimentalCoroutinesApi::class)
class SignupViewModelTest {
    private val auth = FakeAuth()
    private val credentials = FakeCredentials()
    private val documents = FakeDocuments()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // 생년월일 검증을 확인하려고 기본 테스트는 생년월일 단계를 켠다. 지금 화면 흐름(단계 건너뜀)은 따로 확인한다.
    private fun viewModel() = SignupViewModel(auth, credentials, documents, FIXED_CLOCK)

    private fun SignupViewModel.toConsentStep(nickname: String = "러너01") {
        signInWithGoogle()
        onNicknameChange(nickname)
        submitNickname()
        onBirthDateChange("19950301")
        submitBirthDate()
    }

    @Test
    fun `기존 계정은 가입 단계 없이 로그인으로 끝난다`() {
        auth.signupRequired = false
        val vm = viewModel()

        vm.signInWithGoogle()

        assertEquals(SignupResult.SIGNED_IN, vm.state.value.finished)
        assertEquals(listOf<SignupInput?>(null), auth.signIns)
    }

    @Test
    fun `닉네임은 정리한 뒤 2~12자만 받는다`() {
        val vm = viewModel()
        vm.signInWithGoogle()
        assertEquals(SignupStep.NICKNAME, vm.state.value.step)

        vm.onNicknameChange(" 가 ")
        vm.submitNickname()
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)
        assertEquals(SignupStep.NICKNAME, vm.state.value.step)

        vm.onNicknameChange("가".repeat(13))
        vm.submitNickname()
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)

        // 길이를 벗어난 값은 입력하는 동안 바로 오류다(S15P31E104-681).
        vm.onNicknameChange("러")
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)

        // 길이가 맞으면 고치는 동안 오류를 지운다. 가운데 공백은 허용하지 않는 글자다(019 FR-002).
        vm.onNicknameChange("  러너   01 ")
        assertNull(vm.state.value.nicknameError)
        vm.submitNickname()
        assertEquals(NicknameError.CHARSET, vm.state.value.nicknameError)

        // 입력 중에 통과시킨 홑자모는 저장 전에 막는다.
        vm.onNicknameChange("러ㄴ")
        vm.submitNickname()
        assertEquals(NicknameError.CHARSET, vm.state.value.nicknameError)

        vm.onNicknameChange("  러너01 ")
        vm.submitNickname()
        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)
        assertEquals("러너01", vm.state.value.nickname)
    }

    @Test
    fun `다른 사람이 쓰는 닉네임이면 넘어가지 않고, 확인하지 못하면 넘어간다`() {
        var answer: DomainResult<NicknameAvailability> = DomainResult.Success(NicknameAvailability.TAKEN)
        val vm = SignupViewModel(auth, credentials, documents, FIXED_CLOCK, nicknames = NicknameChecker { answer })
        vm.signInWithGoogle()

        vm.onNicknameChange("러너01")
        vm.submitNickname()
        assertEquals(NicknameError.TAKEN, vm.state.value.nicknameError)
        assertEquals(SignupStep.NICKNAME, vm.state.value.step)

        answer = DomainResult.Failure(DomainError.Offline)
        vm.submitNickname()
        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)
    }

    @Test
    fun `가입 요청이 409 NICKNAME_TAKEN이면 닉네임 단계로 돌아간다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Conflict("NICKNAME_TAKEN")

        vm.submitConsent()

        assertEquals(SignupStep.NICKNAME, vm.state.value.step)
        assertEquals(NicknameError.TAKEN, vm.state.value.nicknameError)
    }

    @Test
    fun `가입 요청이 닉네임 검증 오류면 닉네임 규칙에 맞는 오류를 보여 준다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Validation("VALIDATION_FAILED", "signup.nickname")

        vm.submitConsent()

        // 앱 규칙으로는 맞는 값이면 서버 길이 규칙에 걸린 것으로 본다.
        assertEquals(SignupStep.NICKNAME, vm.state.value.step)
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)

        // 보낸 닉네임이 허용 밖 글자를 담고 있으면 글자 규칙 오류를 보여 준다.
        vm.onNicknameChange("러ㄴ")
        auth.nextFailure = DomainError.Validation("VALIDATION_FAILED", "signup.nickname")
        vm.submitConsent()

        assertEquals(SignupStep.NICKNAME, vm.state.value.step)
        assertEquals(NicknameError.CHARSET, vm.state.value.nicknameError)
    }

    @Test
    fun `생년월일은 날짜 형식과 만 14세 이상을 확인한다`() {
        val vm = viewModel()
        vm.signInWithGoogle()
        vm.onNicknameChange("러너01")
        vm.submitNickname()

        vm.onBirthDateChange("19951340")
        vm.submitBirthDate()
        assertEquals(BirthDateError.INVALID, vm.state.value.birthDateError)

        // 서울 기준 2026-10-19에 만 13세.
        vm.onBirthDateChange("20121020")
        vm.submitBirthDate()
        assertEquals(BirthDateError.UNDER_AGE, vm.state.value.birthDateError)
        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)

        vm.onBirthDateChange("2012-10-19")
        vm.submitBirthDate()
        assertEquals(SignupStep.CONSENT, vm.state.value.step)
    }

    @Test
    fun `네트워크가 없으면 이유를 보여 주고 재시도로 이어 간다`() {
        credentials.next = CredentialRequestResult.Failed(DomainError.Offline)
        val vm = viewModel()

        vm.signInWithGoogle()
        assertEquals(SignupProblem.OFFLINE, vm.state.value.problem)
        assertEquals(SignupStep.LOGIN, vm.state.value.step)

        vm.retry()
        assertNull(vm.state.value.problem)
        assertEquals(SignupStep.NICKNAME, vm.state.value.step)

        vm.onNicknameChange("러너01")
        vm.submitNickname()
        vm.onBirthDateChange("19950301")
        vm.submitBirthDate()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Offline
        vm.submitConsent()
        assertEquals(SignupProblem.OFFLINE, vm.state.value.problem)
        assertNull(vm.state.value.finished)
        assertEquals(SignupStep.CONSENT, vm.state.value.step)

        vm.retry()
        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
    }

    @Test
    fun `가입 중 동의 문구가 바뀌면 체크를 끄고 이유를 알리며 다시 체크하면 안내를 지운다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setTrainingAgreed(true)
        auth.nextFailure = DomainError.Conflict("CONSENT_VERSION_CHANGED")
        vm.submitConsent()

        val state = vm.state.value
        assertFalse(state.aiFeedbackAgreed)
        assertFalse(state.trainingAgreed)
        assertEquals(SignupProblem.CONSENT_CHANGED, state.problem)
        assertEquals(SignupStep.CONSENT, state.step)

        vm.setAiFeedbackAgreed(true)
        assertNull(vm.state.value.problem)
    }

    @Test
    fun `동의 문구가 바뀌어 거절되면 새 문구를 받고 다시 체크해 제출하면 새 버전으로 보낸다`() {
        val vm = viewModel()
        vm.toConsentStep()
        documents.aiVersion = "v4"
        auth.nextFailure = DomainError.Conflict("CONSENT_VERSION_CHANGED")
        vm.submitConsent()

        val loaded = vm.state.value.documents
        val aiDocument = loaded.first { it.kind == ConsentKind.AI_FEEDBACK }
        assertEquals("v4", aiDocument.textVersion)
        assertEquals(SignupProblem.CONSENT_CHANGED, vm.state.value.problem)
        assertFalse(vm.state.value.busy)

        vm.setAiFeedbackAgreed(true)
        vm.submitConsent()

        val sent = checkNotNull(auth.signIns.last())
        val consent = sent.consents.first { it.kind == ConsentKind.AI_FEEDBACK }
        assertEquals("v4", consent.textVersion)
        assertTrue(consent.agreed)
        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
    }

    @Test
    fun `바뀐 동의 문구를 못 받았다가 다시 시도해 받으면 체크가 꺼진 이유를 알린다`() {
        val vm = viewModel()
        vm.toConsentStep()
        documents.aiVersion = "v4"
        documents.fail = DomainError.Offline
        auth.nextFailure = DomainError.Conflict("CONSENT_VERSION_CHANGED")
        vm.submitConsent()
        assertEquals(SignupProblem.OFFLINE, vm.state.value.problem)
        assertFalse(vm.state.value.aiFeedbackAgreed)

        documents.fail = null
        vm.retry()
        assertEquals(SignupProblem.CONSENT_CHANGED, vm.state.value.problem)
        val reloaded = vm.state.value.documents
        assertEquals("v4", reloaded.single { it.kind == ConsentKind.AI_FEEDBACK }.textVersion)
    }

    @Test
    fun `동의 문구를 못 받으면 이유와 재시도를 보여 준다`() {
        documents.fail = DomainError.Offline
        val vm = viewModel()
        vm.toConsentStep()
        assertEquals(SignupProblem.OFFLINE, vm.state.value.problem)

        documents.fail = null
        vm.retry()
        assertNull(vm.state.value.problem)
        assertEquals(
            listOf(ConsentKind.AI_FEEDBACK, ConsentKind.TRAINING),
            vm.state.value.documents
                .map { it.kind },
        )
    }

    @Test
    fun `가입 확정은 로그인에서 받은 credential을 다시 써서 두 동의를 따로 보낸다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)

        vm.submitConsent()

        // 019 FR-014: 계정 선택 창은 로그인 때 한 번만 뜬다.
        assertEquals(1, credentials.requests)
        assertEquals("token-1", auth.credentials.last().idToken)
        assertEquals(
            SignupInput(
                nickname = "러너01",
                birthDate = LocalDate.of(1995, 3, 1),
                consents =
                    listOf(
                        SignupConsent(ConsentKind.AI_FEEDBACK, "v3", agreed = true),
                        SignupConsent(ConsentKind.TRAINING, "v2", agreed = false),
                    ),
            ),
            auth.signIns.last(),
        )
        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
    }

    @Test
    fun `보관한 challenge가 만료됐으면 그때만 credential을 새로 받는다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Validation("REQUIRED", "challengeId")

        vm.submitConsent()

        assertEquals(2, credentials.requests)
        assertEquals(listOf("token-1", "token-1", "token-2"), auth.credentials.map { it.idToken })
        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
    }

    @Test
    fun `서버가 보관한 challenge를 거절하면 credential을 새로 받아 다시 보낸다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Unauthenticated

        vm.submitConsent()

        assertEquals(2, credentials.requests)
        assertEquals("token-2", auth.credentials.last().idToken)
        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
    }

    @Test
    fun `가입 확정 실패 뒤 다시 누르면 같은 credential을 다시 쓴다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Offline

        vm.submitConsent()
        assertEquals(SignupProblem.OFFLINE, vm.state.value.problem)
        vm.retry()

        assertEquals(1, credentials.requests)
        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
    }

    @Test
    fun `가입을 취소하고 다시 로그인하면 credential을 새로 받는다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.cancelSignup()

        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        vm.submitConsent()

        assertEquals(2, credentials.requests)
        assertEquals("token-2", auth.credentials.last().idToken)
    }

    @Test
    fun `닉네임 다음은 생년월일이고 동의에서 뒤로 가면 생년월일로 돌아온다`() {
        val vm = viewModel()
        vm.signInWithGoogle()
        vm.onNicknameChange("러너01")
        vm.submitNickname()
        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)

        vm.onBirthDateChange("19950301")
        vm.submitBirthDate()
        assertEquals(SignupStep.CONSENT, vm.state.value.step)

        vm.back()
        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)
    }

    @Test
    fun `필수 동의를 거절하면 다시 동의와 가입 취소를 고르게 하고 계정을 만들지 않는다`() {
        val vm = viewModel()
        vm.toConsentStep()
        assertTrue(vm.state.value.aiFeedbackAgreed)
        vm.setAiFeedbackAgreed(false)
        vm.setTrainingAgreed(true)

        vm.submitConsent()
        assertTrue(vm.state.value.showConsentRejected)
        assertTrue(auth.signIns.none { it != null })

        vm.reconsent()
        assertFalse(vm.state.value.showConsentRejected)
        assertEquals(SignupStep.CONSENT, vm.state.value.step)

        vm.submitConsent()
        vm.cancelSignup()
        val state = vm.state.value
        assertEquals(SignupStep.LOGIN, state.step)
        assertEquals("", state.nickname)
        assertEquals("", state.birthDate)
        assertFalse(state.trainingAgreed)
        assertTrue(auth.signIns.none { it != null })
    }

    @Test
    fun `가입 도중 종료 후 다시 열면 닉네임부터 빈 값으로 다시 시작한다`() {
        val first = viewModel()
        first.toConsentStep()
        first.setAiFeedbackAgreed(true)
        // 프로세스가 죽으면 ViewModel 상태도 사라진다. 가입 중간 상태는 어디에도 저장하지 않는다.

        val restarted = viewModel()
        assertEquals(SignupStep.LOGIN, restarted.state.value.step)
        restarted.signInWithGoogle()

        val state = restarted.state.value
        assertEquals(SignupStep.NICKNAME, state.step)
        assertEquals("", state.nickname)
        assertEquals("", state.birthDate)
        assertFalse(state.aiFeedbackAgreed)
        assertTrue(auth.signIns.none { it != null })
    }

    @Test
    fun `서버가 만 14세 미만으로 거절하면 생년월일 단계로 돌아간다`() {
        val vm = viewModel()
        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        auth.nextFailure = DomainError.Validation("AGE_RESTRICTED", "signup.birthDate")

        vm.submitConsent()

        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)
        assertEquals(BirthDateError.UNDER_AGE, vm.state.value.birthDateError)
    }

    @Test
    fun `계정 선택을 닫으면 아무 안내 없이 그 단계에 머문다`() {
        credentials.next = CredentialRequestResult.Cancelled
        val vm = viewModel()

        vm.signInWithGoogle()

        assertEquals(SignupStep.LOGIN, vm.state.value.step)
        assertNull(vm.state.value.problem)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun `기기에 Google 계정이 없으면 계정 추가 안내를 보여 주고 다시 시도할 수 있다`() {
        credentials.next = CredentialRequestResult.NoGoogleAccount
        val vm = viewModel()

        vm.signInWithGoogle()

        assertEquals(SignupStep.LOGIN, vm.state.value.step)
        assertEquals(SignupProblem.NO_GOOGLE_ACCOUNT, vm.state.value.problem)
        assertFalse(vm.state.value.busy)

        // 계정을 추가하고 돌아와 다시 시도하면 가입 단계로 넘어간다.
        vm.retry()

        assertNull(vm.state.value.problem)
        assertEquals(SignupStep.NICKNAME, vm.state.value.step)
    }

    @Test
    fun `삭제를 요청한 계정은 로그인할 수 없다고 알린다`() {
        auth.signupRequired = false
        auth.nextFailure = DomainError.Conflict("ACCOUNT_DELETION_PENDING")
        val vm = viewModel()

        vm.signInWithGoogle()

        assertEquals(SignupProblem.DELETION_PENDING, vm.state.value.problem)
    }

    private class FakeCredentials : GoogleCredentialRequester {
        var requests = 0
        var next: CredentialRequestResult? = null

        override suspend fun request(): CredentialRequestResult {
            next?.let {
                next = null
                return it
            }
            requests += 1
            return CredentialRequestResult.Obtained(GoogleCredential("token-$requests"))
        }
    }

    private class FakeDocuments : ConsentDocumentSource {
        var fail: DomainError? = null
        var aiVersion = "v3"

        override suspend fun load(): DomainResult<List<ConsentDocument>> =
            fail?.let { DomainResult.Failure(it) } ?: DomainResult.Success(
                listOf(
                    ConsentDocument(ConsentKind.AI_FEEDBACK, aiVersion, "AI 피드백 고지", requiredForSignup = true),
                    ConsentDocument(ConsentKind.TRAINING, "v2", "학습 활용 고지", requiredForSignup = false),
                ),
            )
    }

    private class FakeAuth : AuthRepository {
        var signupRequired = true
        var nextFailure: DomainError? = null
        val signIns = mutableListOf<SignupInput?>()
        val credentials = mutableListOf<GoogleCredential>()

        override fun observeSession(): Flow<Session?> = flowOf(null)

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> {
            signIns += signup
            credentials += credential
            nextFailure?.let {
                nextFailure = null
                return DomainResult.Failure(it)
            }
            if (signupRequired && signup == null) return DomainResult.Failure(DomainError.Conflict("SIGNUP_REQUIRED"))
            return DomainResult.Success(Session(USER_ID, "0123456789abcdef"))
        }

        override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun requestDeletion(): DomainResult<DeletionChallenge> = DomainResult.Failure(DomainError.Unavailable())

        override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> = DomainResult.Failure(DomainError.Unavailable())
    }

    private companion object {
        val USER_ID = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
        val FIXED_CLOCK =
            object : Clock {
                override fun now(): Instant = Instant.parse("2026-10-19T01:00:00Z")

                override fun zoneId(): ZoneId = ZoneId.of("UTC")
            }
    }

    @Test
    fun `체중·키는 비워 둘 수 있고 범위 밖이면 다음 단계로 넘어가지 않는다`() {
        val vm = viewModel()
        vm.signInWithGoogle()
        vm.onNicknameChange("러너01")
        vm.submitNickname()
        vm.onBirthDateChange("19950301")

        vm.onWeightChange("29.9")
        vm.onHeightChange("250.1")
        vm.submitBirthDate()
        assertEquals(setOf(BodyError.WEIGHT, BodyError.HEIGHT), vm.state.value.bodyErrors)
        assertEquals(SignupStep.BIRTH_DATE, vm.state.value.step)

        // 고치면 그 칸 오류만 지운다. 숫자와 소수 한 자리까지만 남긴다.
        vm.onWeightChange("65.55kg")
        assertEquals("65.5", vm.state.value.weightKg)
        assertEquals(setOf(BodyError.HEIGHT), vm.state.value.bodyErrors)
        vm.onHeightChange("")
        vm.submitBirthDate()
        assertEquals(SignupStep.CONSENT, vm.state.value.step)
    }

    @Test
    fun `같은 성별을 다시 누르면 고른 것을 푼다`() {
        val vm = viewModel()

        vm.onSexChange(Sex.FEMALE)
        assertEquals(Sex.FEMALE, vm.state.value.sex)
        vm.onSexChange(Sex.FEMALE)
        assertNull(vm.state.value.sex)
    }

    @Test
    fun `가입을 마치면 입력한 신체 정보만 저장하고 저장에 실패해도 가입은 끝난다`() {
        val saved = mutableListOf<SignupBody>()
        val vm =
            SignupViewModel(auth, credentials, documents, FIXED_CLOCK) { body ->
                saved += body
                DomainResult.Failure(DomainError.Offline)
            }
        vm.signInWithGoogle()
        vm.onNicknameChange("러너01")
        vm.submitNickname()
        vm.onBirthDateChange("19950301")
        vm.onWeightChange("65.5")
        vm.onSexChange(Sex.UNSPECIFIED)
        vm.submitBirthDate()
        vm.setAiFeedbackAgreed(true)
        vm.submitConsent()

        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
        assertEquals(listOf(SignupBody(weightKg = 65.5, heightCm = null, sex = Sex.UNSPECIFIED)), saved)
    }

    @Test
    fun `신체 정보를 모두 비우면 저장하지 않는다`() {
        val saved = mutableListOf<SignupBody>()
        val vm =
            SignupViewModel(auth, credentials, documents, FIXED_CLOCK) {
                saved += it
                DomainResult.Success(Unit)
            }

        vm.toConsentStep()
        vm.setAiFeedbackAgreed(true)
        vm.submitConsent()

        assertEquals(SignupResult.SIGNED_UP, vm.state.value.finished)
        assertTrue(saved.isEmpty())
    }
}
