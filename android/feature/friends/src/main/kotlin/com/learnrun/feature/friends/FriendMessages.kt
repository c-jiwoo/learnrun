package com.learnrun.feature.friends

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.friends.FriendErrorCodes

/** 화면에 한 번 보여 줄 문구. 문자열 리소스와 그 인자다. */
data class FriendText(
    @param:StringRes val id: Int,
    val args: List<Any> = emptyList(),
)

/**
 * 친구 저장소 오류를 화면 문구로 바꾼다(014 research R8 표). 서버 code는 [FriendErrorCodes]이고, 연결이 없으면 "인터넷에 연결하면 할 수 있어요"다
 * (research R10). 거절과 차단은 서버가 같은 code로 돌려주므로 화면도 구분하지 않는다.
 */
object FriendMessages {
    fun of(
        error: DomainError,
        friendLimit: Int,
    ): FriendText =
        when (error) {
            DomainError.Offline -> {
                FriendText(R.string.friends_error_offline)
            }

            is DomainError.Unavailable -> {
                if (error.retryAfter !=
                    null
                ) {
                    FriendText(R.string.friends_error_rate_limited)
                } else {
                    FriendText(R.string.friends_error_generic)
                }
            }

            is DomainError.Validation -> {
                byCode(error.code, friendLimit)
            }

            is DomainError.Conflict -> {
                byCode(error.code, friendLimit)
            }

            else -> {
                FriendText(R.string.friends_error_generic)
            }
        }

    private fun byCode(
        code: String,
        friendLimit: Int,
    ): FriendText =
        when (code) {
            FriendErrorCodes.FRIEND_CODE_NOT_FOUND -> FriendText(R.string.friends_error_code_not_found)
            FriendErrorCodes.OWN_FRIEND_CODE -> FriendText(R.string.friends_error_own_code)
            FriendErrorCodes.ALREADY_FRIENDS -> FriendText(R.string.friends_error_already_friends)
            FriendErrorCodes.FRIEND_REQUEST_ALREADY_SENT -> FriendText(R.string.friends_error_already_sent)
            FriendErrorCodes.PEER_BLOCKED_BY_ME -> FriendText(R.string.friends_error_blocked_by_me)
            FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED -> FriendText(R.string.friends_error_not_allowed)
            FriendErrorCodes.FRIEND_LIMIT_REACHED -> FriendText(R.string.friends_error_limit, listOf(friendLimit))
            FriendErrorCodes.PEER_FRIEND_LIMIT_REACHED -> FriendText(R.string.friends_error_peer_limit)
            FriendErrorCodes.FRIEND_REQUEST_NOT_FOUND -> FriendText(R.string.friends_error_request_not_found)
            FriendErrorCodes.VALIDATION_FAILED -> FriendText(R.string.friends_error_invalid_code)
            else -> FriendText(R.string.friends_error_generic)
        }
}

/** 화면 밖(Toast)에서 문구를 꺼낸다. */
fun Context.text(text: FriendText): String = getString(text.id, *text.args.toTypedArray())

@Composable
fun FriendText.resolve(): String = stringResource(id, *args.toTypedArray())
