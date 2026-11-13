package com.learnrun.app.foundation

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.app.settings.SettingsItem
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.NicknameChecker
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfileAvatarRepository
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.feature.foundation.account.AccountSnapshot
import com.learnrun.feature.foundation.account.AccountViewModel
import com.learnrun.feature.foundation.account.ProfileBodyWriter
import com.learnrun.feature.foundation.account.ProfileScreen
import com.learnrun.feature.foundation.signup.ConsentDocument
import com.learnrun.feature.foundation.signup.ConsentDocumentSource
import com.learnrun.feature.foundation.signup.CredentialRequestResult
import com.learnrun.feature.foundation.signup.GoogleCredentialRequester
import com.learnrun.feature.foundation.signup.SignupBodyWriter
import com.learnrun.feature.foundation.signup.SignupResult
import com.learnrun.feature.foundation.signup.SignupRoute
import com.learnrun.feature.foundation.signup.SignupViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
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
        private val weights: WeightRecordRepository,
        private val todayPlan: TodayRunPlanReader,
        private val clock: Clock,
        val nicknames: NicknameChecker,
        val avatars: ProfileAvatarRepository,
    ) {
        /**
         * 가입 때 받은 신체 정보(001 FR-005a)를 저장한다. 체중은 011 체중 기록 경로(ONBOARDING)로 넣어 프로필 현재 체중도 같이 바뀌게 하고,
         * 신장·성별은 프로필에 바로 넣는다. 둘 중 하나가 실패하면 먼저 난 실패를 돌려준다.
         */
        val signupBody =
            SignupBodyWriter { body ->
                val weight =
                    body.weightKg?.let { kg ->
                        weights.addManual(ManualWeightInput(clock.now(), clock.zoneId(), kg), WeightEntryPoint.ONBOARDING).map { }
                    } ?: DomainResult.Success(Unit)
                val profile =
                    if (body.heightCm == null && body.sex == null) {
                        DomainResult.Success(Unit)
                    } else {
                        profiles.patch(ProfilePatch(heightCm = Patch.Set(body.heightCm), sex = Patch.Set(body.sex))).map { }
                    }
                if (weight is DomainResult.Failure) weight else profile
            }

        /** 프로필 화면이 보여 주는 지금 계정 값. 하나를 아직 못 읽어도 나머지는 먼저 보이도록 각각 null로 시작한다. */
        val account: Flow<AccountSnapshot> =
            combine(
                auth.observeCurrentUser().orNullOnStart(),
                todayPlan
                    .observe()
                    .map { it.currentStageNumber }
                    .orNullOnStart(),
                profiles.observe().orNullOnStart(),
            ) { user, stage, profile ->
                AccountSnapshot(
                    nickname = user?.nickname,
                    avatarUrl = user?.avatarUrl,
                    stage = stage,
                    heightCm = profile?.heightCm,
                    sex = profile?.sex,
                    weightKg = profile?.currentWeightKg,
                )
            }

        /**
         * 프로필 개인 정보 저장. 키·성별은 프로필에 넣고, 체중은 011 체중 기록(진입 지점 PROFILE)으로 남겨 프로필 현재 체중도 같이 바뀌게 한다
         * (019 FR-018). 체중을 먼저 쓰고 실패하면 키·성별은 저장하지 않는다.
         */
        val profileBody =
            ProfileBodyWriter { change ->
                val weight =
                    change.weightKg?.let { kg ->
                        weights.addManual(ManualWeightInput(clock.now(), clock.zoneId(), kg), WeightEntryPoint.PROFILE).map { }
                    } ?: DomainResult.Success(Unit)
                when {
                    weight is DomainResult.Failure -> weight
                    change.heightCm == Patch.Keep && change.sex == Patch.Keep -> DomainResult.Success(Unit)
                    else -> profiles.patch(ProfilePatch(heightCm = change.heightCm, sex = change.sex)).map { }
                }
            }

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

// 읽기 실패는 화면을 깨지 않고 빈 값으로 둔다.
private fun <T> Flow<T?>.orNullOnStart(): Flow<T?> = onStart { emit(null) }.catch { emit(null) }

/** 앱 시작 때 저장된 세션의 계정 DB를 열고, 그 뒤 세션이 있는지를 내보낸다. 확인 전에는 null이다. */
@HiltViewModel
class SessionGateViewModel
    @Inject
    constructor(
        auth: AuthRepositoryImpl,
    ) : ViewModel() {
        private val resumed = MutableStateFlow(false)

        val signedIn: StateFlow<Boolean?> =
            combine(resumed, auth.observeOpenedSession()) { ready, session -> if (ready) session != null else null }
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

        // 재동의 확인을 계정마다 다시 하도록 로그인한 계정을 같이 준다.
        val userId: StateFlow<Id?> =
            combine(resumed, auth.observeOpenedSession()) { ready, session -> if (ready) session?.userId else null }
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
            SignupViewModel(
                dependencies.auth,
                dependencies.credentialRequester,
                dependencies.consentDocuments,
                bodyWriter = dependencies.signupBody,
                nicknames = dependencies.nicknames,
            )
        }
    SignupRoute(viewModel = viewModel, onFinished = { onFinished(it == SignupResult.SIGNED_UP) })
}

/**
 * 설정 계정 그룹 항목(T098). 프로필 화면에서 닉네임·로그아웃·기록 초기화·계정 삭제를 한다. 계정 그룹이 아닌 항목은 그리지 않는다.
 * 기록 초기화(001 US7)를 마치면 [onDataReset]으로 온보딩 첫 화면에 보낸다.
 */
@Composable
fun AccountDestination(
    dependencies: FoundationDependencies,
    item: SettingsItem,
    onBack: () -> Unit,
    onDataReset: () -> Unit = {},
) {
    val viewModel =
        viewModel {
            AccountViewModel(
                dependencies.auth,
                dependencies.profiles,
                dependencies.sync,
                dependencies.account,
                nicknames = dependencies.nicknames,
                avatars = dependencies.avatars,
                bodyWriter = dependencies.profileBody,
            )
        }
    if (item == SettingsItem.PROFILE) ProfileScreen(viewModel, onBack = onBack, onDataReset = onDataReset)
}
