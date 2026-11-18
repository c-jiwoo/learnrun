package com.learnrun.app.simulator.server

import com.learnrun.app.simulator.SimulatorSession.State
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParser

/**
 * 웹의 시뮬레이터 실행 시작·중단(T093, FR-028, web-protocol 8절).
 *
 * 앱 버튼과 같은 세션 진입점([startRun]·[stopRun])을 쓰고, 그 전에 앱 화면과 같은 조건을 본다. 웹 시작은 늘 테스트 저장 공간과
 * 시나리오 러너 값을 쓴다(러너 편집·저장 공간 선택은 앱에서만). 받은 명령은 [launch]로 세션 스레드에 넘기고 바로 답한다.
 * 준비 실패는 실행 상태 FAILED와 message로 따로 보인다.
 */
class WebExecutionControl(
    private val state: () -> State,
    private val signedIn: () -> Boolean,
    private val appRunActive: () -> Boolean,
    private val loadScenario: (String) -> Scenario?,
    private val startRun: suspend (Scenario, Int) -> Unit,
    private val stopRun: suspend () -> Unit,
    private val launch: (suspend () -> Unit) -> Unit,
) {
    sealed interface Outcome {
        data object Applied : Outcome

        data class Rejected(
            val code: String,
            val message: String,
        ) : Outcome
    }

    fun start(
        scenarioName: String,
        speed: Int,
    ): Outcome {
        if (state() !in STARTABLE) return Outcome.Rejected("INVALID_STATE", "${state()} 상태에서는 새 실행을 시작할 수 없다")
        if (speed !in ScenarioParser.SPEEDS) return Outcome.Rejected("INVALID_VALUE", "배속은 1, 10, 60 중 하나다")
        if (!signedIn()) return Outcome.Rejected("NOT_SIGNED_IN", "로그인한 계정이 없다. LearnRun 앱에서 로그인한다")
        if (appRunActive()) return Outcome.Rejected("APP_RUN_ACTIVE", "본 앱 달리기가 진행 중이다. 앱에서 끝낸 뒤 시작한다")
        // 앱에 없는 이름이면 리소스 로더가 예외를 던진다.
        val scenario =
            runCatching { loadScenario(scenarioName) }.getOrNull()
                ?: return Outcome.Rejected("UNKNOWN_SCENARIO", "시나리오 $scenarioName 를 찾지 못했다")
        launch { startRun(scenario, speed) }
        return Outcome.Applied
    }

    fun stop(): Outcome {
        if (state() != State.PLAYING && state() != State.PAUSED) return Outcome.Rejected("INVALID_STATE", "${state()} 상태에서는 중단할 실행이 없다")
        launch { stopRun() }
        return Outcome.Applied
    }

    private companion object {
        val STARTABLE = setOf(State.READY, State.COMPLETED, State.STOPPED, State.FAILED)
    }
}
