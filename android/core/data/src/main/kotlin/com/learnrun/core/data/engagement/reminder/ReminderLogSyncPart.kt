package com.learnrun.core.data.engagement.reminder

import android.util.Log
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.engagement.EngagementApi
import com.learnrun.core.data.engagement.EngagementSyncOrder
import com.learnrun.core.data.engagement.EngagementSyncPart
import com.learnrun.core.data.engagement.ReminderLogBatchDto
import com.learnrun.core.data.engagement.ReminderLogDto
import com.learnrun.core.domain.model.Id
import java.util.UUID
import javax.inject.Inject

/**
 * 알람 결과 기록을 서버에 append한다(research R14, T059). 012 동기화의 마지막 단계다. 같은 PK는 서버가 무시하므로 다시 보내도 된다.
 * 서버가 돌려준 lastSentOn은 이 기기 값보다 늦을 때만 받는다. 알림 기기가 바뀐 날 그날 이미 보냈는지 판단할 때 쓴다(research R9).
 */
class ReminderLogSyncPart
    @Inject
    constructor(
        private val api: EngagementApi,
    ) : EngagementSyncPart {
        override val order = EngagementSyncOrder.REMINDER_LOGS

        override suspend fun sync(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val dao = db.reminderDao()
            val uid = userId.toString()
            repeat(MAX_ROUNDS) {
                val logs = dao.unsyncedLogs(uid, BATCH)
                if (logs.isEmpty()) return
                val response =
                    api.syncReminderLogs(
                        ReminderLogBatchDto(
                            UUID.randomUUID(),
                            logs.map {
                                ReminderLogDto(
                                    deviceId = UUID.fromString(it.deviceId),
                                    localDate = it.localDate,
                                    scheduledFor = it.scheduledFor,
                                    firedAt = it.firedAt,
                                    postedAt = it.postedAt,
                                    outcome = it.outcome.name,
                                    runKindShown = it.runKindShown?.name,
                                    lookbackIncluded = it.lookbackIncluded,
                                    exact = it.exact,
                                )
                            },
                        ),
                    )
                val body = response.body()
                if (!response.isSuccessful || body == null) {
                    Log.w(TAG, "reminder-logs:sync ${response.code()}")
                    return
                }
                logs.forEach { dao.markSynced(uid, it.deviceId, it.localDate, it.firedAt.toEpochMilli()) }
                val server = body.lastSentOn ?: return@repeat
                val settings = db.notificationSettingsDao()
                settings.get(uid)?.let { row ->
                    val local = row.lastSentOn
                    if (local == null || server.isAfter(local)) settings.upsert(row.copy(lastSentOn = server))
                }
            }
        }

        private companion object {
            const val TAG = "ReminderLogSync"
            const val BATCH = 100
            const val MAX_ROUNDS = 10
        }
    }
