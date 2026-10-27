package com.learnrun.feature.friends.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.feature.friends.FriendMessages
import com.learnrun.feature.friends.FriendText
import com.learnrun.feature.friends.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 설정 > 친구(T038). 차단 목록 진입과 "친구 코드 다시 만들기"를 둔다. 이전 코드는 바로 무효가 된다(spec FR-009). 알림 토글 두 개는 US3(T058)에서
 * 더한다.
 */
@HiltViewModel
class FriendSettingsViewModel
    @Inject
    constructor(
        private val friends: FriendRepository,
    ) : ViewModel() {
        private val messageChannel = Channel<FriendText>(Channel.BUFFERED)
        val messages: Flow<FriendText> = messageChannel.receiveAsFlow()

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
    }
