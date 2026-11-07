package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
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

    /** stage-1.x 사다리 교체용. 축별 프로필 목표만 남기므로 시간 고정의 최종 목표 거리는 이름에 들어가지 않는다. */
    fun profileChangeId(
        previousLadderId: Id,
        profileGoal: AppliedProfileGoal,
    ): Id {
        val canonical = AppliedProfileGoal.from(profileGoal.axis, profileGoal.goal, profileGoal.targetDistanceMeters)
        return profileChangeId(previousLadderId, canonical.axis, canonical.goal, canonical.targetDistanceMeters)
    }

    /**
     * 목표 변경·다음 목표 정하기 여정의 근거 id(research §2). 이전 여정(사다리) id와 새 여정 축·고정값·최종 목표로 만든다.
     * [AppliedProfileGoal.forJourney]로 바꾼 값을 이름에 넣으며 서버 `StageIds.profileChange`와 같은 이름이다.
     * 같은 여정에서 재시도하면 같고, A→B→A처럼 돌아오면 이전 여정이 달라 다른 id가 된다.
     */
    fun profileChangeId(
        previousLadderId: Id,
        target: ProfileStageTarget,
    ): Id {
        val journey = AppliedProfileGoal.forJourney(target)
        return profileChangeId(previousLadderId, journey.axis, journey.goal, journey.targetDistanceMeters)
    }

    /** 기존 계정 처리(LEGACY_RESET) 근거 id. 적용 측정 id 앞에 붙여 측정 근거 여정 id와 섞이지 않게 한다(research §2·§15). */
    fun legacyResetBasis(measurementId: Id): String = "legacy-reset:$measurementId"

    /** 기존 계정 처리 여정 id. 이름은 다른 여정처럼 `userId + ":" + 근거 id`이며 서버 `StageIds.legacyReset`과 같다. */
    fun legacyResetId(
        userId: Id,
        measurementId: Id,
    ): Id = Id(uuidV5(LADDER_NAMESPACE, "$userId:${legacyResetBasis(measurementId)}"))

    private fun profileChangeId(
        previousLadderId: Id,
        axis: Axis,
        goal: Goal?,
        targetDistanceMeters: Double?,
    ): Id {
        val name =
            listOf(
                "profile-change-v1",
                previousLadderId,
                axis,
                if (goal == null) "goal:null" else "goal:present",
                goal?.durationMs,
                goal?.distanceMeters?.toBits(),
                goal?.targetTimeMs,
                targetDistanceMeters?.toBits(),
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
