package com.learnrun.app.foundation

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.app.settings.SettingsItem
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.feature.foundation.account.AccountDeletionScreen
import com.learnrun.feature.foundation.account.AccountViewModel
import com.learnrun.feature.foundation.account.LogoutScreen
import com.learnrun.feature.foundation.account.NicknameChangeScreen
import com.learnrun.feature.foundation.signup.ConsentDocument
import com.learnrun.feature.foundation.signup.ConsentDocumentSource
import com.learnrun.feature.foundation.signup.CredentialRequestResult
import com.learnrun.feature.foundation.signup.GoogleCredentialRequester
import com.learnrun.feature.foundation.signup.SignupResult
import com.learnrun.feature.foundation.signup.SignupRoute
import com.learnrun.feature.foundation.signup.SignupViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// feature:foundation 화면(001 US1)을 Hilt 그래프의 core:data 구현과 잇는다. feature 모듈은 Hilt를 모른다.

/** 가입·계정 화면이 쓰는 의존성. feature가 core:data를 직접 보지 않게 여기서 feature 쪽 interface로 바꾼다. */
class FoundationDependencies
    @Inject
    constructor(
        val auth: AuthRepositoryImpl,
        val profiles: ProfileRepository,
        val sync: SyncCoordinator,
    ) {
        val credentialRequester =
            GoogleCredentialRequester {
                when (val result = auth.requestGoogleCredential()) {
                    is DomainResult.Success -> CredentialRequestResult.Obtained(result.value)
                    is DomainResult.Failure -> credentialFailure(result.error)
                }
            }

        val consentDocuments =
            ConsentDocumentSource {
                auth.consentDocuments().map { documents ->
                    // 앱이 모르는 동의 종류는 보여 주지 않는다.
                    documents.mapNotNull { doc ->
                        ConsentKind.entries.firstOrNull { it.name == doc.kind }?.let { kind ->
                            ConsentDocument(kind, doc.textVersion, doc.text, doc.requiredForSignup)
                        }
                    }
                }
            }

        private fun credentialFailure(error: DomainError): CredentialRequestResult =
            when ((error as? DomainError.Conflict)?.code) {
                AuthRepositoryImpl.GOOGLE_CANCELLED -> CredentialRequestResult.Cancelled
                AuthRepositoryImpl.GOOGLE_NO_ACCOUNT -> CredentialRequestResult.NoGoogleAccount
                else -> CredentialRequestResult.Failed(error)
            }
    }

/** 앱 시작 때 저장된 세션의 계정 DB를 열고, 그 뒤 세션이 있는지를 내보낸다. 확인 전에는 null이다. */
@HiltViewModel
class SessionGateViewModel
    @Inject
    constructor(
        auth: AuthRepositoryImpl,
    ) : ViewModel() {
        private val resumed = MutableStateFlow(false)

        val signedIn: StateFlow<Boolean?> =
            combine(resumed, auth.observeSession()) { ready, session -> if (ready) session != null else null }
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

        // 재동의 확인을 계정마다 다시 하도록 로그인한 계정을 같이 준다.
        val userId: StateFlow<Id?> =
            combine(resumed, auth.observeSession()) { ready, session -> if (ready) session?.userId else null }
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

        init {
            viewModelScope.launch {
                auth.resumeSession()
                resumed.value = true
            }
        }
    }

@Composable
fun SignupDestination(
    dependencies: FoundationDependencies,
    onFinished: (newAccount: Boolean) -> Unit,
) {
    val viewModel =
        viewModel {
            SignupViewModel(dependencies.auth, dependencies.credentialRequester, dependencies.consentDocuments)
        }
    SignupRoute(viewModel = viewModel, onFinished = { onFinished(it == SignupResult.SIGNED_UP) })
}

/** 설정 계정 그룹 항목(T098). 계정 그룹이 아닌 항목은 그리지 않는다. */
@Composable
fun AccountDestination(
    dependencies: FoundationDependencies,
    item: SettingsItem,
) {
    val viewModel = viewModel { AccountViewModel(dependencies.auth, dependencies.profiles, dependencies.sync) }
    when (item) {
        SettingsItem.NICKNAME -> NicknameChangeScreen(viewModel)
        SettingsItem.LOGOUT -> LogoutScreen(viewModel)
        SettingsItem.DELETE_ACCOUNT -> AccountDeletionScreen(viewModel)
        else -> Unit
    }
}
