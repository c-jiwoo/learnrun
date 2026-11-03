package com.learnrun.core.data.auth

import android.content.SharedPreferences
import com.learnrun.core.domain.model.Id

/**
 * 계정 DB를 한 번 비우고 서버에서 다시 받았는지 계정마다 기억한다(S15P31E104-415).
 * 2026-11-02 이전 버전은 계정 전환 중 늦게 온 토큰 갱신 응답이 새 로그인 토큰을 덮어써, 다른 계정의 기록·XP·연속 기록 등이
 * 열린 계정 DB에 섞여 들어갈 수 있었다. 그 기기 DB는 무엇이 섞였는지 알 수 없어 통째로 다시 받는다.
 */
interface AccountRebuildMarks {
    fun isDone(userId: Id): Boolean

    fun markDone(userId: Id)

    /** 테스트·fake flavor처럼 다시 받을 필요가 없는 곳에서 쓴다. */
    object AlwaysDone : AccountRebuildMarks {
        override fun isDone(userId: Id): Boolean = true

        override fun markDone(userId: Id) = Unit
    }
}

class SharedPrefsAccountRebuildMarks(
    private val prefs: SharedPreferences,
) : AccountRebuildMarks {
    override fun isDone(userId: Id): Boolean = prefs.getBoolean(key(userId), false)

    // 다시 받은 뒤 앱이 바로 꺼져도 표시가 남도록 commit으로 쓴다.
    override fun markDone(userId: Id) {
        prefs.edit().putBoolean(key(userId), true).commit()
    }

    private fun key(userId: Id) = "$VERSION/$userId"

    companion object {
        const val PREFS_NAME = "learnrun_account_rebuild"

        // 다시 받아야 할 이유가 새로 생기면 올린다.
        private const val VERSION = "v1"
    }
}
