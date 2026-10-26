package com.learnrun.core.data.health

import android.content.SharedPreferences
import com.learnrun.core.domain.model.UserId

/**
 * 계정별 Health Connect 동기화 토큰(013 US4, T028). 기록 내용이 아니라 기기 값이라 SharedPreferences에 둔다.
 * 계정 삭제 때 [clear]로 지운다(contracts/health-connect.md 4절). [prefs]가 null이면 메모리에만 둔다.
 */
class HealthConnectSyncStore(
    private val prefs: SharedPreferences? = null,
) {
    private val memory = mutableMapOf<String, String>()

    @Synchronized
    fun weightToken(userId: UserId): String? = prefs?.getString(key(userId), null) ?: memory[key(userId)]

    @Synchronized
    fun saveWeightToken(
        userId: UserId,
        token: String,
    ) {
        memory[key(userId)] = token
        prefs?.edit()?.putString(key(userId), token)?.apply()
    }

    @Synchronized
    fun clear(userId: UserId) {
        memory.remove(key(userId))
        prefs?.edit()?.remove(key(userId))?.apply()
    }

    private fun key(userId: UserId) = WEIGHT_PREFIX + userId

    companion object {
        const val PREFS_NAME = "health_connect_sync"
        private const val WEIGHT_PREFIX = "weight."
    }
}
