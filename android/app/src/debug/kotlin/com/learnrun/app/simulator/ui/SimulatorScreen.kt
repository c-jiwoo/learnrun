package com.learnrun.app.simulator.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.app.simulator.SimulatorSession.OutcomeView
import com.learnrun.app.simulator.SimulatorSession.StartState
import com.learnrun.app.simulator.SimulatorSession.State
import com.learnrun.app.simulator.SimulatorSession.StorageMode
import com.learnrun.app.simulator.judge.ComparisonMode
import com.learnrun.app.simulator.judge.ComparisonReason
import com.learnrun.app.simulator.judge.ExecutionJudgement
import com.learnrun.app.simulator.judge.ItemResult
import com.learnrun.app.simulator.judge.JudgementStatus
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.component.LearnRunChoiceGroup
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.TimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.simulator.scenario.Fitness

/** 가상 러너 시작 값. 체력 preset으로 채우고 항목별로 고칠 수 있다(FR-014). */
data class RunnerDraft(
    val fitness: Fitness,
    val basePaceSecPerKm: Double,
    val maxHeartRateBpm: Double,
    val baseCadenceSpm: Double,
)

data class SimulatorUiState(
    val scenarios: List<String>,
    val selectedScenario: String?,
    val scenarioError: String?,
    val runner: RunnerDraft?,
    // 고른 시나리오의 러너 값. [runner]와 다르면 기대 결과와 비교하지 않는다.
    val scenarioRunner: RunnerDraft?,
    val speed: Int,
    val playback: State,
    val virtualAtMs: Long,
    val endAtMs: Long?,
    val message: String?,
    // 앱 달리기 상태. 재생 상태와 따로 보인다.
    val runState: String?,
    val runDistanceMeters: Double?,
    val serverOn: Boolean,
    val serverToken: String?,
    val serverError: String?,
    // 강제 종료로 끊긴 실행이 있고 고른 시나리오에 재개 시각이 있다(T064).
    val recoverable: Boolean = false,
    // 웹에서 저장한 다음 실행용 코스(T070). 켜면 시나리오 코스 대신 쓴다.
    val preparedCourse: String? = null,
    val usePreparedCourse: Boolean = false,
    // 로그인한 계정이 있다. 확인 전에는 null이다. 테스트 공간은 그 계정으로 연다.
    val signedIn: Boolean? = null,
    // 끝난 실행의 기대 결과 판정(FR-025). 판정 전이면 null이다.
    val judgement: ExecutionJudgement? = null,
    // 다음 실행의 저장 공간과 반영 모드 시작 상태(T108). 실행 중에는 바꾸지 않는다.
    val storageMode: StorageMode = StorageMode.TEST,
    val startState: StartState = StartState.SCENARIO,
    // 지금(또는 마지막) 실행의 저장 공간.
    val runStorageMode: StorageMode = StorageMode.TEST,
    // server flavor면 반영 때 서버 전송 확인을 받고 되돌리기 안내에 서버 기록이 남는다고 덧붙인다(FR-034).
    val serverFlavor: Boolean = false,
    // 지금 계정의 반영 전 백업 시각과 되돌릴 수 있는지. 백업이 없으면 null이다.
    val backupCreatedAt: String? = null,
    val backupAvailable: Boolean = false,
    val backupMessage: String? = null,
    // 고른 시나리오의 initialData에 스테이지가 있다. 시나리오 초기 상태로 반영하면 서버가 그 스테이지를 거절한다.
    val scenarioHasStage: Boolean = false,
    // 실행 전에 알려 줄 비교하지 않을 이유(러너 값 변경·준비 코스 사용·지금 계정 상태).
    val notCompared: List<ComparisonReason> = emptyList(),
    // 반영 모드·지금 계정 상태이고 기록 유지 시나리오라 달리기 종류와 목표 페이스 맞춤을 고를 수 있다(FR-036·037).
    val runKindChoosable: Boolean = false,
    val challenge: Boolean = false,
    val matchTargetPace: Boolean = false,
    // 지금(또는 마지막) 실행의 달리기 종류와 목표 페이스에 맞춘 러너 평소 페이스.
    val runKind: RunKind? = null,
    val matchedPaceSecPerKm: Double? = null,
    // 고른 시나리오에 결과별 비율(outcome)이 있다. 지금 계정 상태로 시작하면 이번 러닝 목표·범위에 맞춰 다시 정한다(FR-039).
    val scenarioHasOutcome: Boolean = false,
    // 지금(또는 마지막) 실행에서 비율로 다시 정한 목표·종료 시각·페이스.
    val outcome: OutcomeView? = null,
    val dialog: SimulatorDialog? = null,
) {
    val running: Boolean get() = playback == State.PLAYING || playback == State.PAUSED

    // 시뮬레이터가 아니라 본 앱에서 시작한 달리기가 진행 중이다. 끝나기 전에는 실행을 시작하지 않는다.
    val appRunActive: Boolean
        get() = runState != null && !running && playback != State.PREPARING && playback != State.RECOVERY_WAIT

    val canStart: Boolean
        get() =
            !running && playback != State.PREPARING && playback != State.RECOVERY_WAIT && selectedScenario != null &&
                scenarioError == null && signedIn == true && !appRunActive
}

/** 반영 모드 확인 창. 시작 전 서버 전송·백업 덮어쓰기와 되돌리기를 한 번 더 묻는다. */
enum class SimulatorDialog { SERVER_TRANSFER, OVERWRITE_BACKUP, RESTORE }

interface SimulatorActions {
    fun selectScenario(name: String)

    fun selectFitness(fitness: Fitness)

    /** 러너 시작 값을 고른 시나리오 값으로 되돌린다. */
    fun resetRunner()

    /** 본 앱에서 진행 중인 달리기를 끝낸다. */
    fun finishAppRun()

    fun adjustPace(deltaSecPerKm: Double)

    fun adjustMaxHeartRate(deltaBpm: Double)

    fun adjustCadence(deltaSpm: Double)

    fun selectSpeed(speed: Int)

    fun start()

    fun stop()

    fun recover()

    fun decideRecovery(resume: Boolean)

    fun pause()

    fun resume()

    fun setServer(on: Boolean)

    fun usePreparedCourse(on: Boolean)

    fun selectStorageMode(mode: StorageMode)

    fun selectStartState(startState: StartState)

    /** 지금 계정 상태에서 기록 유지 시나리오를 기록 도전으로 달린다. */
    fun selectChallenge(challenge: Boolean)

    fun matchTargetPace(on: Boolean)

    /** 반영 전 백업으로 되돌린다. 확인 창을 먼저 연다. */
    fun requestRestore()

    fun confirmDialog()

    fun dismissDialog()
}

object SimulatorTestTags {
    const val START = "simulator_start"
    const val STOP = "simulator_stop"
    const val PAUSE = "simulator_pause"
    const val PLAYBACK = "simulator_playback"
    const val RUN_STATE = "simulator_run_state"
    const val TOKEN = "simulator_token"
    const val RECOVER = "simulator_recover"
    const val RECOVERY_RESUME = "simulator_recovery_resume"
    const val RECOVERY_FINISH = "simulator_recovery_finish"
    const val RUNNER_CHANGES = "simulator_runner_changes"
    const val RUNNER_RESET = "simulator_runner_reset"
    const val FINISH_APP_RUN = "simulator_finish_app_run"
    const val JUDGEMENT = "simulator_judgement"
    const val STORAGE_TEST = "simulator_storage_test"
    const val STORAGE_REFLECT = "simulator_storage_reflect"
    const val START_SCENARIO = "simulator_start_scenario"
    const val START_CURRENT = "simulator_start_current"
    const val RESTORE = "simulator_restore"
    const val NOT_COMPARED = "simulator_not_compared"
    const val STAGE_WARNING = "simulator_stage_warning"
    const val KIND_MAINTENANCE = "simulator_kind_maintenance"
    const val KIND_CHALLENGE = "simulator_kind_challenge"
    const val MATCH_PACE = "simulator_match_pace"
    const val RUN_CHOICE = "simulator_run_choice"
    const val OUTCOME_NOTE = "simulator_outcome_note"

    fun scenario(name: String) = "simulator_scenario_$name"
}

/**
 * 015 러닝 시뮬레이터 조작 화면(debug 전용, T046). Figma 노드가 없어 기존 debug 화면처럼 designsystem 컴포넌트와 LearnRunTheme 토큰만 쓴다.
 * 시나리오·러너 시작 값·배속을 고르고 실행을 시작·중단·일시정지한다. 재생 상태와 앱 달리기 상태를 따로 보이고, 웹 서버를 켜면 접속 토큰을 보인다.
 */
@Composable
fun SimulatorScreen(
    state: SimulatorUiState,
    actions: SimulatorActions,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography
    val time = LocalTimeFormatter.current
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.screen)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(text = "러닝 시뮬레이터 (debug)", style = typography.headline, color = colors.textPrimary)

        if (state.signedIn == false) {
            LearnRunCard {
                Text(
                    text = "로그인한 계정이 없다. LearnRun 앱에서 로그인한 뒤 이 화면을 다시 연다.",
                    style = typography.body,
                    color = colors.cautionText,
                )
            }
        }

        LearnRunCard {
            Text(text = "시나리오", style = typography.title, color = colors.textPrimary)
            state.scenarios.forEach { name ->
                LearnRunChoiceButton(
                    text = name,
                    selected = name == state.selectedScenario,
                    onClick = { actions.selectScenario(name) },
                    modifier = Modifier.fillMaxWidth().testTag(SimulatorTestTags.scenario(name)),
                    accent = false,
                )
            }
            state.scenarioError?.let { Text(text = it, style = typography.bodySmall, color = colors.cautionText) }
        }

        state.runner?.let { runner ->
            LearnRunCard {
                Text(text = "가상 러너", style = typography.title, color = colors.textPrimary)
                LearnRunChoiceGroup {
                    Fitness.entries.forEach { fitness ->
                        LearnRunChoiceButton(
                            text = fitness.label(),
                            selected = fitness == runner.fitness,
                            onClick = { actions.selectFitness(fitness) },
                            modifier = Modifier.weight(1f),
                            accent = false,
                        )
                    }
                }
                Adjuster("평소 페이스", time.pace(runner.basePaceSecPerKm), enabled = !state.running, minus = {
                    actions.adjustPace(-PACE_STEP)
                }, plus = { actions.adjustPace(PACE_STEP) })
                Adjuster("최대 심박", "${runner.maxHeartRateBpm.toInt()} bpm", enabled = !state.running, minus = {
                    actions.adjustMaxHeartRate(-1.0)
                }, plus = { actions.adjustMaxHeartRate(1.0) })
                Adjuster("케이던스", "${runner.baseCadenceSpm.toInt()} spm", enabled = !state.running, minus = {
                    actions.adjustCadence(-CADENCE_STEP)
                }, plus = { actions.adjustCadence(CADENCE_STEP) })
                val changes = state.scenarioRunner?.let { runnerChanges(it, runner, time) }.orEmpty()
                if (changes.isEmpty()) {
                    Text(text = "시나리오 값 그대로다. 바꾸면 기대 결과와 비교하지 않는다.", style = typography.caption, color = colors.textSecondary)
                } else {
                    Text(
                        text = "시나리오 값과 다름(기대 결과와 비교하지 않음): ${changes.joinToString()}",
                        style = typography.bodySmall,
                        color = colors.cautionText,
                        modifier = Modifier.testTag(SimulatorTestTags.RUNNER_CHANGES),
                    )
                    LearnRunSecondaryButton(
                        text = "시나리오 값으로 되돌리기",
                        onClick = actions::resetRunner,
                        enabled = !state.running,
                        modifier = Modifier.testTag(SimulatorTestTags.RUNNER_RESET),
                    )
                }
                state.preparedCourse?.let { course ->
                    LearnRunToggle(
                        label = "웹에서 준비한 코스 사용: $course",
                        checked = state.usePreparedCourse,
                        onCheckedChange = actions::usePreparedCourse,
                        enabled = !state.running,
                    )
                }
            }
        }

        StorageCard(state, actions)

        LearnRunCard {
            Text(text = "재생", style = typography.title, color = colors.textPrimary)
            LearnRunChoiceGroup {
                SPEEDS.forEach { speed ->
                    LearnRunChoiceButton(
                        text = "${speed}x",
                        selected = speed == state.speed,
                        onClick = { actions.selectSpeed(speed) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                text =
                    "재생 ${state.playback.label()} · ${time.elapsed(state.virtualAtMs)}" +
                        (state.endAtMs?.let { " / ${time.elapsed(it)}" } ?: ""),
                style = typography.body,
                color = colors.textPrimary,
                modifier = Modifier.testTag(SimulatorTestTags.PLAYBACK),
            )
            Text(
                text = "앱 달리기 ${state.runState ?: "없음"}" + (state.runDistanceMeters?.let { " · ${"%.2f".format(it / 1_000)}km" } ?: ""),
                style = typography.body,
                color = colors.textSecondary,
                modifier = Modifier.testTag(SimulatorTestTags.RUN_STATE),
            )
            if (state.runStorageMode == StorageMode.REFLECT && (state.running || state.playback == State.RECOVERY_WAIT)) {
                Text(text = "본 앱에 반영 중이다. 이 실행은 운영 계정에 기록된다.", style = typography.bodySmall, color = colors.cautionText)
            }
            if (state.running && (state.runKind == RunKind.CHALLENGE || state.matchedPaceSecPerKm != null)) {
                val outcome = state.outcome
                Text(
                    text =
                        (if (state.runKind == RunKind.CHALLENGE) "기록 도전" else "기록 유지") +
                            if (outcome != null) {
                                " · 목표 ${outcome.goalLabel(time)}" +
                                    (outcome.lengthRatio?.let { " × $it" } ?: "") +
                                    " → 종료 ${time.elapsed(outcome.endAtMs)}" +
                                    " · 범위 ${time.pace(outcome.fastSecPerKm)}~${time.pace(outcome.slowSecPerKm)}" +
                                    " · 러너 평소 페이스 ${time.pace(outcome.basePaceSecPerKm)}(결과 비율)" +
                                    (outcome.swingPaceSecPerKm?.let { " · 흔들림 페이스 ${time.pace(it)}" } ?: "")
                            } else {
                                state.matchedPaceSecPerKm?.let { " · 러너 평소 페이스 ${time.pace(it)}(목표 페이스 가운데)" } ?: ""
                            },
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag(SimulatorTestTags.RUN_CHOICE),
                )
            }
            state.message?.let { Text(text = it, style = typography.bodySmall, color = colors.cautionText) }
            if (!state.running && state.notCompared.isNotEmpty()) {
                Text(
                    text = "기대 결과와 비교하지 않는다: ${state.notCompared.joinToString { it.label() }}",
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag(SimulatorTestTags.NOT_COMPARED),
                )
            }
            if (state.running) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    if (state.playback == State.PAUSED) {
                        LearnRunSecondaryButton(
                            text = "재개",
                            onClick = actions::resume,
                            modifier = Modifier.weight(1f).testTag(SimulatorTestTags.PAUSE),
                        )
                    } else {
                        LearnRunSecondaryButton(
                            text = "일시정지",
                            onClick = actions::pause,
                            modifier = Modifier.weight(1f).testTag(SimulatorTestTags.PAUSE),
                        )
                    }
                    LearnRunSecondaryButton(
                        text = "중단",
                        onClick = actions::stop,
                        modifier = Modifier.weight(1f).testTag(SimulatorTestTags.STOP),
                    )
                }
            } else if (state.playback == State.RECOVERY_WAIT) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    LearnRunPrimaryButton(
                        text = "이어 달리기",
                        onClick = { actions.decideRecovery(resume = true) },
                        modifier = Modifier.weight(1f).testTag(SimulatorTestTags.RECOVERY_RESUME),
                    )
                    LearnRunSecondaryButton(
                        text = "여기서 끝내기",
                        onClick = { actions.decideRecovery(resume = false) },
                        modifier = Modifier.weight(1f).testTag(SimulatorTestTags.RECOVERY_FINISH),
                    )
                }
            } else {
                if (state.appRunActive) {
                    Text(
                        text = "본 앱 달리기(${state.runState})가 진행 중이다. 끝내야 실행을 시작할 수 있다. 끝낸 달리기는 본 앱 기록에 남는다.",
                        style = typography.bodySmall,
                        color = colors.cautionText,
                    )
                    LearnRunSecondaryButton(
                        text = "본 앱 달리기 끝내기",
                        onClick = actions::finishAppRun,
                        modifier = Modifier.testTag(SimulatorTestTags.FINISH_APP_RUN),
                    )
                }
                LearnRunPrimaryButton(
                    text = if (state.playback == State.PREPARING) "준비 중" else "실행 시작",
                    onClick = actions::start,
                    enabled = state.canStart,
                    modifier = Modifier.fillMaxWidth().testTag(SimulatorTestTags.START),
                )
                if (state.recoverable) {
                    LearnRunSecondaryButton(
                        text = "끊긴 실행 복구",
                        onClick = actions::recover,
                        enabled = state.canStart,
                        modifier = Modifier.fillMaxWidth().testTag(SimulatorTestTags.RECOVER),
                    )
                }
            }
        }

        state.judgement?.let { JudgementCard(it) }
        state.dialog?.let { SimulatorConfirmDialog(it, state, actions) }

        LearnRunCard {
            LearnRunToggle(label = "웹 대시보드 서버", checked = state.serverOn, onCheckedChange = actions::setServer)
            if (state.serverOn && state.serverToken != null) {
                Text(
                    text = "PC에서 adb forward tcp:18765 tcp:18765 후 http://127.0.0.1:18765 에 접속해 아래 토큰을 입력한다.",
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                )
                Text(
                    text = state.serverToken,
                    style = typography.label,
                    color = colors.textStrong,
                    modifier = Modifier.testTag(SimulatorTestTags.TOKEN),
                )
            }
            state.serverError?.let { Text(text = it, style = typography.bodySmall, color = colors.cautionText) }
        }
    }
}

@Composable
private fun Adjuster(
    label: String,
    value: String,
    enabled: Boolean,
    minus: () -> Unit,
    plus: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
            Text(text = value, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textPrimary)
        }
        LearnRunSecondaryButton(text = "−", onClick = minus, enabled = enabled, modifier = Modifier.weight(0.5f))
        LearnRunSecondaryButton(text = "+", onClick = plus, enabled = enabled, modifier = Modifier.weight(0.5f))
    }
}

// 끝난 실행의 기대 결과 판정. 실행 전 비교 안 함 표시는 러너 카드가 맡는다.
// 저장 공간·시작 상태 선택과 반영 전 백업 되돌리기(T108, FR-029~031·033).
@Composable
private fun StorageCard(
    state: SimulatorUiState,
    actions: SimulatorActions,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val locked = state.running || state.playback == State.PREPARING || state.playback == State.RECOVERY_WAIT
    LearnRunCard {
        Text(text = "저장 공간", style = typography.title, color = colors.textPrimary)
        LearnRunChoiceGroup {
            LearnRunChoiceButton(
                text = "테스트(기본)",
                selected = state.storageMode == StorageMode.TEST,
                onClick = { actions.selectStorageMode(StorageMode.TEST) },
                enabled = !locked,
                modifier = Modifier.weight(1f).testTag(SimulatorTestTags.STORAGE_TEST),
                accent = false,
            )
            LearnRunChoiceButton(
                text = "본 앱에 반영",
                selected = state.storageMode == StorageMode.REFLECT,
                onClick = { actions.selectStorageMode(StorageMode.REFLECT) },
                enabled = !locked,
                modifier = Modifier.weight(1f).testTag(SimulatorTestTags.STORAGE_REFLECT),
                accent = false,
            )
        }
        if (state.storageMode == StorageMode.TEST) {
            Text(text = "실행마다 따로 만든 저장 공간에 기록한다. 본 앱 기록에는 남지 않는다.", style = typography.caption, color = colors.textSecondary)
        } else {
            Text(text = "시작 상태", style = typography.label, color = colors.textPrimary)
            LearnRunChoiceGroup {
                LearnRunChoiceButton(
                    text = "시나리오 초기 상태",
                    selected = state.startState == StartState.SCENARIO,
                    onClick = { actions.selectStartState(StartState.SCENARIO) },
                    enabled = !locked,
                    modifier = Modifier.weight(1f).testTag(SimulatorTestTags.START_SCENARIO),
                    accent = false,
                )
                LearnRunChoiceButton(
                    text = "지금 계정 상태",
                    selected = state.startState == StartState.CURRENT_ACCOUNT,
                    onClick = { actions.selectStartState(StartState.CURRENT_ACCOUNT) },
                    enabled = !locked,
                    modifier = Modifier.weight(1f).testTag(SimulatorTestTags.START_CURRENT),
                    accent = false,
                )
            }
            Text(
                text =
                    "운영 계정에 기록해 본 앱 기록·결과·스테이지 화면에 보인다. 시작 직전에 계정 데이터를 백업하고, 기록은 방금 끝난 달리기 시각으로 남는다." +
                        if (state.startState == StartState.SCENARIO) {
                            " 프로필·스테이지는 시나리오 값으로 바꾸고 기존 달리기 기록은 지우지 않는다."
                        } else {
                            " 지금 계정 그대로 시작해 시작 조건 검사와 기대 결과 비교를 하지 않는다."
                        } +
                        if (state.serverFlavor) " 서버 빌드라 기록이 서버 계정까지 전송된다." else "",
                style = typography.bodySmall,
                color = colors.cautionText,
            )
            if (state.startState == StartState.SCENARIO && state.scenarioHasStage) {
                Text(
                    text =
                        if (state.serverFlavor) {
                            "이 시나리오의 스테이지는 서버 규칙을 거친 값이 아니라 서버가 거절한다. 서버 빌드에서는 이 조합으로 시작하지 않는다. 지금 계정 상태를 고른다."
                        } else {
                            "이 시나리오의 스테이지는 서버 규칙을 거친 값이 아니라 가짜 서버 동기화가 막힌다. 본 앱 화면만 확인하고 되돌리기로 돌아간다."
                        },
                    style = typography.bodySmall,
                    color = colors.cautionText,
                    modifier = Modifier.testTag(SimulatorTestTags.STAGE_WARNING),
                )
            }
            if (state.startState == StartState.CURRENT_ACCOUNT && state.scenarioHasOutcome) {
                Text(
                    text =
                        "결과별 시나리오다. 이번 러닝 목표와 목표 페이스 범위에 시나리오 비율을 적용해 종료 시각과 러너 페이스를 다시 정한다." +
                            " 목표 페이스에 맞춤을 켜도 비율로 정한 페이스를 쓴다.",
                    style = typography.caption,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag(SimulatorTestTags.OUTCOME_NOTE),
                )
            }
            if (state.runKindChoosable) {
                Text(text = "달리기 종류", style = typography.label, color = colors.textPrimary)
                LearnRunChoiceGroup {
                    LearnRunChoiceButton(
                        text = "기록 유지",
                        selected = !state.challenge,
                        onClick = { actions.selectChallenge(false) },
                        enabled = !locked,
                        modifier = Modifier.weight(1f).testTag(SimulatorTestTags.KIND_MAINTENANCE),
                        accent = false,
                    )
                    LearnRunChoiceButton(
                        text = "기록 도전",
                        selected = state.challenge,
                        onClick = { actions.selectChallenge(true) },
                        enabled = !locked,
                        modifier = Modifier.weight(1f).testTag(SimulatorTestTags.KIND_CHALLENGE),
                        accent = false,
                    )
                }
                LearnRunToggle(
                    label = "목표 페이스에 맞춤",
                    checked = state.matchTargetPace,
                    onCheckedChange = actions::matchTargetPace,
                    enabled = !locked,
                    modifier = Modifier.testTag(SimulatorTestTags.MATCH_PACE),
                )
                Text(
                    text =
                        (if (state.challenge) "현재 바로 다음 스테이지 목표로 기록 도전을 달린다. 통과하면 본 앱 스테이지가 오른다." else "현재 스테이지 목표로 기록 유지를 달린다.") +
                            if (state.matchTargetPace) " 러너 평소 페이스를 이번 러닝 목표 페이스 범위 가운데로 바꾼다." else "",
                    style = typography.caption,
                    color = colors.textSecondary,
                )
            }
        }
        state.backupCreatedAt?.let { createdAt ->
            Text(
                text = "반영 전 백업 $createdAt" + if (state.backupAvailable) "" else " (되돌림)",
                style = typography.bodySmall,
                color = colors.textSecondary,
            )
            LearnRunSecondaryButton(
                text = "반영 전 상태로 되돌리기",
                onClick = actions::requestRestore,
                enabled = state.backupAvailable && !locked && !state.appRunActive,
                modifier = Modifier.fillMaxWidth().testTag(SimulatorTestTags.RESTORE),
            )
        }
        state.backupMessage?.let { Text(text = it, style = typography.bodySmall, color = colors.textSecondary) }
    }
}

@Composable
private fun SimulatorConfirmDialog(
    dialog: SimulatorDialog,
    state: SimulatorUiState,
    actions: SimulatorActions,
) {
    val serverNote = if (state.serverFlavor) " 되돌려도 서버의 기록은 남고, 다음 동기화 때 다시 내려올 수 있다." else ""
    when (dialog) {
        SimulatorDialog.SERVER_TRANSFER -> {
            LearnRunConfirmDialog(
                title = "서버 계정까지 전송한다",
                message = "서버 빌드에서 본 앱에 반영하면 기록이 서버 계정까지 전송된다. 되돌리기는 이 기기 데이터만 되돌리고 서버 기록은 지우지 않는다.",
                confirmText = "전송하고 시작",
                dismissText = "취소",
                onConfirm = actions::confirmDialog,
                onDismiss = actions::dismissDialog,
            )
        }

        SimulatorDialog.OVERWRITE_BACKUP -> {
            LearnRunConfirmDialog(
                title = "이전 백업을 덮어쓴다",
                message = "${state.backupCreatedAt}에 만든 반영 전 백업이 남아 있다. 새로 반영하면 지금 상태로 백업을 바꾸고, 그 이전 상태로는 되돌릴 수 없다.",
                confirmText = "덮어쓰고 시작",
                dismissText = "취소",
                onConfirm = actions::confirmDialog,
                onDismiss = actions::dismissDialog,
            )
        }

        SimulatorDialog.RESTORE -> {
            LearnRunConfirmDialog(
                title = "반영 전 상태로 되돌린다",
                message = "${state.backupCreatedAt} 백업으로 계정 데이터를 되돌린다. 그 뒤에 생긴 기록·스테이지 변경은 사라진다.$serverNote",
                confirmText = "되돌리기",
                dismissText = "취소",
                onConfirm = actions::confirmDialog,
                onDismiss = actions::dismissDialog,
                destructive = true,
            )
        }
    }
}

@Composable
private fun JudgementCard(judgement: ExecutionJudgement) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val time = LocalTimeFormatter.current
    LearnRunCard(modifier = Modifier.testTag(SimulatorTestTags.JUDGEMENT)) {
        Text(text = "결과 판정 · ${judgement.status.label()}", style = typography.title, color = colors.textPrimary)
        when (val comparison = judgement.comparison) {
            is ComparisonMode.Disabled -> {
                Text(
                    text = "기대 결과와 비교하지 않았다: ${comparison.reasons.joinToString { it.label() }}",
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            ComparisonMode.Enabled -> {
                judgement.firstMismatch?.let {
                    Text(
                        text = "최초 불일치 ${time.elapsed(it.atMs)} · ${it.id} · 기대 ${it.expected} · 실제 ${it.actual}",
                        style = typography.bodySmall,
                        color = colors.cautionText,
                    )
                }
                judgement.items.forEach { item ->
                    Text(
                        text =
                            "${item.result.label()} ${item.id}" +
                                (item.reason?.takeIf { item.result != ItemResult.PASS }?.let { " · $it" } ?: ""),
                        style = typography.bodySmall,
                        color = if (item.result == ItemResult.FAIL) colors.cautionText else colors.textSecondary,
                    )
                }
            }
        }
    }
}

private fun JudgementStatus.label(): String =
    when (this) {
        JudgementStatus.PASSED -> "모두 통과"
        JudgementStatus.FAILED -> "실패 있음"
        JudgementStatus.PARTIAL -> "일부 판정 불가"
        JudgementStatus.NOT_COMPARED -> "비교 안 함"
        JudgementStatus.NO_ASSERTIONS -> "기대 결과 없음"
    }

private fun ItemResult.label(): String =
    when (this) {
        ItemResult.PASS -> "통과"
        ItemResult.FAIL -> "실패"
        ItemResult.NOT_EVALUABLE -> "판정 불가"
    }

private fun ComparisonReason.label(): String =
    when (this) {
        is ComparisonReason.RunnerEdited -> "러너 값 변경(${fields.joinToString { runnerFieldLabel(it) }})"
        ComparisonReason.PreparedCourse -> "준비 코스 사용"
        ComparisonReason.CurrentAccount -> "지금 계정 상태로 시작"
    }

// RunnerEdited.fields는 웹 계약 값이라 그대로 두고, 화면에는 러너 카드와 같은 이름으로 보인다.
private fun runnerFieldLabel(field: String): String =
    when (field) {
        "fitness" -> "체력"
        "basePaceSecPerKm" -> "평소 페이스"
        "maxHeartRateBpm" -> "최대 심박"
        "baseCadenceSpm" -> "케이던스"
        else -> field
    }

// 시나리오 값과 다른 러너 시작 값. "항목 시나리오 → 지금" 형식이다.
private fun runnerChanges(
    scenario: RunnerDraft,
    current: RunnerDraft,
    time: TimeFormatter,
): List<String> =
    buildList {
        if (current.fitness != scenario.fitness) add("체력 ${scenario.fitness.label()} → ${current.fitness.label()}")
        if (current.basePaceSecPerKm != scenario.basePaceSecPerKm) {
            add("페이스 ${time.pace(scenario.basePaceSecPerKm)} → ${time.pace(current.basePaceSecPerKm)}")
        }
        if (current.maxHeartRateBpm != scenario.maxHeartRateBpm) {
            add("최대 심박 ${scenario.maxHeartRateBpm.toInt()} → ${current.maxHeartRateBpm.toInt()}")
        }
        if (current.baseCadenceSpm != scenario.baseCadenceSpm) {
            add("케이던스 ${scenario.baseCadenceSpm.toInt()} → ${current.baseCadenceSpm.toInt()}")
        }
    }

private fun Fitness.label(): String =
    when (this) {
        Fitness.BEGINNER -> "초보"
        Fitness.NORMAL -> "보통"
        Fitness.TRAINED -> "숙련"
    }

private fun State.label(): String =
    when (this) {
        State.DISABLED -> "꺼짐"
        State.READY -> "대기"
        State.PREPARING -> "준비 중"
        State.RECOVERY_WAIT -> "복구 선택 대기"
        State.PLAYING -> "재생 중"
        State.PAUSED -> "일시정지"
        State.COMPLETED -> "완료"
        State.STOPPED -> "중단"
        State.FAILED -> "실패"
    }

private val SPEEDS = listOf(1, 10, 60)
private const val PACE_STEP = 5.0
private const val CADENCE_STEP = 2.0

// 이번 러닝 목표. 시간 목표는 경과 시간으로, 거리 목표는 km로 쓴다.
private fun OutcomeView.goalLabel(time: TimeFormatter): String =
    goalDurationMs?.let(time::elapsed) ?: goalDistanceMeters?.let { "${"%.2f".format(it / 1_000)}km" } ?: "-"
