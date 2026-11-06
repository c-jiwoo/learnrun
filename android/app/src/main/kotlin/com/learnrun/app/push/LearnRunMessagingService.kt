package com.learnrun.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.learnrun.core.data.friends.FriendPushHandler
import com.learnrun.core.data.friends.push.PushTokenRegistrar
import com.learnrun.core.data.weeklyreport.WeeklyReportPushHandler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * FCM 수신(T076, contracts/fcm-messages.md "앱 수신 처리"). `type`이 `FRIEND_`로 시작하면 [FriendPushHandler]로, 018
 * `WEEKLY_REPORT_READY`면 [WeeklyReportPushHandler]로 넘기고 그 밖은 무시한다.
 * `onNewToken`은 [PushTokenRegistrar]로 바로 등록을 시도하고, 실패하면 다음 앱 시작 때 다시 보낸다.
 *
 * FCM은 `onMessageReceived`가 끝나면 서비스를 정리할 수 있어, 처리(네트워크 없음)가 끝날 때까지 이 쓰레드에서 기다린다.
 */
@AndroidEntryPoint
class LearnRunMessagingService : FirebaseMessagingService() {
    @Inject
    lateinit var friendPushHandler: FriendPushHandler

    @Inject
    lateinit var weeklyReportPushHandler: WeeklyReportPushHandler

    @Inject
    lateinit var pushTokenRegistrar: PushTokenRegistrar

    override fun onMessageReceived(message: RemoteMessage) {
        handle(message.data)
    }

    override fun onNewToken(token: String) {
        runBlocking { pushTokenRegistrar.onNewToken(token) }
    }

    /** 테스트가 RemoteMessage 없이 부른다. 처리하면 true. */
    internal fun handle(data: Map<String, String>): Boolean {
        val type = data["type"]
        when {
            FriendPushHandler.isFriendType(type) -> runBlocking { friendPushHandler.handle(data) }
            type == WeeklyReportPushHandler.TYPE -> runBlocking { weeklyReportPushHandler.handle(data) }
            else -> return false
        }
        return true
    }
}
