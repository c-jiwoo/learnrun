package com.learnrun.feature.foundation.account

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.signup.NicknameError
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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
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
    fun `프로필은 계정에 저장된 닉네임·단계·체중을 보여 준다`() {
        val weight = ProfileWeight(kg = 70.2, recordedOn = LocalDate.of(2026, 10, 20), fromHealthConnect = true)
        val vm = viewModel()
        assertEquals("", vm.state.value.nickname)

        account.value = AccountSnapshot(nickname = "러너01", stage = 4, weight = weight)

        assertEquals("러너01", vm.state.value.nickname)
        assertEquals(4, vm.state.value.account.stage)
        assertEquals(weight, vm.state.value.account.weight)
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
    fun `닉네임은 2~12자로 정리해 프로필에 저장한다`() {
        val vm = viewModel()

        vm.onNicknameChange("가")
        vm.saveNickname()
        assertEquals(NicknameError.LENGTH, vm.state.value.nicknameError)
        assertTrue(profiles.patches.isEmpty())

        vm.onNicknameChange("  새   이름 ")
        vm.saveNickname()
        assertEquals(listOf(ProfilePatch(nickname = Patch.Set("새 이름"))), profiles.patches)
        assertTrue(vm.state.value.nicknameSaved)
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

    private class FakeSync : SyncCoordinator {
        val status = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))

        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = status
    }

    private class FakeProfiles : ProfileRepository {
        val patches = mutableListOf<ProfilePatch>()

        override fun observe(): Flow<UserProfile> = emptyFlow()

        override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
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
        var deletionRequests = 0
        val confirmedTokens = mutableListOf<String>()

        override fun observeSession(): Flow<Session?> = flowOf(Session(USER_ID, null))

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> = DomainResult.Failure(DomainError.Unavailable())

        override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> {
            logouts += policy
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
    }

    private companion object {
        val USER_ID = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    }
}
