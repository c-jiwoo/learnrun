package com.learnrun.feature.foundation.signup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T087. 같은 검증을 SignupViewModelTest가 JVM에서도 돈다. 기기 실행 결과는 verification.md T142.
@RunWith(AndroidJUnit4::class)
class SignupFlowTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val auth = FakeAuth()
    private val credentials = FakeCredentials()

    private fun string(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun newViewModel() = SignupViewModel(auth, credentials, FakeDocuments(), FIXED_CLOCK)

    private var viewModel by mutableStateOf<SignupViewModel?>(null)

    private fun launch() {
        viewModel = newViewModel()
        composeRule.setContent { viewModel?.let { SignupRoute(viewModel = it, onFinished = {}) } }
    }

    private fun tap(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun typeNickname(text: String) {
        composeRule.onNodeWithTag(SignupTestTags.NICKNAME_FIELD).performTextClearance()
        composeRule.onNodeWithTag(SignupTestTags.NICKNAME_FIELD).performTextInput(text)
    }

    private fun goToConsent() {
        tap(SignupTestTags.GOOGLE_BUTTON)
        typeNickname("러너01")
        tap(SignupTestTags.NEXT)
        composeRule.onNodeWithTag(SignupTestTags.BIRTH_DATE_FIELD).performTextInput("19950301")
        tap(SignupTestTags.NEXT)
        composeRule.onNodeWithTag(SignupConsentTestTags.STEP).assertIsDisplayed()
    }

    // 오류 문구는 OutlinedTextField의 supportingText라 입력란 node(MergeDescendants)에 합쳐진다.
    // 화면에 보여도 합친 tree에서는 assertIsDisplayed가 실패하므로(Android 36 에뮬레이터) 합치기 전 tree에서 본다.
    private fun assertNicknameError() {
        composeRule
            .onNodeWithTag(SignupTestTags.NICKNAME_ERROR, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(string(R.string.signup_nickname_error_length))
    }

    private fun emptyText() = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))

    @Test
    fun nicknameMustBeTwoToTwelveCharacters() {
        launch()
        tap(SignupTestTags.GOOGLE_BUTTON)

        typeNickname("가")
        tap(SignupTestTags.NEXT)
        assertNicknameError()

        typeNickname("가".repeat(13))
        tap(SignupTestTags.NEXT)
        assertNicknameError()

        typeNickname("러너01")
        tap(SignupTestTags.NEXT)
        composeRule.onNodeWithTag(SignupTestTags.BIRTH_DATE).assertIsDisplayed()
    }

    @Test
    fun offlineShowsReasonAndRetry() {
        credentials.next = CredentialRequestResult.Failed(DomainError.Offline)
        launch()

        tap(SignupTestTags.GOOGLE_BUTTON)
        composeRule.onNodeWithText(string(R.string.signup_problem_offline)).assertIsDisplayed()

        tap(SignupTestTags.RETRY)
        composeRule.onNodeWithTag(SignupTestTags.NICKNAME).assertIsDisplayed()
    }

    @Test
    fun relaunchDuringSignupStartsOverFromNickname() {
        launch()
        goToConsent()
        // 필수 항목은 켜진 채로 들어온다. 선택 항목까지 켜서 동의 화면에서 고른 값이 있는 상태로 만든다.
        tap(SignupConsentTestTags.checkbox(ConsentKind.TRAINING))
        composeRule.runOnIdle {
            assertTrue(viewModel!!.state.value.aiFeedbackAgreed)
            assertTrue(viewModel!!.state.value.trainingAgreed)
        }

        // 앱 재실행: 새 ViewModel은 아무 입력도 이어받지 않는다.
        composeRule.runOnIdle { viewModel = newViewModel() }
        composeRule.onNodeWithTag(SignupTestTags.LOGIN).assertIsDisplayed()
        composeRule.runOnIdle {
            assertFalse(viewModel!!.state.value.aiFeedbackAgreed)
            assertFalse(viewModel!!.state.value.trainingAgreed)
        }
        tap(SignupTestTags.GOOGLE_BUTTON)
        composeRule.onNodeWithTag(SignupTestTags.NICKNAME_FIELD).assert(emptyText())
        assertTrue(auth.signIns.none { it != null })
    }

    // 필수 항목 체크를 끄면 "동의하고 시작하기"가 막히므로, 거절 안내는 서버가 필수 동의 없음으로 거절했을 때 나온다.
    @Test
    fun rejectingRequiredConsentOffersReconsentAndCancel() {
        auth.rejectConsent = true
        launch()
        goToConsent()

        tap(SignupConsentTestTags.SUBMIT)
        composeRule.onNodeWithText(string(R.string.signup_consent_rejected_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(SignupConsentTestTags.RECONSENT).assertIsDisplayed()
        composeRule.onNodeWithTag(SignupConsentTestTags.CANCEL).assertIsDisplayed()

        composeRule.onNodeWithTag(SignupConsentTestTags.RECONSENT).performClick()
        composeRule.onNodeWithTag(SignupConsentTestTags.STEP).assertIsDisplayed()

        tap(SignupConsentTestTags.SUBMIT)
        composeRule.onNodeWithTag(SignupConsentTestTags.CANCEL).performClick()
        composeRule.onNodeWithTag(SignupTestTags.LOGIN).assertIsDisplayed()
    }

    private class FakeCredentials : GoogleCredentialRequester {
        var next: CredentialRequestResult? = null
        private var count = 0

        override suspend fun request(): CredentialRequestResult {
            next?.let {
                next = null
                return it
            }
            count += 1
            return CredentialRequestResult.Obtained(GoogleCredential("token-$count"))
        }
    }

    private class FakeDocuments : ConsentDocumentSource {
        override suspend fun load(): DomainResult<List<ConsentDocument>> =
            DomainResult.Success(
                listOf(
                    ConsentDocument(ConsentKind.AI_FEEDBACK, "v1", "AI 피드백 고지", requiredForSignup = true),
                    ConsentDocument(ConsentKind.TRAINING, "v1", "학습 활용 고지", requiredForSignup = false),
                ),
            )
    }

    private class FakeAuth : AuthRepository {
        val signIns = mutableListOf<SignupInput?>()
        var rejectConsent = false

        override fun observeSession(): Flow<Session?> = flowOf(null)

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> {
            signIns += signup
            return if (signup == null) {
                DomainResult.Failure(DomainError.Conflict("SIGNUP_REQUIRED"))
            } else if (rejectConsent) {
                DomainResult.Failure(DomainError.ConsentRequired(ConsentKind.AI_FEEDBACK))
            } else {
                DomainResult.Success(Session(USER_ID, null))
            }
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

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
    }
}
