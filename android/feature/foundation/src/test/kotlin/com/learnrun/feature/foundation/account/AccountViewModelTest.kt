package com.learnrun.feature.foundation.account

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DataResetReceipt
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.NicknameAvailability
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfileAvatarRepository
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.signup.BodyError
import com.learnrun.feature.foundation.signup.NicknameCheck
import com.learnrun.feature.foundation.signup.NicknameError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    private val auth = FakeAuth()
    private val profiles = FakeProfiles()
    private val sync = FakeSync()
    private val account = MutableStateFlow(AccountSnapshot())

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = AccountViewModel(auth, profiles, sync, account)

    @Test
    fun `프로필은 계정에 저장된 닉네임·단계·키를 보여 준다`() {
        val vm = viewModel()
        assertEquals("", vm.state.value.nickname)

        account.value = AccountSnapshot(nickname = "러너01", stage = 4, heightCm = 172.5)

        assertEquals("러너01", vm.state.value.nickname)
        assertEquals(4, vm.state.value.account.stage)
        assertEquals(172.5, vm.state.value.account.heightCm)
    }

    @Test
    fun `닉네임을 고치는 중에는 저장된 닉네임이 다시 와도 입력을 덮지 않는다`() {
        account.value = AccountSnapshot(nickname = "러너01")
        val vm = viewModel()

        vm.onNicknameChange("러너02")
        account.value = AccountSnapshot(nickname = "러너01", stage = 2)

        assertEquals("러너02", vm.state.value.nickname)
        assertEquals(2, vm.state.value.account.stage)
    }

    @Test
    fun `닉네임 시트는 연 직후엔 오류가 없고, 고치다 길이를 벗어나면 바로 오류를 보인다`() {
        account.value = AccountSnapshot(nickname = "러너")
        val vm = viewModel()
        vm.openProfileSheet(ProfileSheet.NICKNAME)
        assertNull(vm.state.value.nicknameError)

        vm.onNicknameChange("러")
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)
        assertFalse(vm.state.value.nicknameSavable)

        vm.onNicknameChange("")
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)

        // 한글을 조합하는 중의 홑자모는 입력 중엔 오류로 띄우지 않는다. 저장은 여전히 꺼져 있다.
        vm.onNicknameChange("러너ㄱ")
        assertNull(vm.state.value.nicknameError)
        assertFalse(vm.state.value.nicknameSavable)

        vm.onNicknameChange("러너01")
        assertNull(vm.state.value.nicknameError)
    }

    @Test
    fun `닉네임은 2~12자로 정리해 프로필에 저장한다`() {
        val vm = viewModel()

        vm.onNicknameChange("가")
        vm.saveNickname()
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)
        assertTrue(profiles.patches.isEmpty())

        vm.onNicknameChange("  새   이름 ")
        vm.saveNickname()
        assertEquals(NicknameError.CHARSET, vm.state.value.nicknameError)
        assertTrue(profiles.patches.isEmpty())

        vm.onNicknameChange("  새이름 ")
        vm.saveNickname()
        assertEquals(listOf(ProfilePatch(nickname = Patch.Set("새이름"))), profiles.patches)
        assertEquals(ProfileNotice.NICKNAME_SAVED, vm.state.value.notice)
    }

    @Test
    fun `닉네임 시트는 저장된 닉네임으로 열고 저장에 성공하면 닫고 토스트를 한 번 낸다`() {
        account.value = AccountSnapshot(nickname = "러너01")
        val vm = viewModel()

        vm.openProfileSheet(ProfileSheet.NICKNAME)
        vm.onNicknameChange("러너0")
        vm.dismissProfileSheet()
        // 닫았다 다시 열면 고치던 값은 버리고 저장된 닉네임에서 시작한다.
        vm.openProfileSheet(ProfileSheet.NICKNAME)
        assertEquals("러너01", vm.state.value.nickname)
        assertEquals(ProfileSheet.NICKNAME, vm.state.value.profileSheet)

        vm.onNicknameChange("러너02")
        vm.saveNickname()

        assertNull(vm.state.value.profileSheet)
        assertEquals(ProfileNotice.NICKNAME_SAVED, vm.state.value.notice)
        vm.onNoticeShown()
        assertNull(vm.state.value.notice)
    }

    @Test
    fun `닉네임 저장에 실패하면 시트를 그대로 두고 토스트를 내지 않는다`() {
        account.value = AccountSnapshot(nickname = "러너01")
        var availability = NicknameAvailability.TAKEN
        val vm = AccountViewModel(auth, profiles, sync, account, nicknames = { DomainResult.Success(availability) })

        vm.openProfileSheet(ProfileSheet.NICKNAME)
        vm.onNicknameChange("러너02")
        vm.saveNickname()

        assertEquals(ProfileSheet.NICKNAME, vm.state.value.profileSheet)
        assertNull(vm.state.value.notice)

        // 저장소가 실패해도 시트를 두고 문제 대화상자로만 알린다.
        availability = NicknameAvailability.AVAILABLE
        profiles.failure = DomainError.Offline
        vm.onNicknameChange("러너03")
        vm.saveNickname()
        assertEquals(AccountProblem.OFFLINE, vm.state.value.problem)
        assertEquals(ProfileSheet.NICKNAME, vm.state.value.profileSheet)
        assertNull(vm.state.value.notice)
    }

    @Test
    fun `닉네임 저장 키는 저장된 값과 다르고 쓸 수 있다고 확인된 값일 때만 켠다`() {
        val saved = AccountSnapshot(nickname = "Runner01")
        val base = AccountUiState(account = saved, nickname = "Runner01")

        // 저장된 값 그대로다.
        assertFalse(base.nicknameSavable)
        // 확인 전이거나 확인 중이다.
        assertFalse(base.copy(nickname = "러너02").nicknameSavable)
        assertFalse(base.copy(nickname = "러너02", nicknameCheck = NicknameCheck.CHECKING).nicknameSavable)
        // 다른 사람이 쓰고 있다.
        assertFalse(base.copy(nickname = "러너02", nicknameCheck = NicknameCheck.TAKEN).nicknameSavable)
        // 글자 규칙에 맞지 않는다.
        assertFalse(base.copy(nickname = "곰", nicknameCheck = NicknameCheck.AVAILABLE).nicknameSavable)
        val available = base.copy(nickname = "러너02", nicknameCheck = NicknameCheck.AVAILABLE)
        assertFalse(available.copy(nicknameError = NicknameError.TAKEN).nicknameSavable)

        assertTrue(available.nicknameSavable)
        // 내 닉네임의 대소문자만 바꾼 값은 서버에 묻지 않아 확인 결과 없이 켠다.
        assertTrue(base.copy(nickname = "RUNNER01").nicknameSavable)
    }

    @Test
    fun `다른 사람이 쓰는 닉네임은 저장하지 않고, 지금 내 닉네임은 묻지 않는다`() {
        account.value = AccountSnapshot(nickname = "Runner01")
        val asked = mutableListOf<String>()
        val vm =
            AccountViewModel(auth, profiles, sync, account, nicknames = { nickname ->
                asked += nickname
                DomainResult.Success(NicknameAvailability.TAKEN)
            })

        vm.onNicknameChange("러너02")
        vm.saveNickname()
        assertEquals(NicknameError.TAKEN, vm.state.value.nicknameError)
        assertTrue(profiles.patches.isEmpty())

        // 대소문자만 바꾼 내 닉네임은 서버에 묻지 않고 저장한다.
        vm.onNicknameChange("RUNNER01")
        vm.saveNickname()
        assertEquals(listOf("러너02"), asked)
        assertEquals(listOf(ProfilePatch(nickname = Patch.Set("RUNNER01"))), profiles.patches)
    }

    @Test
    fun `닉네임 중복을 확인하지 못하면 저장하지 않고 연결 뒤 다시 하라고 알린다`() {
        account.value = AccountSnapshot(nickname = "러너01")
        var result: DomainResult<NicknameAvailability> = DomainResult.Failure(DomainError.Offline)
        val vm = AccountViewModel(auth, profiles, sync, account, nicknames = { result })

        vm.onNicknameChange("러너02")
        vm.saveNickname()
        assertEquals(AccountProblem.NICKNAME_UNCHECKED, vm.state.value.problem)
        assertTrue(profiles.patches.isEmpty())
        assertNull(vm.state.value.notice)

        // 연결되면 다시 확인하고 저장한다.
        vm.dismissProblem()
        result = DomainResult.Success(NicknameAvailability.AVAILABLE)
        vm.saveNickname()
        assertEquals(listOf(ProfilePatch(nickname = Patch.Set("러너02"))), profiles.patches)
        assertNull(vm.state.value.problem)
    }

    private val bodySaves = mutableListOf<ProfileBodyChange>()
    private var bodyResult: DomainResult<Unit> = DomainResult.Success(Unit)

    // 채워 두면 저장이 이 값을 받을 때까지 멈춘다. 저장 중에 다른 시트를 여는 경우를 본다.
    private var bodyGate: CompletableDeferred<Unit>? = null

    private fun bodyViewModel() =
        AccountViewModel(auth, profiles, sync, account) { change ->
            bodySaves += change
            bodyGate?.await()
            bodyResult
        }

    private val savedBody = AccountSnapshot(heightCm = 170.0, sex = Sex.FEMALE)

    @Test
    fun `개인 정보 칸은 계정에 저장된 키·성별로 채운다`() {
        val vm = bodyViewModel()

        account.value = savedBody

        assertEquals(ProfileBodyForm(heightCm = "170.0", sex = Sex.FEMALE), vm.state.value.body)
    }

    @Test
    fun `개인 정보는 저장된 값과 다른 칸만 저장한다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.SEX)
        vm.onSexChange(Sex.UNSPECIFIED)
        vm.saveBody()

        assertEquals(listOf(ProfileBodyChange(sex = Patch.Set(Sex.UNSPECIFIED))), bodySaves)
        assertEquals(ProfileNotice.SEX_SAVED, vm.state.value.notice)
        assertNull(vm.state.value.profileSheet)
    }

    @Test
    fun `성별을 넣지 않은 계정은 시트에서도 비어 있고 다른 칸을 저장해도 비운 채로 둔다`() {
        account.value = AccountSnapshot(heightCm = 172.0)
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.SEX)
        assertNull(vm.state.value.body.sex)
        vm.dismissProfileSheet()

        vm.openProfileSheet(ProfileSheet.WEIGHT)
        vm.saveWeight("70.0")

        assertEquals(listOf(ProfileBodyChange(weightKg = 70.0)), bodySaves)
        assertNull(vm.state.value.body.sex)
    }

    @Test
    fun `시트에서는 그 시트의 칸만 저장한다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.WEIGHT)
        // 시트를 연 사이 다른 기기에서 키가 바뀌어도 이 기기 값으로 되돌리지 않는다.
        vm.onHeightChange("180.0")
        vm.saveWeight("72.5")

        assertEquals(listOf(ProfileBodyChange(weightKg = 72.5)), bodySaves)
        assertEquals(ProfileNotice.WEIGHT_SAVED, vm.state.value.notice)
    }

    @Test
    fun `키를 고르면 바로 저장하고 지우기를 누르면 지웠다고 알린다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.HEIGHT)
        vm.saveHeight("175.0")
        assertEquals(listOf(ProfileBodyChange(heightCm = Patch.Set(175.0))), bodySaves)
        assertEquals(ProfileNotice.HEIGHT_SAVED, vm.state.value.notice)
        assertNull(vm.state.value.profileSheet)
        vm.onNoticeShown()

        vm.openProfileSheet(ProfileSheet.HEIGHT)
        vm.saveHeight("")
        assertEquals(ProfileBodyChange(heightCm = Patch.Set(null)), bodySaves.last())
        assertEquals(ProfileNotice.HEIGHT_CLEARED, vm.state.value.notice)
    }

    @Test
    fun `다른 칸이 범위 밖이어도 열린 시트의 칸은 저장한다`() {
        // 예전에 들어온 체중이 범위(30~200kg) 밖이어도 키 저장을 막지 않는다.
        account.value = savedBody.copy(weightKg = 210.0)
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.HEIGHT)
        vm.saveHeight("175.0")

        assertEquals(listOf(ProfileBodyChange(heightCm = Patch.Set(175.0))), bodySaves)
        assertEquals(ProfileNotice.HEIGHT_SAVED, vm.state.value.notice)
        assertTrue(
            vm.state.value.bodyErrors
                .isEmpty(),
        )
    }

    @Test
    fun `저장하는 동안 다른 시트를 열면 저장이 끝나도 새 시트는 닫지 않는다`() {
        account.value = savedBody.copy(weightKg = 70.0)
        val gate = CompletableDeferred<Unit>()
        bodyGate = gate
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.WEIGHT)
        vm.saveWeight("72.0")
        vm.openProfileSheet(ProfileSheet.NICKNAME)
        gate.complete(Unit)

        assertEquals(listOf(ProfileBodyChange(weightKg = 72.0)), bodySaves)
        assertEquals(ProfileNotice.WEIGHT_SAVED, vm.state.value.notice)
        assertEquals(ProfileSheet.NICKNAME, vm.state.value.profileSheet)
    }

    @Test
    fun `휠에서 저장된 값 그대로 확인하면 저장하지 않고 시트만 닫는다`() {
        account.value = savedBody.copy(weightKg = 70.0)
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.WEIGHT)
        vm.saveWeight("70.0")

        assertTrue(bodySaves.isEmpty())
        assertNull(vm.state.value.profileSheet)
        assertNull(vm.state.value.notice)
    }

    @Test
    fun `키를 그대로 두면 0_1cm보다 잘게 저장된 값도 다시 저장하지 않는다`() {
        account.value = savedBody.copy(heightCm = 172.25)
        val vm = bodyViewModel()
        assertEquals("172.3", vm.state.value.body.heightCm)

        vm.onHeightChange("172.3")
        vm.onSexChange(Sex.MALE)
        vm.saveBody()

        assertEquals(listOf(ProfileBodyChange(sex = Patch.Set(Sex.MALE))), bodySaves)
    }

    @Test
    fun `키를 비우면 지운다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.onHeightChange("")
        vm.saveBody()

        assertEquals(listOf(ProfileBodyChange(heightCm = Patch.Set(null))), bodySaves)
    }

    @Test
    fun `범위 밖 키는 저장하지 않고 오류를 보인다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.onHeightChange("99")
        vm.saveBody()

        assertEquals(setOf(BodyError.HEIGHT), vm.state.value.bodyErrors)
        assertTrue(bodySaves.isEmpty())

        vm.onHeightChange("180.5")
        assertTrue(
            vm.state.value.bodyErrors
                .isEmpty(),
        )
    }

    @Test
    fun `체중을 휠로 바꿔 저장하면 새 체중 기록 한 건만 남긴다`() {
        account.value = savedBody.copy(weightKg = 70.0)
        val vm = bodyViewModel()
        assertEquals("70.0", vm.state.value.body.weightKg)

        vm.onWeightChange("72.5")
        vm.saveBody()

        assertEquals(listOf(ProfileBodyChange(weightKg = 72.5)), bodySaves)
        assertEquals(ProfileNotice.WEIGHT_SAVED, vm.state.value.notice)
    }

    @Test
    fun `Health Connect 체중은 0_1kg로 보이고 그대로 두면 다시 기록하지 않는다`() {
        account.value = savedBody.copy(weightKg = 70.1234)
        val vm = bodyViewModel()
        assertEquals("70.1", vm.state.value.body.weightKg)

        vm.onWeightChange("70.1")
        vm.onSexChange(Sex.MALE)
        vm.saveBody()

        assertEquals(listOf(ProfileBodyChange(sex = Patch.Set(Sex.MALE))), bodySaves)
    }

    @Test
    fun `범위 밖 체중은 저장하지 않고 오류를 보인다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.onWeightChange("201")
        vm.saveBody()

        assertEquals(setOf(BodyError.WEIGHT), vm.state.value.bodyErrors)
        assertTrue(bodySaves.isEmpty())
    }

    private val avatars = FakeAvatars()

    private fun avatarViewModel() = AccountViewModel(auth, profiles, sync, account, avatars = avatars)

    @Test
    fun `사진 주소가 있으면 사진을 받아 보이고 지우면 첫 글자로 돌아간다`() {
        val vm = avatarViewModel()
        assertEquals(1, avatars.refreshes)
        assertNull(vm.state.value.avatar)

        account.value = AccountSnapshot(nickname = "러너", avatarUrl = "/api/v1/me/avatar?v=1")
        assertEquals(
            "/api/v1/me/avatar?v=1",
            vm.state.value.avatar
                ?.url,
        )

        account.value = AccountSnapshot(nickname = "러너")
        assertNull(vm.state.value.avatar)
    }

    @Test
    fun `사진 올리기에 실패하면 이유를 알리고 이전 사진을 둔다`() {
        account.value = AccountSnapshot(nickname = "러너", avatarUrl = "/api/v1/me/avatar?v=1")
        val vm = avatarViewModel()
        vm.openAvatarMenu()

        avatars.uploadResult = DomainResult.Failure(DomainError.Offline)
        vm.uploadAvatar(byteArrayOf(1))
        assertEquals(AvatarProblem.OFFLINE, vm.state.value.avatarProblem)
        assertNull(vm.state.value.notice)
        assertTrue(!vm.state.value.avatarMenu)
        assertEquals(
            "/api/v1/me/avatar?v=1",
            vm.state.value.avatar
                ?.url,
        )

        avatars.uploadResult = DomainResult.Failure(DomainError.Validation(ProfileAvatarRepository.TOO_LARGE))
        vm.uploadAvatar(byteArrayOf(1))
        assertEquals(AvatarProblem.TOO_LARGE, vm.state.value.avatarProblem)

        avatars.uploadResult = DomainResult.Success(Unit)
        vm.uploadAvatar(byteArrayOf(2))
        assertNull(vm.state.value.avatarProblem)
        assertEquals(3, avatars.uploads)
        assertEquals(ProfileNotice.AVATAR_CHANGED, vm.state.value.notice)
    }

    @Test
    fun `사진을 지우면 지웠다고 알린다`() {
        account.value = AccountSnapshot(nickname = "러너", avatarUrl = "/api/v1/me/avatar?v=1")
        val vm = avatarViewModel()

        vm.deleteAvatar()

        assertEquals(ProfileNotice.AVATAR_DELETED, vm.state.value.notice)
    }

    @Test
    fun `열 수 없는 사진은 올리지 않고 알린다`() {
        val vm = avatarViewModel()

        vm.onAvatarUnreadable()

        assertEquals(AvatarProblem.UNREADABLE, vm.state.value.avatarProblem)
        assertEquals(0, avatars.uploads)
    }

    @Test
    fun `바꾼 칸이 없으면 저장하지 않는다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.saveBody()

        assertTrue(bodySaves.isEmpty())
    }

    @Test
    fun `개인 정보를 고치는 중에는 저장된 값이 다시 와도 입력을 덮지 않는다`() {
        account.value = savedBody
        val vm = bodyViewModel()

        vm.onHeightChange("168")
        account.value = savedBody.copy(stage = 3)

        assertEquals("168", vm.state.value.body.heightCm)
    }

    @Test
    fun `개인 정보 저장에 실패하면 문제를 알리고 저장됨을 보이지 않는다`() {
        account.value = savedBody
        bodyResult = DomainResult.Failure(DomainError.Offline)
        val vm = bodyViewModel()

        vm.openProfileSheet(ProfileSheet.HEIGHT)
        vm.saveHeight("171")

        assertEquals(AccountProblem.OFFLINE, vm.state.value.problem)
        assertNull(vm.state.value.notice)
        // 시트를 닫지 않아 다시 고를 수 있다.
        assertEquals(ProfileSheet.HEIGHT, vm.state.value.profileSheet)
    }

    @Test
    fun `미반영 기록이 없으면 확인만 받고 로그아웃한다`() {
        val vm = viewModel()

        vm.requestLogout()
        assertEquals(LogoutDialog.CONFIRM, vm.state.value.logoutDialog)
        vm.logout(UnsyncedPolicy.UPLOAD_FIRST)

        assertEquals(listOf(UnsyncedPolicy.UPLOAD_FIRST), auth.logouts)
        assertNull(vm.state.value.logoutDialog)
    }

    @Test
    fun `미반영 기록이 있으면 올린 뒤 로그아웃과 기기 보관을 고르게 한다`() {
        sync.status.value = SyncStatus(SyncPhase.WAITING, pendingCount = 2, lastSucceededAt = null, lastError = null)
        val vm = viewModel()

        vm.requestLogout()
        assertEquals(LogoutDialog.UNSYNCED, vm.state.value.logoutDialog)

        vm.logout(UnsyncedPolicy.KEEP_LOCAL)
        assertEquals(listOf(UnsyncedPolicy.KEEP_LOCAL), auth.logouts)
    }

    @Test
    fun `올리지 못하면 다시 시도하거나 기기에 두고 로그아웃하게 한다`() {
        sync.status.value = SyncStatus(SyncPhase.WAITING, pendingCount = 1, lastSucceededAt = null, lastError = null)
        auth.logoutFailure = DomainError.Offline
        val vm = viewModel()

        vm.requestLogout()
        vm.logout(UnsyncedPolicy.UPLOAD_FIRST)

        assertEquals(LogoutDialog.UPLOAD_FAILED, vm.state.value.logoutDialog)
        assertEquals(AccountProblem.OFFLINE, vm.state.value.problem)

        vm.logout(UnsyncedPolicy.KEEP_LOCAL)
        assertEquals(listOf(UnsyncedPolicy.UPLOAD_FIRST, UnsyncedPolicy.KEEP_LOCAL), auth.logouts)
        assertNull(vm.state.value.logoutDialog)
    }

    @Test
    fun `다시 시도는 바로 올리기를 다시 부르고 올리는 동안 키를 막는다`() {
        sync.status.value = SyncStatus(SyncPhase.RETRY_SCHEDULED, pendingCount = 1, lastSucceededAt = null, lastError = null)
        auth.logoutFailure = DomainError.Offline
        val vm = viewModel()
        vm.requestLogout()
        vm.logout(UnsyncedPolicy.UPLOAD_FIRST)
        assertEquals(LogoutDialog.UPLOAD_FAILED, vm.state.value.logoutDialog)

        val gate = CompletableDeferred<Unit>()
        auth.logoutGate = gate
        vm.logout(UnsyncedPolicy.UPLOAD_FIRST)

        assertEquals(listOf(UnsyncedPolicy.UPLOAD_FIRST, UnsyncedPolicy.UPLOAD_FIRST), auth.logouts)
        assertTrue(vm.state.value.busy)
        assertEquals(UnsyncedPolicy.UPLOAD_FIRST, vm.state.value.logoutInProgress)
        assertNull(vm.state.value.problem)
        // 올리는 동안 다시 누르거나 닫아도 아무것도 하지 않는다.
        vm.logout(UnsyncedPolicy.KEEP_LOCAL)
        vm.dismissLogout()
        assertEquals(2, auth.logouts.size)
        assertEquals(LogoutDialog.UPLOAD_FAILED, vm.state.value.logoutDialog)

        gate.complete(Unit)

        assertNull(vm.state.value.logoutDialog)
        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.logoutInProgress)
    }

    @Test
    fun `다시 시도도 실패하면 이유를 바꿔 보여 주고 기기에 두고 로그아웃할 수 있다`() {
        sync.status.value = SyncStatus(SyncPhase.RETRY_SCHEDULED, pendingCount = 1, lastSucceededAt = null, lastError = null)
        auth.logoutFailure = DomainError.Offline
        val vm = viewModel()
        vm.requestLogout()
        vm.logout(UnsyncedPolicy.UPLOAD_FIRST)
        assertEquals(AccountProblem.OFFLINE, vm.state.value.problem)

        auth.logoutFailure = DomainError.Unavailable()
        vm.logout(UnsyncedPolicy.UPLOAD_FIRST)

        assertEquals(LogoutDialog.UPLOAD_FAILED, vm.state.value.logoutDialog)
        assertEquals(AccountProblem.SERVER_UNAVAILABLE, vm.state.value.problem)
        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.logoutInProgress)

        vm.logout(UnsyncedPolicy.KEEP_LOCAL)
        assertEquals(
            listOf(UnsyncedPolicy.UPLOAD_FIRST, UnsyncedPolicy.UPLOAD_FIRST, UnsyncedPolicy.KEEP_LOCAL),
            auth.logouts,
        )
        assertNull(vm.state.value.logoutDialog)
    }

    @Test
    fun `계정 삭제는 두 번 확인한 뒤에만 확정한다`() {
        val vm = viewModel()

        vm.startDeletion()
        assertEquals(DeletionStep.FIRST_CONFIRM, vm.state.value.deletionStep)
        assertEquals(0, auth.deletionRequests)

        vm.confirmDeletionFirst()
        assertEquals(DeletionStep.FINAL_CONFIRM, vm.state.value.deletionStep)
        assertEquals(1, auth.deletionRequests)
        assertTrue(auth.confirmedTokens.isEmpty())

        // 모두 지워진다는 확인을 체크하기 전에는 확정하지 않는다.
        vm.confirmDeletionFinal()
        assertTrue(auth.confirmedTokens.isEmpty())

        vm.acknowledgeDeletion(true)
        vm.confirmDeletionFinal()
        assertEquals(listOf("confirm-token"), auth.confirmedTokens)
        assertNull(vm.state.value.deletionStep)
    }

    @Test
    fun `첫 삭제 확인에서 로그아웃만 하기를 고르면 삭제를 멈추고 로그아웃 확인을 띄운다`() {
        val vm = viewModel()

        vm.startDeletion()
        vm.logoutInsteadOfDeletion()

        assertNull(vm.state.value.deletionStep)
        assertEquals(LogoutDialog.CONFIRM, vm.state.value.logoutDialog)
        assertEquals(0, auth.deletionRequests)
    }

    @Test
    fun `두 번째 확인에서 취소하면 삭제하지 않는다`() {
        val vm = viewModel()

        vm.startDeletion()
        vm.confirmDeletionFirst()
        vm.dismissDeletion()

        assertNull(vm.state.value.deletionStep)
        assertTrue(auth.confirmedTokens.isEmpty())
    }

    @Test
    fun `기록 초기화는 두 번 확인하고 체크한 뒤에만 확정하고 성공하면 온보딩 이동 신호를 낸다`() {
        val vm = viewModel()

        vm.startDataReset()
        assertEquals(DataResetStep.FIRST_CONFIRM, vm.state.value.dataResetStep)
        assertEquals(0, auth.resetRequests)

        vm.confirmDataResetFirst()
        assertEquals(DataResetStep.FINAL_CONFIRM, vm.state.value.dataResetStep)
        assertEquals(1, auth.resetRequests)

        // 체크하기 전에는 확정하지 않는다.
        vm.confirmDataResetFinal()
        assertTrue(auth.resetTokens.isEmpty())

        vm.acknowledgeDataReset(true)
        vm.confirmDataResetFinal()
        assertEquals(listOf("reset-token"), auth.resetTokens)
        assertNull(vm.state.value.dataResetStep)
        assertTrue(vm.state.value.dataResetCompleted)
        // 계정 삭제 토큰은 쓰지 않는다.
        assertTrue(auth.confirmedTokens.isEmpty())

        vm.onDataResetHandled()
        assertEquals(false, vm.state.value.dataResetCompleted)
    }

    @Test
    fun `오프라인이면 기록 초기화 첫 확인에서 멈추고 연결 안내를 보인다`() {
        auth.resetRequestFailure = DomainError.Offline
        val vm = viewModel()

        vm.startDataReset()
        vm.confirmDataResetFirst()

        assertNull(vm.state.value.dataResetStep)
        assertEquals(AccountProblem.OFFLINE, vm.state.value.problem)
        assertTrue(auth.resetTokens.isEmpty())
    }

    @Test
    fun `기록 초기화 확정이 실패하면 처음 확인부터 다시 하고 완료 신호를 내지 않는다`() {
        auth.resetConfirmFailure = DomainError.Validation("DATA_RESET_CONFIRMATION_INVALID")
        val vm = viewModel()

        vm.startDataReset()
        vm.confirmDataResetFirst()
        vm.acknowledgeDataReset(true)
        vm.confirmDataResetFinal()

        assertNull(vm.state.value.dataResetStep)
        assertEquals(AccountProblem.UNKNOWN, vm.state.value.problem)
        assertEquals(false, vm.state.value.dataResetCompleted)

        // 다시 시작하면 체크가 풀려 있고 새 확인 토큰을 받는다.
        vm.startDataReset()
        assertEquals(false, vm.state.value.dataResetAcknowledged)
        vm.confirmDataResetFirst()
        assertEquals(2, auth.resetRequests)
    }

    @Test
    fun `기록 초기화 두 번째 확인에서 취소하면 초기화하지 않는다`() {
        val vm = viewModel()

        vm.startDataReset()
        vm.confirmDataResetFirst()
        vm.acknowledgeDataReset(true)
        vm.dismissDataReset()

        assertNull(vm.state.value.dataResetStep)
        assertTrue(auth.resetTokens.isEmpty())
    }

    private class FakeSync : SyncCoordinator {
        val status = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))

        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = status
    }

    private class FakeProfiles : ProfileRepository {
        val patches = mutableListOf<ProfilePatch>()
        var failure: DomainError? = null

        override fun observe(): Flow<UserProfile> = emptyFlow()

        override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
            failure?.let { return DomainResult.Failure(it) }
            patches += patch
            return DomainResult.Success(UserProfile.initial(USER_ID))
        }

        override suspend fun reserveChange(input: GoalChangeInput): DomainResult<GoalChangeReservation> =
            DomainResult.Failure(DomainError.Unavailable())

        override suspend fun cancelChange(id: Id): DomainResult<Unit> = DomainResult.Failure(DomainError.Unavailable())
    }

    private class FakeAuth : AuthRepository {
        val logouts = mutableListOf<UnsyncedPolicy>()
        var logoutFailure: DomainError? = null

        // 값이 있으면 로그아웃 응답을 이 값이 끝날 때까지 미룬다. 올리는 동안의 화면 상태를 본다.
        var logoutGate: CompletableDeferred<Unit>? = null
        var deletionRequests = 0
        val confirmedTokens = mutableListOf<String>()
        var resetRequests = 0
        val resetTokens = mutableListOf<String>()
        var resetRequestFailure: DomainError? = null
        var resetConfirmFailure: DomainError? = null

        override fun observeSession(): Flow<Session?> = flowOf(Session(USER_ID, null))

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> = DomainResult.Failure(DomainError.Unavailable())

        override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> {
            logouts += policy
            logoutGate?.await()
            logoutFailure?.let {
                logoutFailure = null
                return DomainResult.Failure(it)
            }
            return DomainResult.Success(Unit)
        }

        override suspend fun requestDeletion(): DomainResult<DeletionChallenge> {
            deletionRequests += 1
            return DomainResult.Success(DeletionChallenge("confirm-token", Instant.EPOCH))
        }

        override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> {
            confirmedTokens += token
            return DomainResult.Success(DeletionReceipt(Instant.EPOCH, Instant.EPOCH))
        }

        override suspend fun requestDataReset(): DomainResult<DeletionChallenge> {
            resetRequests += 1
            resetRequestFailure?.let { return DomainResult.Failure(it) }
            return DomainResult.Success(DeletionChallenge("reset-token", Instant.EPOCH))
        }

        override suspend fun confirmDataReset(token: String): DomainResult<DataResetReceipt> {
            resetConfirmFailure?.let { return DomainResult.Failure(it) }
            resetTokens += token
            return DomainResult.Success(DataResetReceipt(Instant.EPOCH))
        }
    }

    private companion object {
        val USER_ID = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    }
}

private class FakeAvatars : ProfileAvatarRepository {
    var refreshes = 0
    var uploads = 0
    var uploadResult: DomainResult<Unit> = DomainResult.Success(Unit)

    override suspend fun image(url: String): ByteArray = url.toByteArray()

    override suspend fun upload(jpeg: ByteArray): DomainResult<Unit> {
        uploads++
        return uploadResult
    }

    override suspend fun delete(): DomainResult<Unit> = DomainResult.Success(Unit)

    override suspend fun refresh(): DomainResult<Unit> {
        refreshes++
        return DomainResult.Success(Unit)
    }
}
