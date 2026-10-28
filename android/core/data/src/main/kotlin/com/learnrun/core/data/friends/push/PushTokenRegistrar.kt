package com.learnrun.core.data.friends.push

import com.learnrun.core.data.friends.FriendsApi
import com.learnrun.core.data.friends.PushDevicePutDto
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * 앱의 FCM token. Firebase가 초기화되지 않았으면(`google-services.json` 없음) [token]은 null이고 아무것도 하지 않는다(T074).
 * 구현은 Firebase 의존성이 있는 app 모듈이 준다.
 */
interface FcmTokenSource {
    suspend fun token(): String?

    /** 로그아웃 때 이 기기 token을 무효로 만든다. 서버는 다음 전송의 `UNREGISTERED`로 행을 지운다. */
    suspend fun deleteToken()
}

/**
 * FCM token을 서버 `push_devices`에 등록한다(T075, contracts/fcm-messages.md "앱 수신 처리"). 로그인 직후·앱 시작·`onNewToken` 때
 * `PUT /me/push-devices/{deviceId}`를 보내고, 실패하면 다음 앱 시작 때 다시 보낸다(앱 시작마다 보내므로 따로 기억하지 않는다).
 *
 * 로그아웃 때는 001 `LogoutHook`으로 토큰을 지우기 전에 `DELETE /me/push-devices/{deviceId}`를 보낸다([unregister], T078). 오프라인이라
 * `DELETE`가 실패해도 세션이 사라지면 이 기기 FCM token을 지워([FcmTokenSource.deleteToken]) 서버가 다음 전송의 `UNREGISTERED`로 행을 지우게 하고,
 * 그 사이 온 메시지는 앱이 accountHint로 버린다.
 */
class PushTokenRegistrar(
    private val api: FriendsApi,
    private val tokens: FcmTokenSource,
    private val auth: AuthRepository,
    private val deviceId: () -> Id,
    private val appVersion: String,
) {
    /** 앱 시작 때 한 번. 세션이 생기면(로그인 직후·앱 시작) 등록하고, 사라지면(로그아웃) token을 지운다. */
    fun install(scope: CoroutineScope) {
        scope.launch {
            var signedIn: Boolean? = null
            auth
                .observeSession()
                .map { it != null }
                .distinctUntilChanged()
                // 등록 중에 로그아웃하면 등록을 멈추고 바로 token을 지운다.
                .collectLatest { now ->
                    val before = signedIn
                    signedIn = now
                    if (now) {
                        register()
                    } else if (before == true) {
                        runCatching { tokens.deleteToken() }
                    }
                }
        }
    }

    /** `onNewToken`. 로그인 전이면 다음 로그인 때 보낸다. */
    suspend fun onNewToken(token: String) {
        if (auth.observeSession().first() != null) put(token)
    }

    /** 로그인해 있고 Firebase가 초기화돼 있으면 지금 token을 보낸다. 성공하면 true. */
    suspend fun register(): Boolean {
        if (auth.observeSession().first() == null) return false
        val token = runCatching { tokens.token() }.getOrNull() ?: return false
        return put(token)
    }

    /** 로그아웃 직전(토큰이 아직 있을 때) 이 기기 행을 서버에서 지운다. 없어도 204다. 성공하면 true. */
    suspend fun unregister(): Boolean =
        try {
            api.deletePushDevice(deviceId().value).isSuccessful
        } catch (e: IOException) {
            false
        }

    private suspend fun put(token: String): Boolean =
        try {
            api.putPushDevice(deviceId().value, PushDevicePutDto(fcmToken = token, appVersion = appVersion)).isSuccessful
        } catch (e: IOException) {
            false
        }
}
