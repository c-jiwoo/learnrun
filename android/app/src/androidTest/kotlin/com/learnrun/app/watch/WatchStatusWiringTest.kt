package com.learnrun.app.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T012: 005 시작 화면이 받는 [com.learnrun.core.domain.watch.WatchStatusProvider]와 설정 화면이 쓰는 연결 adapter가
 * 앱 그래프에서 같은 인스턴스인지 본다(013 contracts/watch-prerun.md 1절). 둘이 다르면 설정에서 연결해도 005 잠금이 풀리지 않는다.
 */
@RunWith(AndroidJUnit4::class)
class WatchStatusWiringTest {
    private val graph =
        EntryPointAccessors.fromApplication(ApplicationProvider.getApplicationContext<Context>(), WatchEntryPoint::class.java)

    @Test
    fun prerunAndSettingsShareOneConnection() {
        assertSame(graph.phoneWatchConnection(), graph.watchStatusProvider())
        assertSame(graph.watchStatusProvider(), graph.watchStatusProvider())
    }

    @Test
    fun statusIsAvailableWithoutWatch() {
        // 에뮬레이터처럼 워치가 없어도 구독하자마자 상태 하나를 받는다.
        val status = runBlocking { withTimeout(5_000) { graph.watchStatusProvider().observe().first() } }

        assertNotNull(status)
    }

    @Test
    fun coordinatorIsSingleton() {
        assertSame(graph.watchPermissionCoordinator(), graph.watchPermissionCoordinator())
    }
}
