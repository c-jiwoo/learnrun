package com.learnrun.feature.friends.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.friends.FriendMessages
import com.learnrun.feature.friends.FriendText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 친구 탭(T036). 화면은 Room 캐시([FriendRepository.observeHome])만 그리고, 들어올 때와 당겨서 새로고침할 때 서버에서 다시 받는다. 쓰기는
 * 온라인 전용이라 실패하면 문구 하나를 [messages]로 보낸다(research R10). 친구의 기록·스테이지는 다루지 않는다(spec FR-016).
 */
@HiltViewModel
class FriendsHomeViewModel
    @Inject
    constructor(
        private val friends: FriendRepository,
    ) : ViewModel() {
        val home: StateFlow<FriendsHome> =
            friends.observeHome().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FriendsHome.EMPTY)

        private val refreshingState = MutableStateFlow(false)
        val refreshing: StateFlow<Boolean> = refreshingState.asStateFlow()

        private val messageChannel = Channel<FriendText>(Channel.BUFFERED)
        val messages: Flow<FriendText> = messageChannel.receiveAsFlow()

        /** 탭에 들어올 때와 당겨서 새로고침할 때. 실패하면 캐시를 그대로 두고 문구를 보낸다. */
        fun refresh() {
            viewModelScope.launch {
                refreshingState.value = true
                report(friends.refresh())
                refreshingState.value = false
            }
        }

        fun accept(requestId: Id) {
            viewModelScope.launch { report(friends.accept(requestId)) }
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

        private suspend fun report(result: DomainResult<*>) {
            if (result is DomainResult.Failure) {
                messageChannel.send(FriendMessages.of(result.error, home.value.friendLimit))
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
