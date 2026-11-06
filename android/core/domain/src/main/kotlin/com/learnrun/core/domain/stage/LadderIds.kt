package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/** 사용자와 근거 식별자로 기존 사다리의 UUIDv5를 재현한다(004 research §2). */
object LadderIds {
    // RFC 9562 DNS namespace에서 이름으로 만든 고정 namespace다. 시각·기기·프로세스에 의존하지 않는다.
    private val LADDER_NAMESPACE: UUID = uuidV5(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), "learnrun-stage-ladder")

    fun create(
        userId: Id,
        basisId: Id,
    ): Id = Id(uuidV5(LADDER_NAMESPACE, "$userId:$basisId"))

    /** 여정 사다리와 1:1인 001 `Journey` id. 같은 사다리면 같은 여정 id를 재현한다. */
    fun journeyId(ladderId: Id): Id = Id(uuidV5(LADDER_NAMESPACE, "journey-v1:$ladderId"))

    fun replacementHistoryId(
        previousLadderId: Id,
        newLadderId: Id,
    ): Id = Id(uuidV5(LADDER_NAMESPACE, "replacement-history-v1:$previousLadderId:$newLadderId"))

    fun profileChangeId(
        previousLadderId: Id,
        profileGoal: AppliedProfileGoal,
    ): Id {
        val canonical = AppliedProfileGoal.from(profileGoal.axis, profileGoal.goal, profileGoal.targetDistanceMeters)
        val goal = canonical.goal
        val name =
            listOf(
                "profile-change-v1",
                previousLadderId,
                canonical.axis,
                if (goal == null) "goal:null" else "goal:present",
                goal?.durationMs,
                goal?.distanceMeters?.toBits(),
                goal?.targetTimeMs,
                canonical.targetDistanceMeters?.toBits(),
            ).joinToString(":") { it?.toString() ?: "null" }
        return Id(uuidV5(LADDER_NAMESPACE, name))
    }

    private fun uuidV5(
        namespace: UUID,
        name: String,
    ): UUID {
        val namespaceBytes =
            ByteBuffer
                .allocate(16)
                .putLong(namespace.mostSignificantBits)
                .putLong(namespace.leastSignificantBits)
                .array()
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(namespaceBytes)
        val hash = digest.digest(name.toByteArray(Charsets.UTF_8))
        hash[6] = ((hash[6].toInt() and 0x0f) or 0x50).toByte()
        hash[8] = ((hash[8].toInt() and 0x3f) or 0x80).toByte()
        val bytes = ByteBuffer.wrap(hash)
        return UUID(bytes.long, bytes.long)
    }
}
