package com.learnrun.core.data.engagement

import android.util.Log
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.sync.SyncStep
import com.learnrun.core.domain.model.Id
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** 012 동기화 하위 단계의 순서(research R3·R12·R14). run이 먼저 올라간 뒤 이 순서로 돈다. */
enum class EngagementSyncOrder {
    // 서버가 확정한 XP 행을 받아 PROVISIONAL을 CONFIRMED로 바꾼다(research R1).
    XP_AWARDS,

    // 주 결과를 올리고 PENDING_SERVER 주를 다시 보낸다(research R3). 서버 검증은 run이 먼저 올라가 있어야 한다.
    STREAK_WEEKS,

    // 저장 안 한 설정을 보내고 서버 설정을 받아 알림 기기가 아니면 예약을 지운다(FR-026).
    NOTIFICATION_SETTINGS,

    // 알람 결과 기록을 append한다(research R14).
    REMINDER_LOGS,
}

/** 012 하위 단계. 각 User Story가 `@IntoSet`으로 넣는다. 실패는 그 단계만 건너뛴다. */
interface EngagementSyncPart {
    val order: EngagementSyncOrder

    suspend fun sync(
        db: LearnRunDatabase,
        userId: Id,
    )
}

/** 001 전송 뒤 012 동기화를 한 번에 돈다(T012). 하위 단계는 [EngagementSyncOrder] 순서로 부른다. */
class EngagementSyncStep
    @Inject
    constructor(
        private val parts: Set<@JvmSuppressWildcards EngagementSyncPart>,
    ) : SyncStep {
        override suspend fun run(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            for (part in parts.sortedBy { it.order }) {
                try {
                    part.sync(db, userId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "engagement ${part.order} failed: ${e.javaClass.simpleName}")
                }
            }
        }

        private companion object {
            const val TAG = "EngagementSync"
        }
    }
