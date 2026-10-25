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

/** 앱 전용 파일에 마지막 준비값을 원자적으로 교체한다. 쓰기에 실패하면 이전 준비값을 보존한다. */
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
                        if (prep == null) DomainResult.Failure(DomainError.Unavailable()) else DomainResult.Success(prep)
                    }
                } catch (_: IOException) {
                    DomainResult.Failure(DomainError.Unavailable())
                }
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
