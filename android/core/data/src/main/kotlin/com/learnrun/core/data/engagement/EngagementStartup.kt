package com.learnrun.core.data.engagement

import android.util.Log
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 앱 프로세스 시작 뒤 계정 DB가 처음 열릴 때마다(계정별 한 번) 지난 주들을 판정한다(FR-012, T039).
 * 앱이 꺼져 있던 동안 끝난 주를 여기서 순서대로 닫는다. 009 UploadHoldStartup과 같은 방식이고 app의 Application이 [install]한다.
 */
class EngagementStartup(
    private val databases: UserDatabaseProvider,
    private val evaluator: StreakEvaluator,
    private val scope: CoroutineScope,
    private val cleanup: EngagementSessionCleanup? = null,
) {
    private val done = ConcurrentHashMap.newKeySet<Id>()

    fun install() {
        cleanup?.install()
        scope.launch {
            databases.current.filterNotNull().collect { opened ->
                if (!done.add(opened.userId)) return@collect
                try {
                    evaluator.evaluate(opened.database, opened.userId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "streak evaluate failed: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    private companion object {
        const val TAG = "EngagementStartup"
    }
}
