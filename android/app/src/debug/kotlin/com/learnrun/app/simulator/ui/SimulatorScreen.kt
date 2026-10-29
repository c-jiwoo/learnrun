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
import com.learnrun.app.simulator.SimulatorSession.State
import com.learnrun.app.simulator.judge.ComparisonMode
import com.learnrun.app.simulator.judge.ComparisonReason
import com.learnrun.app.simulator.judge.ExecutionJudgement
import com.learnrun.app.simulator.judge.ItemResult
import com.learnrun.app.simulator.judge.JudgementStatus
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.component.LearnRunChoiceGroup
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.TimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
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
            state.message?.let { Text(text = it, style = typography.bodySmall, color = colors.cautionText) }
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
