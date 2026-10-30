package com.learnrun.app.watch

import dagger.multibindings.StringKey
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * app 모듈의 @HiltWorker가 HiltWorkerFactory 맵에 들어가는지 본다.
 *
 * 맵 binding(`<Worker>_HiltModule`)은 androidx.hilt 컴파일러가 만든다. app에 그 컴파일러가 빠지면 HiltWorkerFactory가 null을 돌려주고
 * WorkManager가 (Context, WorkerParameters) 생성자를 리플렉션으로 찾다가 "Could not create Worker"로 실패한다.
 */
class HiltWorkerBindingTest {
    @Test
    fun `app 모듈의 HiltWorker는 HiltWorkerFactory 맵에 클래스 이름으로 등록된다`() {
        listOf(WatchSyncWorker::class.java, WatchDeletionRetryWorker::class.java).forEach { worker ->
            val module = runCatching { Class.forName("${worker.name}_HiltModule") }.getOrNull()
            assertTrue(module != null, "${worker.simpleName}_HiltModule이 생성되지 않았다")
            val keys = module!!.declaredMethods.mapNotNull { it.getAnnotation(StringKey::class.java)?.value }
            assertTrue(worker.name in keys, "${worker.simpleName}가 HiltWorkerFactory 맵 키에 없다: $keys")
        }
    }
}
