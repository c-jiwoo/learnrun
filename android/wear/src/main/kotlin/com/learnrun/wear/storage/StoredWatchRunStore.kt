package com.learnrun.wear.storage

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunCodec
import com.learnrun.core.domain.model.RunId
import java.io.File
import java.io.IOException
import java.util.logging.Logger

/**
 * WATCH 기록을 runId별 파일로 보관한다(013 US6, T040, data-model 11절). 중간 저장·완료·전송 대기가 모두 여기 남는다.
 *
 * - 쓰기는 임시 파일에 쓴 뒤 이름을 바꿔 교체한다. 실패하면 이전 값을 보존하고 예외를 밖으로 내지 않는다.
 * - 읽을 수 없는 파일은 지운다. 그래야 새 기록이 같은 이름으로 저장될 수 있다.
 * - 삭제는 phone의 SAVED ACK 뒤에만 부른다(contracts/watch-transfer.md 4절).
 */
class StoredWatchRunStore(
    private val directory: File,
) {
    @Synchronized
    fun list(): List<StoredWatchRun> =
        (directory.listFiles { file -> file.name.endsWith(SUFFIX) } ?: emptyArray())
            .mapNotNull { file -> read(file) }
            .sortedBy { it.startedAt }

    @Synchronized
    fun get(runId: RunId): StoredWatchRun? = read(file(runId))

    @Synchronized
    fun save(run: StoredWatchRun): Boolean {
        val target = file(run.runId)
        val temp = File(directory, "${target.name}.tmp")
        return try {
            directory.mkdirs()
            temp.writeBytes(StoredWatchRunCodec.encode(run))
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) throw IOException("rename failed")
            }
            true
        } catch (e: IOException) {
            temp.delete()
            logger.warning("워치 기록 저장 실패: ${e.javaClass.simpleName}")
            false
        }
    }

    @Synchronized
    fun delete(runId: RunId) {
        file(runId).delete()
    }

    /** 계정 삭제 때 보관 기록을 모두 지운다(013 T047). 중간에 남은 임시 파일도 지운다. 남은 파일이 있으면 false다. */
    @Synchronized
    fun clear(): Boolean {
        directory.listFiles()?.forEach { it.delete() }
        return directory.listFiles().isNullOrEmpty()
    }

    private fun read(file: File): StoredWatchRun? {
        if (!file.exists()) return null
        val bytes =
            try {
                file.readBytes()
            } catch (e: IOException) {
                logger.warning("워치 기록 읽기 실패: ${e.javaClass.simpleName}")
                return null
            }
        val run = StoredWatchRunCodec.decode(bytes)
        if (run == null) file.delete()
        return run
    }

    private fun file(runId: RunId) = File(directory, "$runId$SUFFIX")

    companion object {
        const val DIRECTORY = "watch_runs"
        private const val SUFFIX = ".json"
        private val logger = Logger.getLogger(StoredWatchRunStore::class.java.name)
    }
}
