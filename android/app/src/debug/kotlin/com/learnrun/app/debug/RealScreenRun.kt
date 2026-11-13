package com.learnrun.app.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.learnrun.app.R
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.ui.RunDemo
import com.learnrun.feature.tracking.ui.RunExtras
import com.learnrun.feature.tracking.ui.RunNotice
import com.learnrun.feature.tracking.ui.RunPanel
import com.learnrun.feature.tracking.ui.RunScreen
import com.learnrun.feature.tracking.ui.RunUiState
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen

// 006 달리는 중. Figma 상태(221~231)는 시안에 보이는 숫자 그대로 둔다: 22분 연속 기록 도전, 목표 페이스 7'35"~8'05".

internal fun runGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_run,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_run,
                    figmaNodes = listOf("221:2", "222:2", "224:2", "225:2", "226:2", "227:2", "229:2", "230:2", "231:2"),
                    states =
                        listOf(
                            run("범위 안 · 코칭 음소거 (221:2)", RunUiState(inRange), coachingMuted = true),
                            run("빠름 · 메트로놈 꺼짐 (222:2)", RunUiState(fast)),
                            run("케이던스 떨어짐 (224:2)", RunUiState(cadenceDrop, metronomeSuggested = true)),
                            run("느림", RunUiState(inRange.copy(currentPaceSecPerKm = 497.0, paceState = PaceState.SLOW))),
                            run("일시정지 (225:2)", RunUiState(paused(PauseKind.MANUAL))),
                            // 006 FR-038·FR-044(2026-11-12): 멈춤·일시정지에서 남은 시간을 처음부터 다시 세지 않는다.
                            run(
                                "늘리기 일시정지 · 이어 세기",
                                RunUiState(
                                    paused(PauseKind.MANUAL).copy(
                                        journeyKind = JourneyKind.EXTEND,
                                        goalDistanceMeters = 3_970.0,
                                        remainingDistanceMeters = 2_800.0,
                                    ),
                                ),
                            ),
                            run(
                                "버티기 일시정지 · 18초 뒤 자동 종료",
                                RunUiState(
                                    paused(
                                        PauseKind.MANUAL,
                                    ).copy(journeyKind = JourneyKind.HOLD, restRemainingMs = 18_000, pausedForMs = 12_000),
                                ),
                            ),
                            run(
                                "버티기 멈춤 · 24초 뒤 자동 종료",
                                RunUiState(
                                    inRange.copy(
                                        journeyKind = JourneyKind.HOLD,
                                        stopped = true,
                                        currentPaceSecPerKm = null,
                                        paceState = null,
                                        restRemainingMs = 24_000,
                                    ),
                                ),
                            ),
                            run("지도 펼침 (227:2)", RunUiState(mapView), panel = RunPanel.MAP),
                            run("목표 달성 · 자동 종료 저장 중", RunUiState(goal)),
                            run("목표 전 종료 확인 (229:2)", RunUiState(endConfirm), panel = RunPanel.END_CONFIRM),
                            run("GPS 약함 (230:2)", RunUiState(gpsWeak)),
                            run("GPS 끊김 (231:2)", RunUiState(gpsLost, locationLost = true)),
                            run("메트로놈 제안(꺼짐)", RunUiState(inRange.copy(cadenceSpm = 152.0), metronomeSuggested = true)),
                            run("알림 꺼짐 안내", RunUiState(inRange, notices = setOf(RunNotice.NOTIFICATION_OFF))),
                        ),
                ),
            ),
    )

private const val MINUTE = 60_000L
private const val SECOND = 1_000L

// 시안의 기록 도전 목표 페이스 7'35"~8'05"
private val TARGET = PaceRange(455.0, 485.0)

private fun ms(
    minutes: Int,
    seconds: Int,
) = minutes * MINUTE + seconds * SECOND

// 221: 12분 20초째, 연속 구간 1을 12분 6초 이어 달렸다(남은 9:54). 시안의 연속 목표 22분을 snapshot에 넣는다.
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
        continuousGoalMs = 22 * MINUTE,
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
        pausedForMs = 42_000,
        distanceMeters = 1_170.0,
        currentPaceSecPerKm = null,
        paceState = null,
        remaining = Remaining.Time(ms(12, 48)),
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

// 22분 연속을 채워 자동 종료를 저장하고 있다(006 FR-025). 228:2 목표 도달 카드는 쓰지 않는다.
private val goal =
    inRange.copy(
        state = RunSessionState.FINISHING,
        elapsedMs = ms(22, 0),
        movingMs = ms(22, 0),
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

/**
 * 달리는 중 화면. 일시정지·재개·메트로놈·안내 닫기는 화면 안 상태로만 바뀌고 종료는 아무것도 하지 않는다.
 */
private fun run(
    name: String,
    initial: RunUiState,
    extras: RunExtras = RunDemo.extras,
    panel: RunPanel = RunPanel.LIVE,
    coachingMuted: Boolean = false,
) = screenState(name) { modifier ->
    var state by remember { mutableStateOf(initial) }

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
        extras = extras,
        initialPanel = panel,
        initialCoachingMuted = coachingMuted,
    )
}
