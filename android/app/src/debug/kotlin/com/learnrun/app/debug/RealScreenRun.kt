package com.learnrun.app.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.learnrun.app.R
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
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
import com.learnrun.feature.tracking.ui.RunNotice
import com.learnrun.feature.tracking.ui.RunScreen
import com.learnrun.feature.tracking.ui.RunUiState
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen

// 006·007 달리는 중. 목표 페이스는 TrackingStarts(7:00~7:30/km), 인터벌 빠른 구간은 IntervalSamples 값을 쓴다.

internal fun runGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_run,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_run,
                    figmaNodes = listOf("221:2", "222:2", "225:2", "226:2", "228:2", "230:2"),
                    states =
                        listOf(
                            run("범위 안 (221:2)", RunUiState(running)),
                            run("빠름", RunUiState(running.copy(currentPaceSecPerKm = 395.0, paceState = PaceState.FAST))),
                            run(
                                "느림 · 메트로놈 꺼짐 (222:2)",
                                RunUiState(running.copy(currentPaceSecPerKm = 482.0, paceState = PaceState.SLOW, cadenceSpm = 158.0)),
                            ),
                            run("일시정지 (225:2)", RunUiState(paused(PauseKind.MANUAL))),
                            run("자동 일시정지 (226:2)", RunUiState(paused(PauseKind.AUTO))),
                            run(
                                "GPS 약함 (230:2)",
                                RunUiState(running.copy(signalLost = true, currentPaceSecPerKm = null, paceState = null)),
                            ),
                            run(
                                "목표 도달 (228:2)",
                                RunUiState(
                                    running.copy(
                                        elapsedMs = 24 * MINUTE,
                                        movingMs = 24 * MINUTE,
                                        distanceMeters = 3_412.0,
                                        remaining = Remaining.Time(0),
                                        goalCompleted = true,
                                    ),
                                ),
                            ),
                            run("메트로놈 제안", RunUiState(running.copy(cadenceSpm = 152.0), metronomeSuggested = true)),
                            run("알림 꺼짐 안내", RunUiState(running, notices = setOf(RunNotice.NOTIFICATION_OFF))),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_interval_run,
                    figmaNodes = listOf("223:2"),
                    states =
                        listOf(
                            run("빠른 구간 1/6 (223:2)", RunUiState(interval(fastSegment))),
                            run(
                                "빠른 구간 · 피로 조정",
                                RunUiState(interval(fastSegment.copy(index = 4, remainingMs = 42_000, adjusted = true))),
                            ),
                            run(
                                "회복 구간",
                                RunUiState(
                                    interval(
                                        fastSegment.copy(
                                            kind = SegmentKind.RECOVERY,
                                            label = "천천히",
                                            remainingMs = 95_000,
                                            index = 2,
                                            targetPace = null,
                                        ),
                                    ),
                                ),
                            ),
                            run(
                                "종료 제안",
                                RunUiState(
                                    interval(
                                        fastSegment.copy(
                                            index = 5,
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
private const val FINISH_SUGGESTED_AFTER_S = 1_200L

private val running =
    RunSessionSnapshot(
        runId = TrackingStarts.RUN_ID,
        kind = RunKind.MAINTENANCE,
        mode = RunMode.PHONE,
        state = RunSessionState.RUNNING,
        pauseKind = null,
        stopped = false,
        signalLost = false,
        elapsedMs = 9 * MINUTE + 12_000,
        movingMs = 9 * MINUTE + 12_000,
        distanceMeters = 1_318.0,
        currentPaceSecPerKm = 428.0,
        averagePaceSecPerKm = 431.0,
        paceState = PaceState.IN_RANGE,
        targetPace = TrackingStarts.TARGET_PACE,
        cadenceSpm = 168.0,
        cadenceSource = CadenceSource.PHONE,
        heartRateBpm = null,
        remaining = Remaining.Time(24 * MINUTE - (9 * MINUTE + 12_000)),
        goalCompleted = false,
        currentSplitIndex = 1,
        firstKilometer = false,
        metronome = MetronomeView(enabled = false, targetSpm = 170),
        policyView = null,
    )

private fun paused(kind: PauseKind) =
    running.copy(state = RunSessionState.PAUSED, pauseKind = kind, currentPaceSecPerKm = null, paceState = null)

private val fastSegment =
    IntervalView(
        kind = SegmentKind.FAST,
        label = "빠르게",
        remainingMs = 58_000,
        index = 1,
        total = 6,
        targetPace = IntervalSamples.FAST_PACE,
        targetHeartRate = IntervalSamples.FAST_HEART_RATE,
        segmentIndex = 1,
        segmentStartedAt = IntervalSamples.STARTED_AT,
        totalRemainingMs = 21 * MINUTE,
        adjusted = false,
        finishSuggested = false,
    )

private fun interval(view: IntervalView) =
    running.copy(
        kind = RunKind.INTERVAL,
        mode = RunMode.PHONE_WATCH,
        currentPaceSecPerKm = 402.0,
        paceState = PaceState.IN_RANGE,
        targetPace = IntervalSamples.FAST_PACE,
        heartRateBpm = 158,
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
    )
}
