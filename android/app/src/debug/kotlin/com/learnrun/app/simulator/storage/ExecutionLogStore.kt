package com.learnrun.app.simulator.storage

import com.learnrun.app.simulator.server.ObservationEvent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.BufferedWriter
import java.io.File
import java.io.IOException

/**
 * 실행 로그 파일(T043, data-model 6절). simulationId별 디렉터리에 관찰 이벤트를 한 줄씩 덧붙이고 줄마다 flush한다.
 *
 * - 지우거나 고치지 않는다. 새 실행은 새 디렉터리를 쓰므로 이전 결과는 그대로 남는다(이전 결과 보관).
 *   새 실행의 초기 데이터는 새 테스트 저장 공간에 다시 복원한다(SimulatorStorage, InitialDataSeeder).
 * - 쓰기 실패(저장 공간 부족 등)는 [IOException]으로 올린다. 세션은 이를 FAILED로 끝내고 성공으로 보고하지 않는다.
 */
class ExecutionLogStore(
    private val root: File,
) {
    /** 실행 하나의 로그. [close]할 때까지 같은 파일에 덧붙인다. */
    inner class Writer internal constructor(
        val simulationId: String,
    ) : AutoCloseable {
        val directory: File = File(root, simulationId)
        val file: File = File(directory, EVENTS_FILE)
        private val writer: BufferedWriter
        private var closed = false

        init {
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("실행 로그 디렉터리를 만들지 못했다: $directory")
            writer = file.bufferedWriter(Charsets.UTF_8).also { it.flush() }
        }

        /**
         * 닫은 뒤에 온 이벤트는 버린다. 종료 명령의 결과는 controller.finish가 돌아온 뒤에 오는데, 그 전에 달리기가 끝나
         * 실행을 정리하며 로그를 닫는다. 로그는 execution.finished(판정이 있으면 이어서 execution.judged)로 끝나고, 닫힌 파일에 쓰다 앱이 죽지 않게 한다.
         */
        @Synchronized
        fun append(event: ObservationEvent) {
            if (closed) return
            val line =
                JsonObject(
                    mapOf(
                        "simulationId" to JsonPrimitive(simulationId),
                        "sequence" to JsonPrimitive(event.sequence),
                        "virtualAtMs" to JsonPrimitive(event.virtualAtMs),
                        "order" to JsonPrimitive(event.order),
                        "type" to JsonPrimitive(event.type),
                        "payload" to event.payload,
                    ),
                ).toString()
            writer.write(line)
            writer.newLine()
            writer.flush()
        }

        @Synchronized
        override fun close() {
            closed = true
            writer.close()
        }
    }

    /** 새 실행 로그를 연다. 같은 id가 이미 있으면 덮어쓰지 않고 실패한다. */
    fun open(simulationId: String): Writer {
        require(ID.matches(simulationId)) { "simulationId는 영문·숫자·-로만 쓴다: $simulationId" }
        if (File(root, simulationId).exists()) throw IOException("이미 있는 실행 로그다: $simulationId")
        return Writer(simulationId)
    }

    /** 보관한 실행 id. 오래된 것부터. */
    fun archived(): List<String> =
        root
            .listFiles { file -> file.isDirectory && File(file, EVENTS_FILE).isFile }
            .orEmpty()
            .sortedBy { it.lastModified() }
            .map { it.name }

    /** 보관한 실행 로그 한 줄씩. 없으면 빈 목록이다. */
    fun lines(simulationId: String): List<String> =
        File(File(root, simulationId), EVENTS_FILE).takeIf { it.isFile }?.readLines(Charsets.UTF_8).orEmpty()

    companion object {
        const val EVENTS_FILE = "events.jsonl"
        private val ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}
