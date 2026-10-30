package com.learnrun.core.data.auth

import android.content.SharedPreferences
import com.learnrun.core.domain.model.Id
import java.time.Instant

/**
 * 기록 초기화(001 US7, data-model 18절)의 기기 쪽 표시. 계정 DB 밖에 둬야 DB를 지운 뒤에도 남는다.
 * - 진행 중: 서버에 초기화를 보내기 전에 남기고 기기 정리를 마치면 지운다. 앱을 다시 열 때 남아 있으면 응답을 받지 못한 것이므로 기기 DB를 먼저 지운다.
 * - 마지막 초기화 시각: 서버 `dataResetAt`을 계정별로 기억한다. 로그인 응답 값과 다르면 다른 기기에서 초기화한 것이라 잠가 둔 DB를 지운다.
 * - 시각 모름: 응답을 놓쳐 기기 DB를 지웠지만 서버 시각을 아직 모른다. 그동안 `X-Data-Reset-At`을 보내지 않는다(FR-036).
 *   [rememberResetAt]으로 서버 값(초기화한 적이 없으면 null)을 기억하면 풀린다.
 */
interface DataResetMarkers {
    fun beginReset(userId: Id)

    fun isResetPending(userId: Id): Boolean

    fun finishReset(userId: Id)

    fun knownResetAt(userId: Id): Instant?

    fun rememberResetAt(
        userId: Id,
        resetAt: Instant?,
    )

    fun markResetAtUnknown(userId: Id)

    fun isResetAtUnknown(userId: Id): Boolean
}

class SharedPrefsDataResetMarkers(
    private val prefs: SharedPreferences,
) : DataResetMarkers {
    override fun beginReset(userId: Id) {
        prefs.edit().putBoolean(pendingKey(userId), true).commit()
    }

    override fun isResetPending(userId: Id): Boolean = prefs.getBoolean(pendingKey(userId), false)

    override fun finishReset(userId: Id) {
        prefs.edit().remove(pendingKey(userId)).commit()
    }

    override fun knownResetAt(userId: Id): Instant? = prefs.getString(resetAtKey(userId), null)?.let(Instant::parse)

    override fun rememberResetAt(
        userId: Id,
        resetAt: Instant?,
    ) {
        val edit = prefs.edit().remove(unknownKey(userId))
        if (resetAt == null) edit.remove(resetAtKey(userId)) else edit.putString(resetAtKey(userId), resetAt.toString())
        edit.commit()
    }

    override fun markResetAtUnknown(userId: Id) {
        prefs.edit().putBoolean(unknownKey(userId), true).commit()
    }

    override fun isResetAtUnknown(userId: Id): Boolean = prefs.getBoolean(unknownKey(userId), false)

    private fun unknownKey(userId: Id) = "unknown-$userId"

    private fun pendingKey(userId: Id) = "pending-$userId"

    private fun resetAtKey(userId: Id) = "reset-at-$userId"

    companion object {
        const val PREFS_NAME = "learnrun-data-reset"
    }
}

/** 테스트와 기본값용. 프로세스가 끝나면 사라진다. */
class InMemoryDataResetMarkers : DataResetMarkers {
    private val pending = mutableSetOf<Id>()
    private val resetAt = mutableMapOf<Id, Instant>()
    private val unknown = mutableSetOf<Id>()

    @Synchronized
    override fun beginReset(userId: Id) {
        pending += userId
    }

    @Synchronized
    override fun isResetPending(userId: Id): Boolean = userId in pending

    @Synchronized
    override fun finishReset(userId: Id) {
        pending -= userId
    }

    @Synchronized
    override fun knownResetAt(userId: Id): Instant? = resetAt[userId]

    @Synchronized
    override fun rememberResetAt(
        userId: Id,
        resetAt: Instant?,
    ) {
        unknown -= userId
        if (resetAt == null) this.resetAt -= userId else this.resetAt[userId] = resetAt
    }

    @Synchronized
    override fun markResetAtUnknown(userId: Id) {
        unknown += userId
    }

    @Synchronized
    override fun isResetAtUnknown(userId: Id): Boolean = userId in unknown
}
