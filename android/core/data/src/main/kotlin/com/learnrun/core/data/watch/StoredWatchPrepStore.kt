package com.learnrun.core.data.watch

import android.util.AtomicFile
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * 앱 전용 파일에 마지막 준비값을 원자적으로 교체한다. 쓰기에 실패하면 이전 준비값을 보존한다.
 * 파일은 있는데 디코딩할 수 없으면(손상·프로토콜 변경) 그 파일을 지우고 이전 값이 없는 것으로 본다. 그래야 다음 준비값으로 복구할 수 있다.
 * 읽기 자체가 실패한 IO 오류만 실패로 알린다.
 */
class StoredWatchPrepStore(
    directory: File,
) : WatchPrepStore {
    private val file = AtomicFile(File(directory, "watch_prerun.json"))
    private val mutex = Mutex()

    override suspend fun read(): DomainResult<WatchPrepEnvelope?> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
                        DomainResult.Success(null)
                    } else {
                        val prep = WatchMessageCodec.decode(file.readFully()) as? WatchPrepEnvelope
                        // 읽을 수 없는 파일을 남겨 두면 플랫폼에 따라 다음 쓰기의 교체가 막힐 수 있어 바로 지운다.
                        if (prep == null) file.delete()
                        DomainResult.Success(prep)
                    }
                } catch (_: IOException) {
                    DomainResult.Failure(DomainError.Unavailable())
                }
            }
        }

    override suspend fun clear(): DomainResult<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                // AtomicFile.delete는 본 파일과 .bak을 함께 지운다. 지울 게 없어도 성공이다.
                file.delete()
                if (file.baseFile.exists()) DomainResult.Failure(DomainError.Unavailable()) else DomainResult.Success(Unit)
            }
        }

    override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val bytes = requireNotNull(WatchMessageCodec.encode(envelope))
                var stream: java.io.FileOutputStream? = null
                try {
                    stream = file.startWrite()
                    stream.write(bytes)
                    file.finishWrite(stream)
                    DomainResult.Success(Unit)
                } catch (_: IOException) {
                    file.failWrite(stream)
                    DomainResult.Failure(DomainError.Unavailable())
                }
            }
        }
}
