package com.learnrun.feature.friends.add

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.FriendCodeFormat
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.friends.RequestSource
import com.learnrun.core.domain.friends.SendRequestOutcome
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.feature.friends.FriendMessages
import com.learnrun.feature.friends.FriendText
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.navigation.FriendsRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * @property input 입력칸 값. 소문자는 대문자로 바꿔 보여 준다.
 * @property result 마지막 요청 결과 문구(research R8). 성공·실패 모두 여기 둔다.
 * @property succeeded 요청을 보냈거나 바로 친구가 됐다.
 */
data class AddFriendState(
    val input: String = "",
    val sending: Boolean = false,
    val result: FriendText? = null,
    val succeeded: Boolean = false,
) {
    val canSend: Boolean get() = !sending && FriendCodeFormat.normalize(input) != null
}

/**
 * 친구 추가(T037). 8자 코드를 입력해 요청을 보낸다. 링크로 들어오면 nav 인자 `code`가 입력칸에 채워져 있고 요청 출처는 LINK다. 결과 문구는
 * research R8 표다.
 */
@HiltViewModel
class AddFriendViewModel
    @Inject
    constructor(
        private val friends: FriendRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        private val linked: String? = savedState.get<String>(FriendsRoutes.CODE_ARG)?.takeIf { it.isNotBlank() }

        // SC-001 측정(T068): 화면을 연 때부터 요청이 성공할 때까지. 코드·닉네임은 남기지 않는다.
        private val openedAtNanos = System.nanoTime()
        private val mutableState = MutableStateFlow(AddFriendState(input = linked?.uppercase().orEmpty()))
        val state: StateFlow<AddFriendState> = mutableState.asStateFlow()

        fun onInputChange(value: String) {
            // 화면 칸과 같은 필터(019 data-model "입력 필터"): 소문자는 대문자로, 하이픈·공백 등은 지우고 8자에서 자른다.
            mutableState.update {
                it.copy(input = InputFilters.friendCode(it.input, value) ?: it.input, result = null, succeeded = false)
            }
        }

        fun send() {
            val current = mutableState.value
            if (!current.canSend) return
            val source =
                if (linked != null &&
                    FriendCodeFormat.normalize(linked) == FriendCodeFormat.normalize(current.input)
                ) {
                    RequestSource.LINK
                } else {
                    RequestSource.MANUAL
                }
            mutableState.update { it.copy(sending = true, result = null) }
            viewModelScope.launch {
                val result = friends.sendRequest(current.input, source)
                mutableState.update {
                    when (result) {
                        is DomainResult.Success -> {
                            Log.i(TAG, "friend request sent source=$source elapsedMs=${(System.nanoTime() - openedAtNanos) / NANOS_PER_MS}")
                            it.copy(sending = false, result = result.value.message(), succeeded = true)
                        }

                        is DomainResult.Failure -> {
                            it.copy(
                                sending = false,
                                result = FriendMessages.of(result.error, FriendsHome.DEFAULT_FRIEND_LIMIT),
                                succeeded = false,
                            )
                        }
                    }
                }
            }
        }

        private fun SendRequestOutcome.message(): FriendText =
            when (this) {
                is SendRequestOutcome.Requested -> FriendText(R.string.friends_add_requested, listOf(request.nickname))
                is SendRequestOutcome.BecameFriends -> FriendText(R.string.friends_add_became_friends, listOf(friend.nickname))
            }

        private companion object {
            const val TAG = "LearnRunFriends"
            const val NANOS_PER_MS = 1_000_000L
        }
    }
