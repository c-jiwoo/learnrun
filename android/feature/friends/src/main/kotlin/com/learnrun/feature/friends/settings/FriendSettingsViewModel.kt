package com.learnrun.feature.friends.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.FriendNotificationChannelState
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.feature.friends.FriendMessages
import com.learnrun.feature.friends.FriendText
import com.learnrun.feature.friends.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 설정 > 친구 화면 상태. 두 토글 기본값은 알리기 꺼짐·받기 켜짐이다(spec FR-019). */
data class FriendSettingsState(
    val sharePublic: Boolean = false,
    val receive: Boolean = true,
    // 알림 권한이 없거나 `friends` 채널이 꺼져 있다. 수신 항목 옆에 안내와 OS 설정 이동을 보인다(spec FR-022).
    val receiveBlocked: Boolean = false,
)

/**
 * 설정 > 친구(T038·T058). 두 토글은 001 profile patch로 저장해 오프라인에서도 바로 반영되고 다른 기기에도 간다(research R9). 차단 목록 진입과
 * "친구 코드 다시 만들기"도 둔다. 이전 코드는 바로 무효가 된다(spec FR-009).
 */
@HiltViewModel
class FriendSettingsViewModel
    @Inject
    constructor(
        private val friends: FriendRepository,
        private val profiles: ProfileRepository,
        private val permissions: PermissionStateProvider,
        private val channel: FriendNotificationChannelState,
    ) : ViewModel() {
        private val blocked = MutableStateFlow(false)

        val state: StateFlow<FriendSettingsState> =
            combine(profiles.observe(), blocked) { profile, receiveBlocked ->
                FriendSettingsState(profile.friendNotificationPublic, profile.friendNotificationReceive, receiveBlocked)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FriendSettingsState())

        private val messageChannel = Channel<FriendText>(Channel.BUFFERED)
        val messages: Flow<FriendText> = messageChannel.receiveAsFlow()

        /** 화면에 들어올 때와 OS 설정에서 돌아올 때 권한·채널 상태를 다시 읽는다. */
        fun resume() {
            viewModelScope.launch {
                val permission = permissions.refresh()
                val granted = !permission.notificationApplicable || permission.notification == GrantState.GRANTED
                blocked.value = !granted || !channel.enabled()
            }
        }

        fun setSharePublic(enabled: Boolean) {
            viewModelScope.launch { profiles.patch(ProfilePatch(friendNotificationPublic = Patch.Set(enabled))) }
        }

        fun setReceive(enabled: Boolean) {
            viewModelScope.launch { profiles.patch(ProfilePatch(friendNotificationReceive = Patch.Set(enabled))) }
        }

        fun reissueCode() {
            viewModelScope.launch {
                val result = friends.reissueCode()
                messageChannel.send(
                    when (result) {
                        is DomainResult.Success -> FriendText(R.string.friends_reissued)
                        is DomainResult.Failure -> FriendMessages.of(result.error, FriendsHome.DEFAULT_FRIEND_LIMIT)
                    },
                )
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
