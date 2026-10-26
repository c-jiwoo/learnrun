package com.learnrun.core.data.engagement

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.engagement.room.XpAwardEntity
import com.learnrun.core.domain.engagement.XpAward
import com.learnrun.core.domain.engagement.XpAwardDraft
import com.learnrun.core.domain.engagement.XpAwardSource
import com.learnrun.core.domain.engagement.XpLine
import com.learnrun.core.domain.engagement.XpReason
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/**
 * xp_awards 읽기·쓰기(012 data-model 1절). 앱 임시 행은 [insertProvisional], 서버 확정 행은 [applyServer]로만 바꾼다.
 * 확정 뒤에는 바뀌지 않고, 같은 run 행은 하나뿐이다(FR-004).
 */
class XpAwardStore
    @Inject
    constructor() {
        enum class MergeResult {
            // 앱 행이 없어 서버 행을 넣었다.
            INSERTED,

            // 앱 임시 행과 값이 같아 확정만 했다.
            CONFIRMED,

            // 앱 임시 행과 값이 달라 서버 값으로 바꿨다.
            CORRECTED,

            // 이미 확정된 행이다.
            UNCHANGED,
        }

        /** 이미 행이 있으면(임시·확정 모두) 아무것도 하지 않는다. */
        suspend fun insertProvisional(
            db: LearnRunDatabase,
            userId: Id,
            id: Id,
            draft: XpAwardDraft,
            earnedAt: Instant,
        ) {
            db.xpAwardDao().insertIfAbsent(
                XpAwardEntity(
                    id = id.toString(),
                    userId = userId.toString(),
                    runId = draft.runId.toString(),
                    runKind = draft.runKind,
                    lines = encode(draft.lines),
                    amount = draft.amount,
                    belongingWeek = draft.belongingWeek,
                    ruleVersion = draft.ruleVersion,
                    earnedAt = earnedAt,
                    source = XpAwardSource.PROVISIONAL,
                    revision = null,
                    updatedAt = null,
                ),
            )
        }

        /** 서버 확정 행을 반영한다. 같은 run의 임시 행은 서버 id·값으로 바꾼다(research R1). */
        suspend fun applyServer(
            db: LearnRunDatabase,
            userId: Id,
            server: XpAwardDto,
        ): MergeResult {
            val dao = db.xpAwardDao()
            val local = dao.byRun(userId.toString(), server.runId.toString())
            if (local?.source == XpAwardSource.CONFIRMED) return MergeResult.UNCHANGED
            val confirmed = server.toEntity(userId)
            val result =
                when {
                    local == null -> MergeResult.INSERTED
                    local.amount == confirmed.amount && local.lines == confirmed.lines -> MergeResult.CONFIRMED
                    else -> MergeResult.CORRECTED
                }
            if (result ==
                MergeResult.CORRECTED
            ) {
                Log.w(TAG, "xp mismatch run=${server.runId} local=${local?.amount} server=${server.amount}")
            }
            db.withTransaction {
                if (local != null && local.id != confirmed.id) dao.deleteById(local.id)
                dao.upsert(confirmed)
            }
            return result
        }

        private fun XpAwardDto.toEntity(userId: Id) =
            XpAwardEntity(
                id = id.toString(),
                userId = userId.toString(),
                runId = runId.toString(),
                runKind = RunKind.valueOf(runKind),
                lines = encode(lines.map { XpLine(XpReason.valueOf(it.reason), it.amount) }),
                amount = amount,
                belongingWeek = belongingWeek,
                ruleVersion = ruleVersion,
                earnedAt = earnedAt,
                source = XpAwardSource.CONFIRMED,
                revision = revision,
                updatedAt = updatedAt,
            )

        companion object {
            private const val TAG = "XpAwardStore"
            private val json = Json
            private val serializer = ListSerializer(LineJson.serializer())

            fun encode(lines: List<XpLine>): String = json.encodeToString(serializer, lines.map { LineJson(it.reason.name, it.amount) })

            fun decode(text: String): List<XpLine> =
                json.decodeFromString(serializer, text).map { XpLine(XpReason.valueOf(it.reason), it.amount) }

            fun XpAwardEntity.toDomain(): XpAward =
                XpAward(
                    id = Id(UUID.fromString(id)),
                    userId = Id(UUID.fromString(userId)),
                    runId = Id(UUID.fromString(runId)),
                    runKind = runKind,
                    lines = decode(lines),
                    amount = amount,
                    belongingWeek = belongingWeek,
                    ruleVersion = ruleVersion,
                    earnedAt = earnedAt,
                    source = source,
                )
        }

        @Serializable
        private data class LineJson(
            val reason: String,
            val amount: Int,
        )
    }
