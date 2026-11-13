package com.learnrun.feature.foundation.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.NicknameAvailability
import com.learnrun.core.domain.port.NicknameChecker
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.signup.BodyError
import com.learnrun.feature.foundation.signup.NicknameAvailabilityTracker
import com.learnrun.feature.foundation.signup.NicknameCheck
import com.learnrun.feature.foundation.signup.NicknameError
import com.learnrun.feature.foundation.signup.bodyNumberText
import com.learnrun.feature.foundation.signup.toNicknameError
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LogoutDialog {
    // 미반영 기록이 없을 때 한 번 확인한다.
    CONFIRM,

    // "아직 올라가지 않은 기록이 있어요"와 올리고 로그아웃·기기에 두고 로그아웃 선택.
    UNSYNCED,

    // 올리고 로그아웃을 골랐지만 다 올리지 못했다.
    UPLOAD_FAILED,
}

enum class DeletionStep {
    FIRST_CONFIRM,
    FINAL_CONFIRM,
}

/** 기록 초기화 두 단계 확인(US7). 첫 확인은 지워지는 것·남는 것, 두 번째는 되돌릴 수 없음을 체크받는다. */
enum class DataResetStep {
    FIRST_CONFIRM,
    FINAL_CONFIRM,
}

enum class AccountProblem {
    OFFLINE,

    /** 닉네임이 겹치는지 서버에 확인하지 못했다(오프라인·서버 오류). 겹칠 수 있어 저장하지 않는다(019 FR-002). */
    NICKNAME_UNCHECKED,
    SERVER_UNAVAILABLE,
    UNKNOWN,
}

/**
 * 프로필 화면이 보여 주는 지금 계정 값. app이 계정 DB·스테이지·프로필에서 만들어 넘긴다.
 * 아직 읽지 못했거나 기록이 없으면 null이고, 화면은 그 자리를 비워 둔다. 로그인 이메일은 앱에 저장하지 않아 보여 주지 않는다.
 * 체중은 기록 > 칼로리·체중에서만 다뤄 프로필에는 두지 않는다(2026-11-06).
 */
data class AccountSnapshot(
    val nickname: String? = null,
    val stage: Int? = null,
    val heightCm: Double? = null,
    val sex: Sex? = null,
)

data class AccountUiState(
    val account: AccountSnapshot = AccountSnapshot(),
    val pendingCount: Int = 0,
    val busy: Boolean = false,
    val nickname: String = "",
    val nicknameError: NicknameError? = null,
    // 입력을 멈춘 뒤 받은 중복 확인 결과와 "한글·영문·숫자만" 안내(019 FR-002·003). 가입 화면과 같다.
    val nicknameCheck: NicknameCheck? = null,
    val nicknameCharsetHint: Boolean = false,
    val nicknameSaved: Boolean = false,
    // 개인 정보(키·성별) 입력 칸. 저장 전에는 화면 안 상태다.
    val body: ProfileBodyForm = ProfileBodyForm(),
    val bodyErrors: Set<BodyError> = emptySet(),
    val bodySaved: Boolean = false,
    val logoutDialog: LogoutDialog? = null,
    val deletionStep: DeletionStep? = null,
    // 두 번째 삭제 확인의 "모두 지워진다는 걸 확인했어요". 체크해야 삭제 키가 켜진다.
    val deletionAcknowledged: Boolean = false,
    val dataResetStep: DataResetStep? = null,
    // 두 번째 초기화 확인의 "모두 지워진다는 걸 확인했어요". 체크해야 초기화 키가 켜진다.
    val dataResetAcknowledged: Boolean = false,
    // 초기화를 마쳤다. 화면이 온보딩으로 보낸 뒤 [AccountViewModel.onDataResetHandled]로 지운다.
    val dataResetCompleted: Boolean = false,
    val problem: AccountProblem? = null,
)

/**
 * 설정 계정 그룹(T098, FR-002·FR-004): 닉네임 변경, 로그아웃, 계정 삭제, 기록 초기화(US7, FR-030).
 * 로그아웃·삭제가 끝나면 세션이 사라지고 app이 로그인 화면으로 보낸다. 기록 초기화는 세션을 남기고 [AccountUiState.dataResetCompleted]로
 * 화면이 온보딩으로 가게 한다.
 */
class AccountViewModel(
    private val auth: AuthRepository,
    private val profiles: ProfileRepository,
    sync: SyncCoordinator,
    account: Flow<AccountSnapshot>,
    // 끝 인자는 개인 정보 저장이라 뒤따르는 람다로 넘길 수 있게 중복 확인을 앞에 둔다.
    nicknames: NicknameChecker = NicknameChecker { DomainResult.Success(NicknameAvailability.AVAILABLE) },
    private val bodyWriter: ProfileBodyWriter = ProfileBodyWriter { DomainResult.Success(Unit) },
) : ViewModel() {
    private val mutableState = MutableStateFlow(AccountUiState())
    val state: StateFlow<AccountUiState> = mutableState.asStateFlow()

    private val nicknameTracker =
        NicknameAvailabilityTracker(viewModelScope, nicknames) { check -> mutableState.update { it.copy(nicknameCheck = check) } }
    private var charsetHintJob: Job? = null

    // 첫 확인 뒤 서버가 준 일회성 확인 토큰. 두 번째 확인에서만 쓴다.
    private var deletionChallenge: DeletionChallenge? = null
    private var dataResetChallenge: DeletionChallenge? = null

    // 사용자가 닉네임 칸을 고치기 시작하면 저장된 닉네임이 다시 와도 입력을 덮지 않는다.
    private var nicknameEdited = false

    // 개인 정보 칸도 고치기 시작하면 저장된 값이 다시 와도 입력을 덮지 않는다.
    private var bodyEdited = false

    init {
        viewModelScope.launch {
            sync.observeStatus().collect { status -> mutableState.update { it.copy(pendingCount = status.pendingCount) } }
        }
        viewModelScope.launch {
            account.collect { snapshot ->
                mutableState.update {
                    val stored = snapshot.nickname
                    it.copy(
                        account = snapshot,
                        nickname = if (nicknameEdited || stored == null) it.nickname else stored,
                        body = if (bodyEdited) it.body else snapshot.bodyForm(),
                    )
                }
            }
        }
    }

    fun onNicknameChange(value: String) {
        nicknameEdited = true
        mutableState.update { it.copy(nickname = value, nicknameError = null, nicknameSaved = false) }
        // 지금 쓰는 닉네임은 내 것이라 묻지 않는다. 토큰 없이 묻기 때문에 서버는 내 닉네임도 TAKEN으로 답한다.
        nicknameTracker.onChange(value) {
            it.equals(
                state.value.account.nickname
                    .orEmpty(),
                ignoreCase = true,
            )
        }
    }

    /** 닉네임 칸 필터가 허용하지 않는 글자를 버렸다. 안내를 잠깐 보여 준다. */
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
     * 글자 규칙을 보고 서버에 중복을 물은 뒤 저장한다. 프로필 변경은 outbox로 나중에 보내므로 겹침은 저장 전에 막는다(019 FR-002·003).
     * 확인하지 못하면(오프라인 등) 저장하지 않는다. outbox로 보낸 뒤 409가 나면 되돌릴 방법이 없어서다.
     */
    fun saveNickname() {
        val normalized = User.normalizeNickname(state.value.nickname)
        User.nicknameViolation(normalized)?.let { violation ->
            mutableState.update { it.copy(nicknameError = violation.toNicknameError()) }
            return
        }
        val mine =
            normalized.equals(
                state.value.account.nickname
                    .orEmpty(),
                ignoreCase = true,
            )
        launchAction {
            val availability = if (mine) NicknameAvailability.AVAILABLE else nicknameTracker.confirm(normalized)
            when (availability) {
                NicknameAvailability.TAKEN -> {
                    mutableState.update { it.copy(nicknameError = NicknameError.TAKEN, nicknameCheck = NicknameCheck.TAKEN) }
                    return@launchAction
                }

                NicknameAvailability.INVALID -> {
                    mutableState.update { it.copy(nicknameError = NicknameError.CHARSET) }
                    return@launchAction
                }

                null -> {
                    mutableState.update { it.copy(problem = AccountProblem.NICKNAME_UNCHECKED) }
                    return@launchAction
                }

                NicknameAvailability.AVAILABLE -> {
                    Unit
                }
            }
            when (val result = profiles.patch(ProfilePatch(nickname = Patch.Set(normalized)))) {
                is DomainResult.Success -> {
                    nicknameEdited = false
                    mutableState.update { it.copy(nickname = normalized, nicknameSaved = true, nicknameCheck = null) }
                }

                is DomainResult.Failure -> {
                    onNicknameFailed(result.error)
                }
            }
        }
    }

    fun onHeightChange(value: String) = editBody(BodyError.HEIGHT) { it.copy(heightCm = bodyNumberText(value)) }

    /** 고른 성별을 다시 누르면 선택을 지운다. 가입 화면과 같다. */
    fun onSexChange(value: Sex) = editBody(null) { it.copy(sex = value.takeIf { sex -> sex != it.sex }) }

    /** 저장된 값과 다른 칸만 저장한다. 범위 밖 칸이 있으면 저장하지 않고 그 칸에 오류를 보인다. */
    fun saveBody() {
        val current = state.value
        val errors = current.body.errors()
        if (errors.isNotEmpty()) {
            mutableState.update { it.copy(bodyErrors = errors) }
            return
        }
        val change = current.body.changeFrom(current.account)
        if (change.isEmpty) return
        launchAction {
            when (val result = bodyWriter.save(change)) {
                is DomainResult.Success -> {
                    bodyEdited = false
                    mutableState.update { it.copy(bodySaved = true) }
                }

                is DomainResult.Failure -> {
                    mutableState.update { it.copy(problem = problemOf(result.error)) }
                }
            }
        }
    }

    private fun editBody(
        clears: BodyError?,
        edit: (ProfileBodyForm) -> ProfileBodyForm,
    ) {
        bodyEdited = true
        mutableState.update { it.copy(body = edit(it.body), bodyErrors = it.bodyErrors - setOfNotNull(clears), bodySaved = false) }
    }

    fun requestLogout() =
        mutableState.update { it.copy(logoutDialog = if (it.pendingCount > 0) LogoutDialog.UNSYNCED else LogoutDialog.CONFIRM) }

    fun logout(policy: UnsyncedPolicy) {
        launchAction {
            when (val result = auth.logout(policy)) {
                is DomainResult.Success -> {
                    mutableState.update { it.copy(logoutDialog = null) }
                }

                is DomainResult.Failure -> {
                    mutableState.update { it.copy(logoutDialog = LogoutDialog.UPLOAD_FAILED, problem = problemOf(result.error)) }
                }
            }
        }
    }

    fun dismissLogout() = mutableState.update { it.copy(logoutDialog = null, problem = null) }

    fun startDeletion() =
        mutableState.update { it.copy(deletionStep = DeletionStep.FIRST_CONFIRM, deletionAcknowledged = false, problem = null) }

    fun acknowledgeDeletion(value: Boolean) = mutableState.update { it.copy(deletionAcknowledged = value) }

    /** 첫 삭제 확인에서 "로그아웃만 하기"를 고르면 삭제를 멈추고 로그아웃 확인으로 옮긴다. */
    fun logoutInsteadOfDeletion() {
        dismissDeletion()
        requestLogout()
    }

    /** 첫 확인. 서버에서 확인 토큰을 받아 두고 두 번째 확인을 띄운다. */
    fun confirmDeletionFirst() {
        launchAction {
            when (val result = auth.requestDeletion()) {
                is DomainResult.Success -> {
                    deletionChallenge = result.value
                    mutableState.update { it.copy(deletionStep = DeletionStep.FINAL_CONFIRM) }
                }

                is DomainResult.Failure -> {
                    mutableState.update { it.copy(deletionStep = null, problem = problemOf(result.error)) }
                }
            }
        }
    }

    fun confirmDeletionFinal() {
        if (!state.value.deletionAcknowledged) return
        val challenge = deletionChallenge ?: return startDeletion()
        launchAction {
            when (val result = auth.confirmDeletion(challenge.confirmationToken)) {
                is DomainResult.Success -> {
                    deletionChallenge = null
                    mutableState.update { it.copy(deletionStep = null) }
                }

                // 확인 토큰이 만료됐을 수 있어 처음 확인부터 다시 받는다.
                is DomainResult.Failure -> {
                    deletionChallenge = null
                    mutableState.update { it.copy(deletionStep = null, problem = problemOf(result.error)) }
                }
            }
        }
    }

    fun dismissDeletion() {
        deletionChallenge = null
        mutableState.update { it.copy(deletionStep = null, deletionAcknowledged = false) }
    }

    fun startDataReset() =
        mutableState.update { it.copy(dataResetStep = DataResetStep.FIRST_CONFIRM, dataResetAcknowledged = false, problem = null) }

    fun acknowledgeDataReset(value: Boolean) = mutableState.update { it.copy(dataResetAcknowledged = value) }

    /** 첫 확인. 서버에서 확인 토큰을 받아 두고 두 번째 확인을 띄운다. 오프라인이면 여기서 멈춰 아무것도 지우지 않는다(FR-033). */
    fun confirmDataResetFirst() {
        launchAction {
            when (val result = auth.requestDataReset()) {
                is DomainResult.Success -> {
                    dataResetChallenge = result.value
                    mutableState.update { it.copy(dataResetStep = DataResetStep.FINAL_CONFIRM) }
                }

                is DomainResult.Failure -> {
                    mutableState.update { it.copy(dataResetStep = null, problem = problemOf(result.error)) }
                }
            }
        }
    }

    fun confirmDataResetFinal() {
        if (!state.value.dataResetAcknowledged) return
        val challenge = dataResetChallenge ?: return startDataReset()
        launchAction {
            dataResetChallenge = null
            when (val result = auth.confirmDataReset(challenge.confirmationToken)) {
                is DomainResult.Success -> {
                    mutableState.update {
                        it.copy(dataResetStep = null, dataResetAcknowledged = false, dataResetCompleted = true)
                    }
                }

                // 확인 토큰이 만료됐을 수 있어 처음 확인부터 다시 받는다.
                is DomainResult.Failure -> {
                    mutableState.update { it.copy(dataResetStep = null, problem = problemOf(result.error)) }
                }
            }
        }
    }

    fun dismissDataReset() {
        dataResetChallenge = null
        mutableState.update { it.copy(dataResetStep = null, dataResetAcknowledged = false) }
    }

    fun onDataResetHandled() = mutableState.update { it.copy(dataResetCompleted = false) }

    fun dismissProblem() = mutableState.update { it.copy(problem = null) }

    private fun onNicknameFailed(error: DomainError) {
        if (error is DomainError.Validation) {
            val violation = User.nicknameViolation(state.value.nickname)
            mutableState.update { it.copy(nicknameError = violation?.toNicknameError() ?: NicknameError.LENGTH) }
        } else {
            mutableState.update { it.copy(problem = problemOf(error)) }
        }
    }

    private fun launchAction(block: suspend () -> Unit) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private fun problemOf(error: DomainError): AccountProblem =
        when (error) {
            DomainError.Offline -> AccountProblem.OFFLINE
            is DomainError.Unavailable -> AccountProblem.SERVER_UNAVAILABLE
            else -> AccountProblem.UNKNOWN
        }
}
