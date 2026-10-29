package com.learnrun.core.data.network

import kotlinx.serialization.KSerializer
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * fake flavor 가짜 서버 상태를 앱 파일에 저장한다(S15P31E104-342).
 *
 * 가짜 서버가 상태를 메모리에만 두면 앱 프로세스가 다시 뜰 때 빈 서버로 돌아가 로컬 Room과 어긋난다.
 * 서버마다 `<directory>/<name>.json` 파일 하나를 쓰고, 임시 파일에 쓴 뒤 바꿔 끼워 쓰는 도중 꺼져도 이전 내용이 남는다.
 * 읽을 수 없는 파일(형식이 바뀐 이전 빌드 등)은 없는 것으로 보고 빈 서버로 시작한다. 앱 데이터를 지우면 함께 지워진다.
 */
class FakeServerStore(
    private val directory: File,
) {
    fun <T> read(
        name: String,
        serializer: KSerializer<T>,
    ): T? {
        val file = file(name)
        if (!file.isFile) return null
        return runCatching { NetworkJson.json.decodeFromString(serializer, file.readText()) }.getOrNull()
    }

    fun <T> write(
        name: String,
        serializer: KSerializer<T>,
        value: T,
    ) {
        directory.mkdirs()
        val temp = File(directory, "$name.json.tmp")
        temp.writeText(NetworkJson.json.encodeToString(serializer, value))
        Files.move(temp.toPath(), file(name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun file(name: String) = File(directory, "$name.json")

    companion object {
        /** 앱 files 아래 폴더 이름. */
        const val DIRECTORY = "fake-server"
        const val FOUNDATION = "foundation"
        const val ONBOARDING = "onboarding"
        const val STAGE = "stage"

        /** 가짜 서버마다 쓰는 파일 이름(확장자 제외). 015 반영 모드 백업이 함께 복사한다. */
        val NAMES = listOf(FOUNDATION, ONBOARDING, STAGE)
    }
}
