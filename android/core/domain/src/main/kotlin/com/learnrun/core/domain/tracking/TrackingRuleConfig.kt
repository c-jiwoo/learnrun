package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.weather.WindRules

/**
 * 006 판정 규칙의 초안 값 묶음(research 17절). 값을 바꾸면 [version]을 올리고, 기록에는 이 버전을 남긴다(`trackingRuleVersion`).
 */
data class TrackingRuleConfig(
    val version: String = "tracking-5",
    // 위치 필터(research 4절)
    val maxAccuracyMeters: Double = 20.0,
    val maxSpeedMps: Double = 10.0,
    // Doppler 속도의 정확도 추정이 이 값을 넘으면 그 속도는 페이스·멈춤 판정에 쓰지 않는다(research 5절, T188).
    val maxSpeedAccuracyMps: Double = 1.0,
    val signalLostAfterMs: Long = 10_000,
    val signalRecoveredGoodPoints: Int = 3,
    // 멈춤(판정 제외) 판정(research 7절)
    val stopSpeedKmh: Double = 1.5,
    val stopHoldMs: Long = 5_000,
    val resumeSpeedKmh: Double = 3.0,
    val resumeHoldMs: Long = 3_000,
    // 걸음 기록을 들고 있는 시간. 걸음은 재개(3초 연속 걸음)에만 쓰고 멈춤을 막지 않는다(T235).
    val walkingStepWindowMs: Long = 5_000,
    // tracking-5: 위치가 이 반경 안에 이 시간 머물면 속도·걸음과 관계없이 멈춤이고, 재개는 멈춘 자리에서 이 반경을 넘게 벗어나야 한다.
    // 제자리에서 휴대폰을 흔들면 Doppler 속도도 1~3km/h로 나올 수 있어 위치로 가른다(T235). 실기기 확인 후 조정할 초안 값이다.
    val stationaryHoldMs: Long = 15_000,
    val stationaryRadiusMeters: Double = 5.0,
    // 중간 저장(research 13절)
    val checkpointIntervalMs: Long = 10_000,
    // 페이스 판정·안내(research 5·6절)
    val paceEmaWindowMs: Long = 5_000,
    val paceConfirmMs: Long = 10_000,
    val phraseRepeatMs: Long = 60_000,
    // tracking-4: 실제 재생 기준의 공통 간격·빠름/느림 재안내. 20초·60초는 실기기 확인 후 조정할 초안 값이다.
    val paceSlowMarginSecPerKm: Double = 5.0,
    val paceExitConfirmMs: Long = 15_000,
    val paceCueMinGapMs: Long = 20_000,
    // 러닝 시작부터 이탈 안내를 허용하되 피로·과강도 신호 종료 뒤에는 가속을 재촉하지 않는다.
    val paceExitAfterFatigueQuietMs: Long = 60_000,
    val swayWindowMs: Long = 60_000,
    val swayAverageMs: Long = 10_000,
    val firstKilometerMeters: Double = 1_000.0,
    // 케이던스(research 10절)
    val cadenceWindowMs: Long = 10_000,
    val cadenceIntervalMs: Long = 5_000,
    val cadenceMinSpm: Double = 120.0,
    val cadenceMaxSpm: Double = 220.0,
    val cadenceInvalidRatio: Double = 0.3,
    val heartRateRecentMs: Long = 5_000,
    // 휴대폰+워치에서 워치 값이 이만큼 끊기면 연결 끊김으로 한 번 안내한다(013 FR-019, 초안 값).
    val watchLinkLostMs: Long = 30_000,
    // 메트로놈(research 12절)
    val metronomeDefaultSpm: Int = 170,
    val metronomeRecentRuns: Int = 5,
    val metronomeMinSpm: Int = 120,
    val metronomeMaxSpm: Int = 220,
    val metronomeDuckGain: Float = 0.3f,
    // GAP(research 9절)
    val gapGradeLimit: Double = 0.25,
    val gapMinHorizontalMeters: Double = 30.0,
    // 맞바람(research 15절)
    val headwindSegmentMeters: Double = 100.0,
    val headwindMinRemainderMeters: Double = 50.0,
    val headwindMps: Double = WindRules.STRONG_WIND_MPS,
    val headwindRepeatMs: Long = 180_000,
    // 배터리·일시정지 방치(research 14절, FR-032)
    val batteryLowPercent: Int = 15,
    val pauseLongNoticeMs: Long = 30 * 60_000L,
    val pauseAutoFinishMs: Long = 60 * 60_000L,
    // 버티기 여정의 쉬는 시간 제한(FR-044, 2026-11-12, tracking-3). 멈춤·일시정지가 이만큼 이어지면 끝내고 남은 5초부터 숫자를 읽는다.
    val holdRestLimitMs: Long = 30_000,
    val holdRestCountdownFrom: Int = 5,
    // 밀린 안내(FR-020)
    val paceCueExpiresMs: Long = 7_000,
    val defaultCueExpiresMs: Long = 10_000,
    // 측정 앱 공백(FR-005, 003 FR-006)
    val assessmentGapLimitMs: Long = 20_000,
    val recoveryPromptTimeoutMs: Long = 24 * 60 * 60_000L,
) {
    /** 페이스·멈춤 판정에 쓸 수 있는 속도. 없거나 정확도 추정이 [maxSpeedAccuracyMps]를 넘으면 null이다. 정확도를 주지 않는 기기는 속도를 그대로 쓴다. */
    fun reliableSpeedMps(fix: LocationFix): Double? = fix.speedMps?.takeIf { (fix.speedAccuracyMps ?: 0.0) <= maxSpeedAccuracyMps }

    /** 멈춤·재개 판정에 쓸 속도. 위치 정확도가 [maxAccuracyMeters]를 넘는 점은 속도도 믿지 않는다(S15P31E104-602). */
    fun motionSpeedMps(fix: LocationFix): Double? = reliableSpeedMps(fix)?.takeIf { fix.accuracyMeters <= maxAccuracyMeters }

    companion object {
        val DEFAULT = TrackingRuleConfig()
    }
}
