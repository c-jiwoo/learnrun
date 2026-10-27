package com.learnrun.app.simulator.storage

import com.learnrun.core.simulator.course.CourseValidation
import com.learnrun.core.simulator.course.CourseValidator
import com.learnrun.core.simulator.course.CourseWarning
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioError
import com.learnrun.core.simulator.scenario.ScenarioErrorCode
import com.learnrun.core.simulator.scenario.VirtualCourse
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 다음 실행에 쓸 코스 저장소(T070, web-protocol 3절 course.save).
 *
 * - 코스 전체를 [CourseValidator]로 검증한 뒤에만 파일 하나를 통째로 바꾼다. 실패하면 저장된 코스·준비 코스는 그대로다.
 * - 같은 courseId면 덮어쓰고, 마지막에 저장한 코스를 다음 실행에 쓸 준비 코스로 둔다.
 * - 실행은 시작할 때 [applyTo]로 받은 불변 사본을 쓰므로 실행 중 저장한 코스는 지금 실행에 섞이지 않는다.
 * 저장은 서버 요청 스레드에서, 읽기는 화면에서 하므로 메서드마다 잠근다.
 */
class CourseStore(
    private val root: File,
) {
    sealed interface SaveResult {
        data class Saved(
            val course: VirtualCourse,
            val warnings: List<CourseWarning>,
        ) : SaveResult

        data class Rejected(
            val errors: List<ScenarioError>,
        ) : SaveResult
    }

    private val lock = Any()

    fun save(text: String): SaveResult = store(CourseValidator.validate(text))

    fun save(json: JsonObject): SaveResult {
        if (json.toString().toByteArray(Charsets.UTF_8).size > CourseValidator.MAX_BYTES) {
            return SaveResult.Rejected(
                listOf(ScenarioError("$", ScenarioErrorCode.SIZE_LIMIT, "코스는 ${CourseValidator.MAX_BYTES}바이트 이하여야 한다")),
            )
        }
        return store(CourseValidator.validate(json))
    }

    private fun store(validation: CourseValidation): SaveResult =
        when (validation) {
            is CourseValidation.Invalid -> {
                SaveResult.Rejected(validation.errors)
            }

            is CourseValidation.Valid -> {
                val id = validation.course.courseId
                if (!ID.matches(id)) {
                    SaveResult.Rejected(
                        listOf(ScenarioError("$.courseId", ScenarioErrorCode.INVALID_VALUE, "courseId는 영문·숫자·-·_로 64자 이하다")),
                    )
                } else {
                    synchronized(lock) {
                        write(File(root, "$id.json"), CourseValidator.toJson(validation.course).toString())
                        write(File(root, NEXT), id)
                    }
                    SaveResult.Saved(validation.course, validation.warnings)
                }
            }
        }

    fun load(courseId: String): VirtualCourse? =
        synchronized(lock) {
            if (!ID.matches(courseId)) return null
            val file = File(root, "$courseId.json")
            if (!file.isFile) return null
            (CourseValidator.validate(file.readText()) as? CourseValidation.Valid)?.course
        }

    /** 저장한 코스 전체. courseId 순서다. */
    fun list(): List<VirtualCourse> =
        synchronized(lock) {
            root
                .listFiles { f -> f.isFile && f.name.endsWith(".json") }
                .orEmpty()
                .map { it.name.removeSuffix(".json") }
                .sorted()
                .mapNotNull { load(it) }
        }

    /** 다음 실행에 쓸 준비 코스. 마지막에 저장한 코스다. */
    fun next(): VirtualCourse? =
        synchronized(lock) {
            File(root, NEXT)
                .takeIf { it.isFile }
                ?.readText()
                ?.trim()
                ?.let { load(it) }
        }

    /** 준비 코스를 쓴 시나리오 사본. 준비 코스가 없으면 그대로다. */
    fun applyTo(scenario: Scenario): Scenario = next()?.let { scenario.copy(course = it) } ?: scenario

    // 임시 파일에 다 쓴 뒤 이름을 바꿔 중간 상태가 남지 않게 한다.
    private fun write(
        target: File,
        text: String,
    ) {
        root.mkdirs()
        val temp = File(root, "${target.name}.tmp")
        temp.writeText(text)
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }

    private companion object {
        const val NEXT = "next.txt"
        val ID = Regex("[A-Za-z0-9_-]{1,64}")
    }
}
