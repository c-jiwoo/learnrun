package com.learnrun.app.simulator

import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.simulator.scenario.Scenario
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant

/**
 * 강제 종료 뒤 재실행 흐름(T064, research 5절).
 *
 * 시뮬레이터는 실행 상태를 복원하지 않는다. 실행을 준비할 때 테스트 저장 공간 namespace만 표식으로 남겨 두고,
 * adb로 앱을 죽인 뒤 다시 띄우면 그 namespace를 운영 공간과 따로 다시 열어 006이 남긴 기록·checkpoint만 읽게 한다.
 * 입력은 시나리오 `recovery.resumeAtMs`부터 새 simulationId로 공급한다. 실제 재실행 지연은 입력에 넣지 않는다.
 */
class SimulatorRecovery(
    private val root: File,
) {
    /** 강제 종료 전 실행의 테스트 저장 공간과 시나리오. */
    data class Marker(
        val namespace: String,
        val scenarioId: String,
    )

    private val file get() = File(root, FILE_NAME)

    /** 실행을 준비할 때 남긴다. 같은 앱에서 다음 실행을 준비하면 덮어쓴다. */
    fun mark(marker: Marker) {
        root.mkdirs()
        val body =
            JsonObject(mapOf("namespace" to JsonPrimitive(marker.namespace), "scenarioId" to JsonPrimitive(marker.scenarioId)))
        val temp = File(root, "$FILE_NAME.tmp")
        temp.writeText(body.toString())
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    /** 실행이 정상으로 끝나면 지운다. 남아 있으면 강제 종료로 끊긴 실행이다. */
    fun clear() {
        file.delete()
    }

    fun pending(): Marker? =
        runCatching {
            val body = Json.parseToJsonElement(file.readText()).jsonObject
            Marker(body.getValue("namespace").jsonPrimitive.content, body.getValue("scenarioId").jsonPrimitive.content)
        }.getOrNull()

    companion object {
        private const val FILE_NAME = "recovery.json"

        /**
         * 이 시나리오로 [marker]의 실행을 이어 갈 수 있는지 본다. 안 되면 이유다.
         * 재개 시각이 006 checkpoint보다 앞서면 시간을 되돌리는 것이라 거절한다.
         */
        fun check(
            scenario: Scenario,
            marker: Marker,
        ): String? =
            when {
                scenario.recovery == null -> "시나리오에 recovery.resumeAtMs가 없다"
                scenario.scenarioId != marker.scenarioId -> "끊긴 실행의 시나리오(${marker.scenarioId})와 다르다"
                else -> null
            }

        fun checkCheckpoint(
            resumeAt: Instant,
            prompt: RecoveryPrompt,
        ): String? =
            if (resumeAt.isBefore(prompt.lastCheckpointAt)) "재개 시각($resumeAt)이 마지막 checkpoint(${prompt.lastCheckpointAt})보다 앞선다" else null
    }
}
