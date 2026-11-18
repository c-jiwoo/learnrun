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
import com.learnrun.core.domain.port.ProfileAvatarRepository
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.signup.BodyError
import com.learnrun.feature.foundation.signup.NicknameAvailabilityTracker
import com.learnrun.feature.foundation.signup.NicknameCheck
import com.learnrun.feature.foundation.signup.NicknameError
import com.learnrun.feature.foundation.signup.bodyNumberText
import com.learnrun.feature.foundation.signup.liveNicknameError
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
 * [weightKg]는 프로필 현재 체중(011 체중 기록의 최신 일별 대표값)이다. 2026-11-06에 뺐다가 019 FR-018로 다시 둔다.
 */
data class AccountSnapshot(
    val nickname: String? = null,
    val stage: Int? = null,
    val heightCm: Double? = null,
    val sex: Sex? = null,
    val weightKg: Double? = null,
    // 본인 프로필 사진 주소(019 FR-019). 사진이 없으면 null.
    val avatarUrl: String? = null,
)

/** 프로필 사진 실패 안내(019 FR-019 AS5). 어느 경우든 이전 사진은 그대로다. */
enum class AvatarProblem {
    OFFLINE,
    TOO_LARGE,
    UNREADABLE,
    FAILED,
}

/** 프로필 "내 정보" 줄을 누르면 여는 시트. 시트 하나가 칸 하나만 바꾸고 저장한다. */
enum class ProfileSheet {
    NICKNAME,
    WEIGHT,
    HEIGHT,
    SEX,
}

/** 저장을 마친 뒤 한 번 띄우는 토스트. 저장소가 성공을 돌려준 뒤에만 낸다. 실패는 문제 대화상자로 알린다. */
enum class ProfileNotice {
    NICKNAME_SAVED,
    WEIGHT_SAVED,
    HEIGHT_SAVED,
    HEIGHT_CLEARED,
    SEX_SAVED,
    AVATAR_CHANGED,
    AVATAR_DELETED,
}

/** 받은 프로필 사진. 같은 주소면 같은 사진이라 [url]로만 비교한다. */
class AvatarImage(
    val url: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is AvatarImage && other.url == url

    override fun hashCode(): Int = url.hashCode()
}

data class AccountUiState(
    val account: AccountSnapshot = AccountSnapshot(),
    val pendingCount: Int = 0,
    val busy: Boolean = false,
    val nickname: String = "",
    val nicknameError: NicknameError? = null,
    // 입력을 멈춘 뒤 받은 중복 확인 결과와 "한글·영문·숫자만" 안내(019 FR-002·003). 가입 화면과 같다.
    val nicknameCheck: NicknameCheck? = null,
    val nicknameCharsetHint: Boolean = false,
    // 개인 정보(체중·키·성별) 입력 칸. 시트를 열 때 저장된 값으로 다시 채우고, 시트에서 고른 칸만 저장한다.
    val body: ProfileBodyForm = ProfileBodyForm(),
    val bodyErrors: Set<BodyError> = emptySet(),
    // 지금 열린 "내 정보" 시트. 없으면 null.
    val profileSheet: ProfileSheet? = null,
    // 저장을 마쳤다는 토스트. 화면이 띄운 뒤 [AccountViewModel.onNoticeShown]으로 지운다.
    val notice: ProfileNotice? = null,
    // 프로필 사진(019 FR-019). 사진이 없거나 아직 받지 못했으면 null이고 화면은 첫 글자 아바타를 그린다.
    val avatar: AvatarImage? = null,
    val avatarMenu: Boolean = false,
    val avatarBusy: Boolean = false,
    val avatarProblem: AvatarProblem? = null,
    val logoutDialog: LogoutDialog? = null,
    // 지금 진행 중인 로그아웃 방식. 올리고 로그아웃이면 화면이 그 키에 "올리는 중"을 보여 준다(S15P31E104-682).
    val logoutInProgress: UnsyncedPolicy? = null,
    val deletionStep: DeletionStep? = null,
    // 두 번째 삭제 확인의 "모두 지워진다는 걸 확인했어요". 체크해야 삭제 키가 켜진다.
    val deletionAcknowledged: Boolean = false,
    val dataResetStep: DataResetStep? = null,
    // 두 번째 초기화 확인의 "모두 지워진다는 걸 확인했어요". 체크해야 초기화 키가 켜진다.
    val dataResetAcknowledged: Boolean = false,
    // 초기화를 마쳤다. 화면이 온보딩으로 보낸 뒤 [AccountViewModel.onDataResetHandled]로 지운다.
    val dataResetCompleted: Boolean = false,
    val problem: AccountProblem? = null,
) {
    /**
     * 닉네임 시트의 "저장"을 켤지. 저장된 닉네임과 다르고, 글자 규칙에 맞고, 중복 확인에서 쓸 수 있다고 받았을 때만 켠다.
     * 지금 내 닉네임의 대소문자만 바꾼 값은 서버에 묻지 않으므로 확인 결과 없이 켠다.
     */
    val nicknameSavable: Boolean
        get() {
            val saved = account.nickname.orEmpty()
            val normalized = User.normalizeNickname(nickname)
            if (normalized == saved || nicknameError != null || User.nicknameViolation(normalized) != null) return false
            return nicknameCheck == NicknameCheck.AVAILABLE || normalized.equals(saved, ignoreCase = true)
        }
}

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
    private val avatars: ProfileAvatarRepository = NoAvatars,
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

    private var avatarLoad: Job? = null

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
                showAvatar(snapshot.avatarUrl)
            }
        }
        // 다른 기기에서 바꾼 사진도 보이게 프로필 화면을 열 때 사진 주소를 다시 받는다. 실패하면 저장된 주소를 그대로 쓴다.
        viewModelScope.launch { avatars.refresh() }
    }

    private fun showAvatar(url: String?) {
        if (url == null) {
            avatarLoad?.cancel()
            mutableState.update { it.copy(avatar = null) }
            return
        }
        if (state.value.avatar?.url == url) return
        avatarLoad?.cancel()
        avatarLoad =
            viewModelScope.launch {
                val bytes = avatars.image(url) ?: return@launch
                mutableState.update { it.copy(avatar = AvatarImage(url, bytes)) }
            }
    }

    fun openAvatarMenu() = mutableState.update { it.copy(avatarMenu = true, avatarProblem = null) }

    fun dismissAvatarMenu() = mutableState.update { it.copy(avatarMenu = false) }

    /** 기기에서 정사각형 JPEG로 줄인 사진을 올린다. 실패하면 이유를 알리고 이전 사진을 그대로 둔다. */
    fun uploadAvatar(jpeg: ByteArray) = avatarAction(ProfileNotice.AVATAR_CHANGED) { avatars.upload(jpeg) }

    fun deleteAvatar() = avatarAction(ProfileNotice.AVATAR_DELETED) { avatars.delete() }

    /** 고른 사진을 열거나 줄이지 못했다(지원하지 않는 형식 등). */
    fun onAvatarUnreadable() = mutableState.update { it.copy(avatarMenu = false, avatarProblem = AvatarProblem.UNREADABLE) }

    fun dismissAvatarProblem() = mutableState.update { it.copy(avatarProblem = null) }

    private fun avatarAction(
        success: ProfileNotice,
        block: suspend () -> DomainResult<Unit>,
    ) {
        if (state.value.avatarBusy) return
        mutableState.update { it.copy(avatarBusy = true, avatarMenu = false, avatarProblem = null) }
        viewModelScope.launch {
            val result = block()
            mutableState.update {
                when (result) {
                    is DomainResult.Success -> it.copy(avatarBusy = false, notice = success)
                    is DomainResult.Failure -> it.copy(avatarBusy = false, avatarProblem = avatarProblemOf(result.error))
                }
            }
        }
    }

    private fun avatarProblemOf(error: DomainError): AvatarProblem =
        when {
            error == DomainError.Offline -> AvatarProblem.OFFLINE
            error is DomainError.Validation && error.code == ProfileAvatarRepository.TOO_LARGE -> AvatarProblem.TOO_LARGE
            error is DomainError.Validation && error.code == ProfileAvatarRepository.WRONG_TYPE -> AvatarProblem.UNREADABLE
            else -> AvatarProblem.FAILED
        }

    /** "내 정보" 줄을 눌러 시트를 연다. 입력 칸은 늘 저장된 값에서 시작해, 전에 고치다 닫은 값은 버린다. */
    fun openProfileSheet(sheet: ProfileSheet) {
        nicknameTracker.cancel()
        charsetHintJob?.cancel()
        nicknameEdited = false
        bodyEdited = false
        mutableState.update {
            it.copy(
                profileSheet = sheet,
                nickname = it.account.nickname.orEmpty(),
                nicknameError = null,
                nicknameCheck = null,
                nicknameCharsetHint = false,
                body = it.account.bodyForm(),
                bodyErrors = emptySet(),
            )
        }
    }

    /** 시트를 닫는다. 저장하지 않은 입력은 다음에 열 때 저장된 값으로 덮는다. */
    fun dismissProfileSheet() {
        nicknameTracker.cancel()
        mutableState.update { it.copy(profileSheet = null) }
    }

    /** 화면이 토스트를 띄웠다. */
    fun onNoticeShown() = mutableState.update { it.copy(notice = null) }

    fun onNicknameChange(value: String) {
        nicknameEdited = true
        // 길이를 벗어나면 저장을 누르기 전에 칸을 바로 오류로 보인다(S15P31E104-681). 시트를 연 직후 저장된 값에는 띄우지 않는다.
        mutableState.update { it.copy(nickname = value, nicknameError = liveNicknameError(value)) }
        // 지금 쓰는 닉네임(대소문자만 다른 것 포함)은 내 것이라 묻지 않는다.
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
                    mutableState.update {
                        it.copy(
                            nickname = normalized,
                            nicknameCheck = null,
                            // 저장하는 동안 다른 시트를 열었으면 그 시트는 그대로 둔다.
                            profileSheet = it.profileSheet.takeUnless { open -> open == ProfileSheet.NICKNAME },
                            notice = ProfileNotice.NICKNAME_SAVED,
                        )
                    }
                }

                is DomainResult.Failure -> {
                    onNicknameFailed(result.error)
                }
            }
        }
    }

    fun onHeightChange(value: String) = editBody(BodyError.HEIGHT) { it.copy(heightCm = bodyNumberText(value)) }

    fun onWeightChange(value: String) = editBody(BodyError.WEIGHT) { it.copy(weightKg = bodyNumberText(value)) }

    /** 성별은 셋 중 하나를 고른다. 넣지 않은 계정(null)은 아무것도 골라지지 않은 모양이고, "선택 안 함"을 고르면 그 값으로 저장한다. */
    fun onSexChange(value: Sex) = editBody(null) { it.copy(sex = value) }

    /** 체중 휠에서 고른 값을 바로 저장한다. 저장하면 011 체중 기록에 한 건이 남는다(019 FR-018). */
    fun saveWeight(value: String) {
        onWeightChange(value)
        saveBody()
    }

    /** 키 휠에서 고른 값을 바로 저장한다. 빈 값이면 키를 지운다(001 FR-005a). */
    fun saveHeight(value: String) {
        onHeightChange(value)
        saveBody()
    }

    /**
     * 저장된 값과 다른 칸만 저장한다. 시트가 열려 있으면 그 시트의 칸만 저장하고, 범위 밖 칸이 있으면 저장하지 않고 그 칸에 오류를 남긴다.
     * 저장에 성공하면 시트를 닫고 토스트를 낸다. 바뀐 것이 없으면 저장 없이 시트만 닫는다.
     */
    fun saveBody() {
        val current = state.value
        // 열린 시트의 칸만 범위를 본다. 다른 칸 값이 범위 밖이어도(예: 예전에 들어온 체중) 이 시트의 저장은 막지 않는다.
        val sheet = current.profileSheet
        val errors =
            current.body
                .errors()
                .filter { sheet == null || it == sheet.bodyError() }
                .toSet()
        if (errors.isNotEmpty()) {
            mutableState.update { it.copy(bodyErrors = errors) }
            return
        }
        val change = current.body.changeFrom(current.account).only(current.profileSheet)
        if (change.isEmpty) {
            mutableState.update { it.copy(profileSheet = null) }
            return
        }
        launchAction {
            when (val result = bodyWriter.save(change)) {
                is DomainResult.Success -> {
                    bodyEdited = false
                    // 저장하는 동안 다른 시트를 열었으면 그 시트는 그대로 둔다.
                    mutableState.update {
                        it.copy(profileSheet = it.profileSheet.takeUnless { open -> open == sheet }, notice = change.notice())
                    }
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
        mutableState.update { it.copy(body = edit(it.body), bodyErrors = it.bodyErrors - setOfNotNull(clears)) }
    }

    fun requestLogout() =
        mutableState.update { it.copy(logoutDialog = if (it.pendingCount > 0) LogoutDialog.UNSYNCED else LogoutDialog.CONFIRM) }

    /**
     * 로그아웃한다. 올리고 로그아웃(재시도 포함)은 저장소가 바로 한 번 보내고, 일시 장애로 못 올렸을 때만 실패를 돌려준다.
     * 실패하면 이유를 보여 주고 다시 시도·기기에 두고 로그아웃·취소를 고르게 한다. 보내는 동안은 키를 막고 진행 중으로 보여 준다.
     */
    fun logout(policy: UnsyncedPolicy) {
        if (state.value.busy) return
        mutableState.update { it.copy(logoutInProgress = policy) }
        launchAction {
            try {
                when (val result = auth.logout(policy)) {
                    is DomainResult.Success -> {
                        mutableState.update { it.copy(logoutDialog = null) }
                    }

                    is DomainResult.Failure -> {
                        mutableState.update { it.copy(logoutDialog = LogoutDialog.UPLOAD_FAILED, problem = problemOf(result.error)) }
                    }
                }
            } finally {
                mutableState.update { it.copy(logoutInProgress = null) }
            }
        }
    }

    /** 올리는 중에는 닫지 않는다. 닫아도 로그아웃이 이어져 화면이 갑자기 가입 화면으로 바뀐다. */
    fun dismissLogout() {
        if (state.value.logoutInProgress != null) return
        mutableState.update { it.copy(logoutDialog = null, problem = null) }
    }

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

// 사진 저장소를 넘기지 않은 화면(미리보기·데모)은 사진 없이 첫 글자 아바타만 쓴다.
private object NoAvatars : ProfileAvatarRepository {
    override suspend fun image(url: String): ByteArray? = null

    override suspend fun upload(jpeg: ByteArray): DomainResult<Unit> = DomainResult.Failure(DomainError.Offline)

    override suspend fun delete(): DomainResult<Unit> = DomainResult.Failure(DomainError.Offline)

    override suspend fun refresh(): DomainResult<Unit> = DomainResult.Success(Unit)
}
