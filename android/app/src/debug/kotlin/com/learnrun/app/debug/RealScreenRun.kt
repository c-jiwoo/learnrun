package com.learnrun.app.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.learnrun.app.R
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.interval.run.IntervalFinishCards
import com.learnrun.feature.interval.run.IntervalRunPanel
import com.learnrun.feature.tracking.ui.RunDemo
import com.learnrun.feature.tracking.ui.RunExtras
import com.learnrun.feature.tracking.ui.RunNotice
import com.learnrun.feature.tracking.ui.RunPanel
import com.learnrun.feature.tracking.ui.RunScreen
import com.learnrun.feature.tracking.ui.RunUiState
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen

// 006·007 달리는 중. Figma 상태(221~231)는 시안에 보이는 숫자 그대로 둔다: 22분 연속 기록 도전, 목표 페이스 7'35"~8'05".

internal fun runGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_run,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_run,
                    figmaNodes = listOf("221:2", "222:2", "224:2", "225:2", "226:2", "227:2", "228:2", "229:2", "230:2", "231:2"),
                    states =
                        listOf(
                            run("범위 안 · 코칭 음소거 (221:2)", RunUiState(inRange), coachingMuted = true),
                            run("빠름 · 메트로놈 꺼짐 (222:2)", RunUiState(fast)),
                            run("케이던스 떨어짐 (224:2)", RunUiState(cadenceDrop, metronomeSuggested = true)),
                            run("느림", RunUiState(inRange.copy(currentPaceSecPerKm = 497.0, paceState = PaceState.SLOW))),
                            run("일시정지 (225:2)", RunUiState(paused(PauseKind.MANUAL)), RunDemo.extras.copy(pausedForMs = 42_000)),
                            run("자동 일시정지 (226:2)", RunUiState(autoPaused), RunDemo.extras.copy(pausedForMs = 12_000)),
                            run("지도 펼침 (227:2)", RunUiState(mapView), panel = RunPanel.MAP),
                            run("목표 도달 (228:2)", RunUiState(goal)),
                            run("목표 전 종료 확인 (229:2)", RunUiState(endConfirm), panel = RunPanel.END_CONFIRM),
                            run("GPS 약함 (230:2)", RunUiState(gpsWeak)),
                            run("GPS 끊김 (231:2)", RunUiState(gpsLost, locationLost = true)),
                            run("메트로놈 제안(꺼짐)", RunUiState(inRange.copy(cadenceSpm = 152.0), metronomeSuggested = true)),
                            run("알림 꺼짐 안내", RunUiState(inRange, notices = setOf(RunNotice.NOTIFICATION_OFF))),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_interval_run,
                    figmaNodes = listOf("223:2"),
                    states =
                        listOf(
                            run("빠른 구간 3/6 (223:2)", RunUiState(interval(fastSegment))),
                            run(
                                "빠른 구간 · 피로 조정 · 워치",
                                RunUiState(
                                    interval(
                                        fastSegment.copy(
                                            index = 4,
                                            segmentIndex = 7,
                                            remainingMs = 42_000,
                                            adjusted = true,
                                            targetHeartRate = IntervalSamples.FAST_HEART_RATE,
                                        ),
                                    ).copy(heartRateBpm = 158, mode = RunMode.PHONE_WATCH),
                                ),
                            ),
                            run(
                                "회복 구간",
                                RunUiState(
                                    interval(
                                        fastSegment.copy(
                                            kind = SegmentKind.RECOVERY,
                                            label = "천천히",
                                            remainingMs = 95_000,
                                            index = 3,
                                            segmentIndex = 6,
                                            targetPace = null,
                                        ),
                                    ).copy(targetPace = null, paceState = null),
                                ),
                            ),
                            run(
                                "종료 제안",
                                RunUiState(
                                    interval(
                                        fastSegment.copy(
                                            index = 5,
                                            segmentIndex = 9,
                                            remainingMs = 31_000,
                                            totalRemainingMs = 6 * MINUTE,
                                            finishSuggested = true,
                                            finishSuggestedAt = IntervalSamples.STARTED_AT.plusSeconds(FINISH_SUGGESTED_AFTER_S),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                ),
            ),
    )

private const val MINUTE = 60_000L
private const val SECOND = 1_000L
private const val FINISH_SUGGESTED_AFTER_S = 1_200L

// 시안의 기록 도전 목표 페이스 7'35"~8'05"
private val TARGET = PaceRange(455.0, 485.0)

private fun ms(
    minutes: Int,
    seconds: Int,
) = minutes * MINUTE + seconds * SECOND

// 221: 12분 20초째, 연속 구간 1을 12분 6초 이어 달렸다(남은 9:54).
private val inRange =
    RunSessionSnapshot(
        runId = TrackingStarts.RUN_ID,
        kind = RunKind.MAINTENANCE,
        mode = RunMode.PHONE,
        state = RunSessionState.RUNNING,
        pauseKind = null,
        stopped = false,
        signalLost = false,
        elapsedMs = ms(12, 20),
        movingMs = ms(12, 6),
        distanceMeters = 1_540.0,
        currentPaceSecPerKm = 468.0,
        averagePaceSecPerKm = 472.0,
        paceState = PaceState.IN_RANGE,
        targetPace = TARGET,
        cadenceSpm = 166.0,
        cadenceSource = CadenceSource.PHONE,
        heartRateBpm = null,
        remaining = Remaining.Time(ms(9, 54)),
        goalCompleted = false,
        currentSplitIndex = 1,
        firstKilometer = false,
        metronome = MetronomeView(enabled = true, targetSpm = 167),
        policyView = null,
    )

// 222: 9분 24초째 7'18"로 빠르다. 메트로놈은 꺼 뒀다.
private val fast =
    inRange.copy(
        elapsedMs = ms(9, 24),
        movingMs = ms(9, 10),
        distanceMeters = 1_190.0,
        currentPaceSecPerKm = 438.0,
        averagePaceSecPerKm = 466.0,
        paceState = PaceState.FAST,
        cadenceSpm = 172.0,
        remaining = Remaining.Time(ms(12, 50)),
        metronome = MetronomeView(enabled = false, targetSpm = 167),
    )

// 224: 15분 24초째 케이던스가 172에서 159로 떨어졌다. 메트로놈은 켜져 있다.
private val cadenceDrop =
    inRange.copy(
        elapsedMs = ms(15, 24),
        movingMs = ms(15, 24),
        distanceMeters = 1_960.0,
        currentPaceSecPerKm = 482.0,
        cadenceSpm = 159.0,
        remaining = Remaining.Time(ms(6, 36)),
    )

private fun paused(kind: PauseKind) =
    inRange.copy(
        state = RunSessionState.PAUSED,
        pauseKind = kind,
        elapsedMs = ms(9, 54),
        movingMs = ms(9, 12),
        distanceMeters = 1_170.0,
        currentPaceSecPerKm = null,
        paceState = null,
        remaining = Remaining.Time(ms(12, 48)),
    )

// 226: 6분 20초째 신호등에서 섰다.
private val autoPaused =
    paused(PauseKind.AUTO).copy(
        elapsedMs = ms(6, 32),
        movingMs = ms(6, 20),
        distanceMeters = 810.0,
        averagePaceSecPerKm = 474.0,
        remaining = Remaining.Time(ms(15, 40)),
    )

// 227: 18분 5초째 지도를 펼쳤다.
private val mapView =
    inRange.copy(
        elapsedMs = ms(18, 5),
        movingMs = ms(18, 5),
        distanceMeters = 2_300.0,
        currentPaceSecPerKm = 471.0,
        remaining = Remaining.Time(ms(3, 55)),
    )

// 228: 22분 연속을 채웠다. 기록은 22분 8초째 이어지고 있다.
private val goal =
    inRange.copy(
        elapsedMs = ms(22, 8),
        movingMs = ms(22, 8),
        distanceMeters = 2_800.0,
        remaining = Remaining.Time(0),
        goalCompleted = true,
    )

// 229: 14분 30초째 종료를 길게 눌렀다.
private val endConfirm =
    inRange.copy(
        elapsedMs = ms(14, 30),
        movingMs = ms(14, 30),
        distanceMeters = 1_860.0,
        remaining = Remaining.Time(ms(7, 30)),
    )

// 230: 16분 10초째, 14분 58초부터 신호가 약하다. 거리·페이스만 멈춘다.
private val gpsWeak =
    inRange.copy(
        signalLost = true,
        elapsedMs = ms(16, 10),
        movingMs = ms(16, 10),
        distanceMeters = 1_900.0,
        currentPaceSecPerKm = null,
        paceState = null,
        cadenceSpm = 162.0,
        remaining = Remaining.Time(ms(5, 50)),
    )

// 231: 16분 10초째 위치 서비스가 꺼져 기록을 멈췄다.
private val gpsLost =
    gpsWeak.copy(distanceMeters = 2_060.0)

// 223: 11분 24초째, 세 번째 빠른 구간 24초째(구간 순번 5).
private val fastSegment =
    IntervalView(
        kind = SegmentKind.FAST,
        label = "빠르게",
        remainingMs = 36_000,
        index = 3,
        total = 6,
        targetPace = PaceRange(425.0, 455.0),
        targetHeartRate = null,
        segmentIndex = 5,
        segmentStartedAt = IntervalSamples.STARTED_AT,
        totalRemainingMs = ms(14, 36),
        adjusted = false,
        finishSuggested = false,
    )

private fun interval(view: IntervalView) =
    inRange.copy(
        kind = RunKind.INTERVAL,
        elapsedMs = ms(11, 24),
        movingMs = ms(11, 24),
        distanceMeters = 1_430.0,
        currentPaceSecPerKm = 441.0,
        averagePaceSecPerKm = 478.0,
        paceState = PaceState.IN_RANGE,
        targetPace = view.targetPace,
        cadenceSpm = 171.0,
        remaining = Remaining.Time(view.totalRemainingMs),
        policyView = view,
    )

/**
 * 달리는 중 화면. 일시정지·재개·메트로놈·안내 닫기는 화면 안 상태로만 바뀌고 종료는 아무것도 하지 않는다.
 * 인터벌 패널은 앱의 RunPolicySlot처럼 꽂되, 종료 제안 카드 닫힘은 상태마다 따로 둔다.
 */
private fun run(
    name: String,
    initial: RunUiState,
    extras: RunExtras = RunDemo.extras,
    panel: RunPanel = RunPanel.LIVE,
    coachingMuted: Boolean = false,
) = screenState(name) { modifier ->
    var state by remember { mutableStateOf(initial) }
    val finishCards = remember { IntervalFinishCards() }

    fun update(transform: (RunSessionSnapshot) -> RunSessionSnapshot) {
        state.snapshot?.let { state = state.copy(snapshot = transform(it)) }
    }
    RunScreen(
        state = state,
        onPause = { update { it.copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL) } },
        onResume = { update { it.copy(state = RunSessionState.RUNNING, pauseKind = null) } },
        onFinish = {},
        onRecover = {},
        onDismissNotice = { notice -> state = state.copy(notices = state.notices - notice) },
        modifier = modifier,
        onSetMetronome = { enabled ->
            state = state.copy(metronomeSuggested = false)
            update { it.copy(metronome = it.metronome.copy(enabled = enabled)) }
        },
        policySlot = { view -> if (view is IntervalView) IntervalRunPanel(view = view, finishCards = finishCards) },
        extras = extras,
        initialPanel = panel,
        initialCoachingMuted = coachingMuted,
    )
}
