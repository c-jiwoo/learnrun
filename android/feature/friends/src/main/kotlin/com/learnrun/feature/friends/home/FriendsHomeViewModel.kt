package com.learnrun.feature.friends.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendSharePromptPolicy
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.feature.friends.FriendMessages
import com.learnrun.feature.friends.FriendText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 친구 탭(T036). 화면은 Room 캐시([FriendRepository.observeHome])만 그리고, 들어올 때와 당겨서 새로고침할 때 서버에서 다시 받는다. 쓰기는
 * 온라인 전용이라 실패하면 문구 하나를 [messages]로 보낸다(research R10). 친구의 기록·스테이지는 다루지 않는다(spec FR-016).
 *
 * 수락 성공 직후와 탭 진입 refresh 뒤 [FriendSharePromptPolicy]로 첫 친구 질문을 정한다(T059, research R9). 요청한 사람은 수락 알림을
 * 누르거나 친구 탭을 다음에 열 때 refresh 뒤에 묻는다.
 */
@HiltViewModel
class FriendsHomeViewModel
    @Inject
    constructor(
        private val friends: FriendRepository,
        private val profiles: ProfileRepository,
        private val clock: Clock,
    ) : ViewModel() {
        val home: StateFlow<FriendsHome> =
            friends.observeHome().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FriendsHome.EMPTY)

        private val refreshingState = MutableStateFlow(false)
        val refreshing: StateFlow<Boolean> = refreshingState.asStateFlow()

        private val sharePromptState = MutableStateFlow(false)

        /** 첫 친구 질문을 띄울지. 답하면 false가 된다. */
        val sharePrompt: StateFlow<Boolean> = sharePromptState.asStateFlow()

        private val messageChannel = Channel<FriendText>(Channel.BUFFERED)
        val messages: Flow<FriendText> = messageChannel.receiveAsFlow()

        /** 탭에 들어올 때와 당겨서 새로고침할 때. 실패하면 캐시를 그대로 두고 문구를 보낸다. */
        fun refresh() {
            viewModelScope.launch {
                refreshingState.value = true
                report(friends.refresh())
                refreshingState.value = false
                checkSharePrompt()
            }
        }

        fun accept(requestId: Id) {
            viewModelScope.launch {
                val result = friends.accept(requestId)
                report(result)
                if (result is DomainResult.Success) checkSharePrompt()
            }
        }

        fun reject(requestId: Id) {
            viewModelScope.launch { report(friends.reject(requestId)) }
        }

        /** 친구 또는 받은 요청을 보낸 사람. 화면이 확인 dialog를 먼저 띄운다. */
        fun block(peerId: Id) {
            viewModelScope.launch { report(friends.block(peerId)) }
        }

        fun remove(peerId: Id) {
            viewModelScope.launch { report(friends.remove(peerId)) }
        }

        /** 첫 친구 질문의 답. 질문 시각과 공개 여부를 한 번의 profile patch로 저장한다. */
        fun answerSharePrompt(share: Boolean) {
            sharePromptState.value = false
            viewModelScope.launch {
                profiles.patch(
                    ProfilePatch(friendSharePromptedAt = Patch.Set(clock.now()), friendNotificationPublic = Patch.Set(share)),
                )
            }
        }

        /** 답하지 않고 닫았다. 시각을 남기지 않아 다음에 다시 묻는다. */
        fun dismissSharePrompt() {
            sharePromptState.value = false
        }

        private suspend fun checkSharePrompt() {
            if (sharePromptState.value) return
            val profile = profiles.observe().first()
            val friendCount =
                friends
                    .observeHome()
                    .first()
                    .friends.size
            when (FriendSharePromptPolicy.decide(profile.friendSharePromptedAt, friendCount, profile.friendNotificationPublic)) {
                FriendSharePromptPolicy.Decision.ASK -> sharePromptState.value = true
                FriendSharePromptPolicy.Decision.MARK_ONLY -> profiles.patch(ProfilePatch(friendSharePromptedAt = Patch.Set(clock.now())))
                FriendSharePromptPolicy.Decision.NONE -> Unit
            }
        }

        private suspend fun report(result: DomainResult<*>) {
            if (result is DomainResult.Failure) {
                messageChannel.send(FriendMessages.of(result.error, home.value.friendLimit))
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
