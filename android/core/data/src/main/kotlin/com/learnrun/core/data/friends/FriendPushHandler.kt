package com.learnrun.core.data.friends

import com.learnrun.core.domain.friends.FriendPhrases
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 014 FCM data message 처리(T051, contracts/fcm-messages.md "앱 수신 처리" 1~6). 네트워크 호출 없이 형식 → 계정 → 로컬 수신 설정 →
 * 알림 권한 순서로 확인하고 통과하면 [FriendNotificationPublisher]로 띄운다. 요청 알림은 계정이 맞으면 표시 여부와 상관없이 친구 목록을
 * 갱신한다.
 */
@Singleton
class FriendPushHandler
    @Inject
    constructor(
        private val auth: AuthRepository,
        private val profiles: ProfileRepository,
        private val permissions: PermissionStateProvider,
        private val publisher: FriendNotificationPublisher,
        private val refresh: FriendsRefreshScheduler,
    ) {
        enum class Outcome {
            SHOWN,
            DROPPED_FORMAT,
            DROPPED_ACCOUNT,
            DROPPED_RECEIVE_OFF,
            DROPPED_PERMISSION,
        }

        suspend fun handle(data: Map<String, String>): Outcome {
            val message = parse(data) ?: return Outcome.DROPPED_FORMAT
            val session = auth.observeSession().first()
            if (session?.accountHint == null || session.accountHint != message.accountHint) return Outcome.DROPPED_ACCOUNT
            if (message.type != RUN_FINISHED) refresh.enqueue()
            if (message.type == RUN_FINISHED && !receiveEnabled()) return Outcome.DROPPED_RECEIVE_OFF
            val permission = permissions.refresh()
            val granted = !permission.notificationApplicable || permission.notification == GrantState.GRANTED
            if (!granted || !publisher.enabled) return Outcome.DROPPED_PERMISSION
            publisher.show(message.type, message.collapseKey, message.text)
            return Outcome.SHOWN
        }

        // 계정 DB가 아직 안 열렸으면(앱이 꺼진 상태에서 받음) 서버가 이미 거른 값을 믿는다.
        private suspend fun receiveEnabled(): Boolean =
            withTimeoutOrNull(PROFILE_TIMEOUT_MS) { profiles.observe().first().friendNotificationReceive } ?: true

        private class Message(
            val type: String,
            val accountHint: String,
            val collapseKey: String,
            val text: String,
        )

        private fun parse(data: Map<String, String>): Message? {
            if (data["schema"] != SCHEMA) return null
            val type = data["type"] ?: return null
            val phraseKey = data["phraseKey"] ?: return null
            if (phraseKey !in PHRASES[type].orEmpty()) return null
            val accountHint = data["accountHint"] ?: return null
            val nickname = data["nickname"]?.takeIf { it.isNotBlank() } ?: return null
            val minutes = data["minutes"]?.let { it.toIntOrNull() ?: return null }
            val text = FriendPhrases.notificationText(phraseKey, nickname, minutes) ?: return null
            // 같은 친구의 달리기 알림은 서버 collapse key와 같은 단위(닉네임)로 덮어쓰고, 요청 알림은 type마다 하나다.
            val collapseKey = if (type == RUN_FINISHED) "run/$nickname" else type
            return Message(type, accountHint, collapseKey, text)
        }

        companion object {
            const val SCHEMA = "1"
            const val RUN_FINISHED = "FRIEND_RUN_FINISHED"
            const val REQUEST_RECEIVED = "FRIEND_REQUEST_RECEIVED"
            const val REQUEST_ACCEPTED = "FRIEND_REQUEST_ACCEPTED"
            private const val PROFILE_TIMEOUT_MS = 2_000L

            private val PHRASES: Map<String, Set<String>> =
                mapOf(
                    RUN_FINISHED to setOf(FriendPhrases.RUN_FINISHED_TODAY, FriendPhrases.RUN_FINISHED),
                    REQUEST_RECEIVED to setOf(FriendPhrases.REQUEST_RECEIVED),
                    REQUEST_ACCEPTED to setOf(FriendPhrases.REQUEST_ACCEPTED),
                )

            fun isFriendType(type: String?): Boolean = type != null && type.startsWith("FRIEND_")
        }
    }
