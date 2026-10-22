package com.learnrun.core.data.report

import android.util.Log
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.ReleaseStaleUploadHolds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 앱 프로세스 시작 뒤 계정 DB가 처음 열릴 때마다(계정별 한 번) [ReleaseStaleUploadHolds]를 부른다(009 research 15절 "앱 종료").
 * 계정 DB는 Application.onCreate가 아니라 세션 복원·로그인 때 열리므로 열리는 것을 기다렸다가 푼다.
 * 푼 hold가 있으면 저장소가 sync를 깨운다. 같은 프로세스에서 나중에 생긴 hold는 결과 화면이 풀므로 다시 부르지 않는다.
 * app의 Application이 [install]한다.
 */
class UploadHoldStartup(
    private val databases: UserDatabaseProvider,
    private val releaseStale: ReleaseStaleUploadHolds,
    private val scope: CoroutineScope,
) {
    private val done = ConcurrentHashMap.newKeySet<Id>()

    fun install() {
        scope.launch {
            databases.current
                .map { it?.userId }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { userId -> if (done.add(userId)) release() }
        }
    }

    private suspend fun release() {
        try {
            val result = releaseStale()
            // 실패하면 hold가 남아 다음 프로세스 시작 때 다시 푼다. 그동안 그 run은 start만 나간다.
            if (result is DomainResult.Failure) Log.w(TAG, "release failed: ${result.error.javaClass.simpleName}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "release failed: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "UploadHoldStartup"
    }
}
