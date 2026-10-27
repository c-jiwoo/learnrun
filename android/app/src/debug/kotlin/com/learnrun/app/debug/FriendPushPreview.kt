package com.learnrun.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.learnrun.core.data.friends.FriendPushHandler
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.AuthRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/**
 * 014 "친구 알림 미리보기"(T053). FCM 연결 전에 [FriendPushHandler]에 fixture data map을 넣어 기기에서 알림 표시와 탭(친구 탭 이동)을
 * 확인한다. accountHint는 지금 로그인한 계정 값을 넣어 계정 확인을 통과시킨다. debug 매니페스트에만 등록한다.
 */
@AndroidEntryPoint
class FriendPushPreviewActivity : ComponentActivity() {
    @Inject
    lateinit var handler: FriendPushHandler

    @Inject
    lateinit var auth: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                Surface {
                    val scope = rememberCoroutineScope()
                    var result by remember { mutableStateOf("") }
                    Column(
                        modifier = Modifier.safeDrawingPadding().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("친구 알림 미리보기", style = MaterialTheme.typography.titleLarge)
                        FriendPushFixtures.entries.forEach { fixture ->
                            Button(
                                onClick = {
                                    scope.launch {
                                        val hint =
                                            auth
                                                .observeSession()
                                                .first()
                                                ?.accountHint
                                                .orEmpty()
                                        result = "${fixture.label}: ${handler.handle(fixture.data(hint))}"
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(fixture.label) }
                        }
                        Text(result)
                    }
                }
            }
        }
    }
}

/** contracts/fcm-messages.md 예시와 같은 모양의 data map. */
enum class FriendPushFixtures(
    val label: String,
    private val type: String,
    private val phraseKey: String,
    private val nickname: String,
    private val minutes: Int?,
) {
    RUN_TODAY("달리기 끝(오늘)", FriendPushHandler.RUN_FINISHED, "friend.run_finished.today", "민지", 32),
    RUN_LATE("달리기 끝(날짜 바뀜)", FriendPushHandler.RUN_FINISHED, "friend.run_finished", "민지", 45),
    RUN_OTHER("다른 친구 달리기 끝", FriendPushHandler.RUN_FINISHED, "friend.run_finished.today", "서준", 20),
    REQUEST_RECEIVED("친구 요청 받음", FriendPushHandler.REQUEST_RECEIVED, "friend.request_received", "서준", null),
    REQUEST_ACCEPTED("친구 요청 수락됨", FriendPushHandler.REQUEST_ACCEPTED, "friend.request_accepted", "서준", null),
    ;

    fun data(accountHint: String): Map<String, String> =
        buildMap {
            put("schema", FriendPushHandler.SCHEMA)
            put("type", type)
            put("sentAt", Instant.now().toString())
            put("accountHint", accountHint)
            put("phraseKey", phraseKey)
            put("nickname", nickname)
            minutes?.let { put("minutes", it.toString()) }
        }
}
