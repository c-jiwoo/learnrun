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
 * - 손상된 본문은 지우되 사용 표시는 남겨 같은 번호의 준비 정보가 재활성화되지 않게 한다.
 * - 삭제는 phone의 SAVED ACK 뒤에만 부른다(contracts/watch-transfer.md 4절).
 * - 사용한 runId는 별도 파일로 남겨 전송 후에도 같은 준비 정보로 새 달리기를 만들지 않는다. 계정 삭제 때 함께 지운다.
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

    /** 예전 버전이 저장한 기록도 사용한 준비로 본다. 전송 ACK로 본문을 지워도 사용 표시는 남는다. */
    @Synchronized
    fun wasStarted(runId: RunId): Boolean = usedFile(runId).exists() || file(runId).exists()

    /** 새 달리기만 생성한다. 화면을 연 뒤 같은 번호의 기록이 생겼어도 덮어쓰지 않는다. */
    @Synchronized
    fun create(run: StoredWatchRun): Boolean {
        if (wasStarted(run.runId)) return false
        return try {
            directory.mkdirs()
            // 다른 인스턴스가 같은 번호로 동시에 시작해도 한 번만 선점한다.
            if (!usedFile(run.runId).createNewFile()) return false
            save(run)
        } catch (e: IOException) {
            logger.warning("워치 기록 생성 실패: ${e.javaClass.simpleName}")
            false
        }
    }

    @Synchronized
    fun save(run: StoredWatchRun): Boolean {
        val target = file(run.runId)
        val temp = File(directory, "${target.name}.tmp")
        return try {
            directory.mkdirs()
            rememberUsed(usedFile(run.runId))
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
        val target = file(runId)
        if (!target.exists()) return
        try {
            // 이전 버전 기록도 본문 삭제 전에 사용 표시를 남긴다. 저장하지 못하면 원본을 유지한다.
            rememberUsed(usedFile(runId))
            target.delete()
        } catch (e: IOException) {
            logger.warning("워치 기록 사용 표시 저장 실패: ${e.javaClass.simpleName}")
        }
    }

    /** 센서가 시작을 거절한 경우에만 초기 기록과 사용 표시를 되돌린다. 갱신된 기록은 지우지 않는다. */
    @Synchronized
    fun discardFailedStart(initial: StoredWatchRun): Boolean {
        if (initial.tracking.endedAt != null || initial.tracking.elapsedMs != 0L) return false
        if (get(initial.runId) != initial) return false
        val target = file(initial.runId)
        if (!target.delete() && target.exists()) return false
        val used = usedFile(initial.runId)
        return used.delete() || !used.exists()
    }

    /** 계정 삭제 때 보관 기록·사용 표시·임시 파일을 모두 지운다(013 T047). 남은 파일이 있으면 false다. */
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
        if (run == null) discardCorrupted(file)
        return run
    }

    /** 사용 표시를 남긴 뒤에만 손상된 본문을 지운다. 표시를 못 남기면 본문을 둬서 같은 번호의 준비 정보가 재활성화되지 않게 한다. */
    private fun discardCorrupted(file: File) {
        try {
            rememberUsed(File(directory, file.name.removeSuffix(SUFFIX) + USED_SUFFIX))
            file.delete()
        } catch (e: IOException) {
            logger.warning("손상된 워치 기록 사용 표시 저장 실패: ${e.javaClass.simpleName}")
        }
    }

    private fun file(runId: RunId) = File(directory, "$runId$SUFFIX")

    private fun usedFile(runId: RunId) = File(directory, "$runId$USED_SUFFIX")

    private fun rememberUsed(marker: File) {
        if (!marker.exists()) marker.createNewFile()
        if (!marker.isFile) throw IOException("cannot persist used runId")
    }

    companion object {
        const val DIRECTORY = "watch_runs"
        private const val SUFFIX = ".json"
        private const val USED_SUFFIX = ".used"
        private val logger = Logger.getLogger(StoredWatchRunStore::class.java.name)
    }
}
