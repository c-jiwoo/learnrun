package com.learnrun.prototype.prerun

import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.model.GpsStatus

/** 시안 수치를 옮긴 데모 값. 실제 목표·기록의 기본값으로 쓰지 않는다(docs/design/screens.md). */
internal object PreRunSamples {
    // 7'05" · 7'35" · 8'05"
    private const val PACE_705 = 425.0
    private const val PACE_735 = 455.0
    private const val PACE_805 = 485.0

    private val northWestWind = WindUi.Loaded(directionDegrees = 315.0, speedMps = 3, detail = "돌아올 때 맞바람 · 9시 서풍 4")

    /** Figma 218:2. */
    val challengeSearching =
        PreRunStartUiState(
            weekRunNumber = 3,
            kind = RunKind.CHALLENGE,
            stage = 6,
            goalMinutes = 22,
            paceFastSecPerKm = PACE_735,
            paceSlowSecPerKm = PACE_805,
            pain = false,
            fatigue = 2,
            runMode = RunMode.PHONE,
            modeLock = null,
            phonePosition = PhonePosition.ARMBAND,
            autoPause = true,
            methodExpanded = true,
            wind = northWestWind,
            gps = GpsStatus.SEARCHING,
            gpsAccuracyMeters = 150,
        )

    /** FR-002 지난 값으로 접은 방식, FR-007 통증 안내, FR-020 GPS 지연, FR-026 날씨 실패. 시안에 없는 상태다. */
    val collapsedWithPain =
        challengeSearching.copy(
            kind = RunKind.MAINTENANCE,
            pain = true,
            fatigue = 4,
            methodExpanded = false,
            wind = WindUi.Unavailable,
            gps = GpsStatus.SLOW,
            gpsAccuracyMeters = 80,
        )

    /** 처음 달리는 사용자. 체크인과 휴대폰 위치 기본값이 없다(FR-006·FR-012). 시안에 없는 상태다. */
    val firstTime =
        challengeSearching.copy(
            weekRunNumber = 1,
            kind = RunKind.MAINTENANCE,
            stage = 1,
            goalMinutes = 12,
            pain = null,
            fatigue = null,
            phonePosition = null,
            wind = WindUi.Loading,
            gpsAccuracyMeters = null,
        )

    /** 워치만. 휴대폰 GPS를 기다리지 않고 워치로 넘긴다(FR-016). 시안에 없는 상태다. */
    val watchOnly =
        challengeSearching.copy(
            runMode = RunMode.WATCH,
            gps = GpsStatus.NOT_USED,
            gpsAccuracyMeters = null,
        )
}
