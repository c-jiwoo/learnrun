package com.learnrun.prototype.prerun

import androidx.compose.runtime.Immutable
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.RunModeLock

/**
 * 005 시작 화면(Figma 218:2, 219:2)이 그리는 값. feature로 옮기면 005 ViewModel이 004·013·날씨·GPS 값을 모아 만든다.
 * 고를 수 있는 범위(인터벌 가능 여부, 잠긴 방식)는 화면이 판단하지 않고 이 값으로 받는다.
 */
@Immutable
data class PreRunStartUiState(
    // FR-001: 004 "주간 달리기 안내"의 완료 수 + 1.
    val weekRunNumber: Int,
    val kind: RunKind,
    val intervalAvailable: Boolean,
    val stage: Int,
    val goalMinutes: Int,
    val paceFastSecPerKm: Double,
    val paceSlowSecPerKm: Double,
    val interval: IntervalCompositionUi?,
    val pain: Boolean?,
    val fatigue: Int?,
    val runMode: RunMode?,
    val modeLock: RunModeLock?,
    val phonePosition: PhonePosition?,
    val autoPause: Boolean,
    // FR-002: 지난 값이 있으면 방식·위치·자동 일시정지를 한 줄 요약으로 접어 둔다.
    val methodExpanded: Boolean,
    val wind: WindUi,
    val gps: GpsStatus,
    val gpsAccuracyMeters: Int?,
) {
    val checkInDone: Boolean get() = pain != null && fatigue != null

    val positionNeeded: Boolean get() = runMode == RunMode.PHONE && phonePosition == null

    // FR-006·FR-012·FR-017. 워치만이면 휴대폰 GPS를 기다리지 않는다(FR-016).
    val canStart: Boolean
        get() = checkInDone && runMode != null && !positionNeeded && (runMode == RunMode.WATCH || gps == GpsStatus.READY)

    // FR-011·FR-015. 잠금 이유마다 막는 방식이 다르다.
    fun isModeLocked(mode: RunMode): Boolean =
        when (modeLock) {
            null -> false
            RunModeLock.INTERVAL_NEEDS_PHONE, RunModeLock.ASSESSMENT_NEEDS_PHONE -> mode == RunMode.WATCH
            RunModeLock.WATCH_NOT_CONNECTED, RunModeLock.WATCH_PERMISSION, RunModeLock.WATCH_DISCONNECTED -> mode != RunMode.PHONE
        }
}

/** 시작 화면 인터벌 구역. 007 IntervalPlanSection과 같은 내용이라 feature로 옮길 때 하나로 합친다. */
@Immutable
data class IntervalCompositionUi(
    val rows: List<IntervalRowUi>,
) {
    val totalMinutes: Int get() = rows.sumOf { it.minutes * (it.repetitions ?: 1) }

    // 빠르게·천천히를 합친 구간 수. 워밍업·쿨다운은 세지 않는다.
    val workSegments: Int
        get() = rows.filter { it.segment == IntervalSegment.FAST || it.segment == IntervalSegment.EASY }.sumOf { it.repetitions ?: 1 }
}

@Immutable
data class IntervalRowUi(
    val segment: IntervalSegment,
    val minutes: Int,
    val repetitions: Int? = null,
    val paceFastSecPerKm: Double? = null,
    val paceSlowSecPerKm: Double? = null,
)

enum class IntervalSegment {
    WARMUP,
    FAST,
    EASY,
    COOLDOWN,
}

sealed interface WindUi {
    data object Loading : WindUi

    // FR-023. 풍향은 바람이 불어오는 방향(도), 화살표는 바람이 불어 가는 쪽을 가리킨다.
    data class Loaded(
        val directionDegrees: Double,
        val speedMps: Int,
        val detail: String,
    ) : WindUi

    // FR-026. 날씨가 없어도 시작은 막지 않는다.
    data object Unavailable : WindUi
}

sealed interface PreRunStartAction {
    data object Back : PreRunStartAction

    data class SelectKind(
        val kind: RunKind,
    ) : PreRunStartAction

    data class SelectPain(
        val pain: Boolean,
    ) : PreRunStartAction

    data class SelectFatigue(
        val fatigue: Int,
    ) : PreRunStartAction

    data class SelectMode(
        val mode: RunMode,
    ) : PreRunStartAction

    data class SelectPosition(
        val position: PhonePosition,
    ) : PreRunStartAction

    data class SetAutoPause(
        val enabled: Boolean,
    ) : PreRunStartAction

    data object ExpandMethod : PreRunStartAction

    data object Start : PreRunStartAction
}
