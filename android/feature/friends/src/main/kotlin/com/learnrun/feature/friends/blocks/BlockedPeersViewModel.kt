package com.learnrun.feature.friends.blocks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.BlockedPeer
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.friends.FriendMessages
import com.learnrun.feature.friends.FriendText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 설정 > 친구 > 차단 목록(T038). 들어올 때 서버에서 다시 받고, 해제하면 목록에서 바로 뺀다. 친구 관계는 되살아나지 않는다(spec FR-005). */
@HiltViewModel
class BlockedPeersViewModel
    @Inject
    constructor(
        private val friends: FriendRepository,
    ) : ViewModel() {
        val blocks: StateFlow<List<BlockedPeer>> =
            friends.observeBlocks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

        private val messageChannel = Channel<FriendText>(Channel.BUFFERED)
        val messages: Flow<FriendText> = messageChannel.receiveAsFlow()

        fun refresh() {
            viewModelScope.launch { report(friends.refreshBlocks()) }
        }

        fun unblock(peerId: Id) {
            viewModelScope.launch { report(friends.unblock(peerId)) }
        }

        private suspend fun report(result: DomainResult<*>) {
            if (result is DomainResult.Failure) {
                messageChannel.send(FriendMessages.of(result.error, FriendsHome.DEFAULT_FRIEND_LIMIT))
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
