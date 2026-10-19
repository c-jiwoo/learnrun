package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import java.time.Instant

/** 출발 전 체크인(data-model 12절). 부위 코드 목록은 005가 정한다. */
data class CheckIn(
    val runId: Id,
    val pain: Boolean,
    @Deprecated("1.1.0부터 painAreas를 쓴다. 새 기록은 null로 둔다.")
    val painArea: String?,
    val painAreas: List<String>,
    val fatigue: Int,
    val recordedAt: Instant,
) {
    fun validate(): DomainResult<CheckIn> =
        validated {
            unique(painAreas, "painAreas")
            if (!pain) check(painAreas.isEmpty(), "painAreas", ValidationCodes.NOT_ALLOWED)
            inRange(fatigue, FATIGUE_RANGE, "fatigue")
        }

    companion object {
        val FATIGUE_RANGE = 1..5

        /** 저장·수신 값을 읽는다. painAreas가 없는 1.0.0 기록은 painArea를 한 항목 목록으로 바꿔 읽는다. */
        @Suppress("DEPRECATION")
        fun read(
            runId: Id,
            pain: Boolean,
            painArea: String?,
            painAreas: List<String>?,
            fatigue: Int,
            recordedAt: Instant,
        ): CheckIn =
            CheckIn(
                runId = runId,
                pain = pain,
                painArea = painArea,
                painAreas = painAreas ?: listOfNotNull(painArea),
                fatigue = fatigue,
                recordedAt = recordedAt,
            )
    }
}

/** 출발 전에 받는 체크인 입력. run id가 정해지면 [toCheckIn]으로 바꾼다. */
data class CheckInInput(
    val pain: Boolean,
    val painAreas: List<String>,
    val fatigue: Int,
    val recordedAt: Instant,
) {
    @Suppress("DEPRECATION")
    fun toCheckIn(runId: Id): CheckIn =
        CheckIn(runId, pain, painArea = null, painAreas = painAreas, fatigue = fatigue, recordedAt = recordedAt)
}
