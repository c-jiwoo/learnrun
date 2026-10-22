package com.learnrun.core.data.report

import android.util.Log
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.PendingReportFinalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 앱 프로세스 시작 뒤 계정 DB가 처음 열릴 때마다(계정별 한 번) report가 없는 종료 run을 [PendingReportFinalizer]로 마무리한다.
 * 결과 화면이 닫히기 전에 프로세스가 죽어 종료 처리가 끊긴 기록을 다시 처리한다. [UploadHoldStartup]과 같은 방식이다.
 * 짧은 기록 판정은 판정 엔진이, "워치만" 수신 전 건너뛰기는 종료 처리가 맡는다. 같은 run을 결과 화면이 처리 중이면 그 처리를 기다린다.
 * app의 Application이 [install]한다.
 */
class PendingReportStartup(
    private val databases: UserDatabaseProvider,
    private val finalizer: PendingReportFinalizer,
    private val scope: CoroutineScope,
) {
    private val done = ConcurrentHashMap.newKeySet<Id>()

    fun install() {
        scope.launch {
            databases.current.filterNotNull().collect { opened ->
                if (done.add(opened.userId)) finalizeAll(opened)
            }
        }
    }

    private suspend fun finalizeAll(opened: UserDatabaseProvider.OpenedDatabase) {
        val ids =
            try {
                opened.database.runDao().endedWithoutReportIds(opened.userId.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "list failed: ${e.javaClass.simpleName}")
                return
            }
        for (id in ids) {
            // 계정이 바뀌면 멈춘다. 남은 기록은 다음 프로세스 시작 때 다시 본다.
            if (databases.current.value?.userId != opened.userId) return
            try {
                finalizer.finalize(id.toId())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "finalize failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val TAG = "PendingReportStartup"
    }
}
