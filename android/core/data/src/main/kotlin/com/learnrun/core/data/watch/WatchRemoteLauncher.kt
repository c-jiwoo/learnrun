package com.learnrun.core.data.watch

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.wear.remote.interactions.RemoteActivityHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/**
 * phone 설정에서 워치 화면을 연다(013 US1-1·US5-3·US5-4). 워치 앱은 phone 앱과 applicationId가 같다.
 * [nodeId]가 null이면 연결된 모든 워치에 보낸다. 실패하면 false를 돌려주고 phone에서 대신할 화면은 호출하는 쪽이 정한다.
 */
class WatchRemoteLauncher(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val helper = RemoteActivityHelper(appContext)

    /** 워치 Play 스토어의 런런 앱 화면. */
    suspend fun openStore(nodeId: String?): Boolean = start(storeIntent(appContext.packageName), nodeId)

    /** 워치의 런런 앱. 앱이 열리면 측정 권한이 없을 때 바로 묻는다. */
    suspend fun openApp(nodeId: String?): Boolean =
        start(Intent(Intent.ACTION_VIEW, Uri.parse(WATCH_APP_URI)).addCategory(Intent.CATEGORY_BROWSABLE), nodeId)

    private suspend fun start(
        intent: Intent,
        nodeId: String?,
    ): Boolean =
        try {
            val future = helper.startRemoteActivity(intent, nodeId)
            suspendCancellableCoroutine { continuation ->
                future.addListener(
                    { continuation.resume(runCatching { future.get() }.isSuccess) },
                    Executor(Runnable::run),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    companion object {
        // wear/src/main/AndroidManifest.xml의 WearMainActivity intent-filter와 같아야 한다.
        const val WATCH_APP_URI = "learnrun://watch/permission"

        /** Play 스토어 앱 화면. 워치에 못 보내면 phone에서 열어 "다른 기기에 설치"로 받게 한다. */
        fun storeIntent(packageName: String): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).addCategory(Intent.CATEGORY_BROWSABLE)
    }
}
