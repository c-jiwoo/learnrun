package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.GrantState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant

class WatchConnectionTest {
    private val earlier = Instant.parse("2026-10-20T06:00:00Z")
    private val later = Instant.parse("2026-10-21T06:00:00Z")

    private fun watch(
        nodeId: String = "watch-1",
        supported: Boolean = true,
        appInstalled: Boolean = true,
        exercisePermission: GrantState = GrantState.GRANTED,
        healthConnectHeartRate: GrantState = GrantState.GRANTED,
        healthConnectWeight: GrantState = GrantState.GRANTED,
        lastConnectedAt: Instant? = earlier,
    ) = WatchCapabilities(
        nodeId = nodeId,
        model = "SM-R920",
        supported = supported,
        appInstalled = appInstalled,
        exercisePermission = exercisePermission,
        healthConnectHeartRate = healthConnectHeartRate,
        healthConnectWeight = healthConnectWeight,
        lastConnectedAt = lastConnectedAt,
    )

    private fun resolve(
        watches: List<WatchCapabilities>,
        reachable: Set<String> = watches.map { it.nodeId }.toSet(),
        linked: Boolean = true,
    ) = WatchConnection.resolve(watches, reachable, linked)

    @Nested
    inner class Status {
        @Test
        fun `페어링된 워치가 없으면 NOT_PAIRED이고 이유는 워치 없음이다`() {
            val state = resolve(emptyList())

            assertEquals(WatchStatus.NOT_PAIRED, state.status)
            assertEquals(WatchSetupIssue.NO_WATCH, state.issue)
            assertNull(state.watch)
        }

        @Test
        fun `지원하지 않는 모델만 있으면 NOT_PAIRED이고 이유는 지원하지 않는 모델이다`() {
            val state = resolve(listOf(watch(supported = false)))

            assertEquals(WatchStatus.NOT_PAIRED, state.status)
            assertEquals(WatchSetupIssue.UNSUPPORTED_MODEL, state.issue)
        }

        @Test
        fun `사용자가 연결하지 않았으면 쓸 수 있는 워치가 있어도 NOT_PAIRED다`() {
            val state = resolve(listOf(watch()), linked = false)

            assertEquals(WatchStatus.NOT_PAIRED, state.status)
            assertEquals(WatchSetupIssue.NOT_LINKED, state.issue)
            assertEquals("watch-1", state.watch?.nodeId)
        }

        @Test
        fun `워치 앱이 없으면 NOT_PAIRED이고 설치를 안내한다`() {
            val state = resolve(listOf(watch(appInstalled = false)))

            assertEquals(WatchStatus.NOT_PAIRED, state.status)
            assertEquals(WatchSetupIssue.APP_NOT_INSTALLED, state.issue)
        }

        @Test
        fun `측정 권한이 없으면 NO_PERMISSION이다`() {
            val state = resolve(listOf(watch(exercisePermission = GrantState.DENIED)))

            assertEquals(WatchStatus.NO_PERMISSION, state.status)
            assertEquals(WatchSetupIssue.EXERCISE_PERMISSION_DENIED, state.issue)
        }

        @Test
        fun `연결한 워치와 통신할 수 없으면 DISCONNECTED다`() {
            val state = resolve(listOf(watch()), reachable = emptySet())

            assertEquals(WatchStatus.DISCONNECTED, state.status)
            assertEquals(WatchSetupIssue.UNREACHABLE, state.issue)
        }

        @Test
        fun `통신이 끊기면 마지막으로 알던 설치·권한 상태보다 끊김을 먼저 알린다`() {
            val state =
                resolve(
                    listOf(watch(appInstalled = false, exercisePermission = GrantState.DENIED)),
                    reachable = emptySet(),
                )

            assertEquals(WatchStatus.DISCONNECTED, state.status)
        }

        @Test
        fun `앱과 측정 권한이 있고 통신되면 CONNECTED이고 이유가 없다`() {
            val state = resolve(listOf(watch()))

            assertEquals(WatchStatus.CONNECTED, state.status)
            assertNull(state.issue)
            assertTrue(state.status.canUseWatchModes)
        }

        @Test
        fun `Health Connect 권한 거절은 연결 상태에 영향을 주지 않는다`() {
            val state =
                resolve(
                    listOf(
                        watch(
                            healthConnectHeartRate = GrantState.DENIED,
                            healthConnectWeight = GrantState.DENIED,
                        ),
                    ),
                )

            assertEquals(WatchStatus.CONNECTED, state.status)
            assertNull(state.issue)
            assertEquals(GrantState.DENIED, state.watch?.healthConnectHeartRate)
        }

        @Test
        fun `미페어링부터 연결·끊김·해제까지 상태가 차례로 바뀐다`() {
            val steps =
                listOf(
                    resolve(emptyList()),
                    resolve(listOf(watch(exercisePermission = GrantState.DENIED))),
                    resolve(listOf(watch())),
                    resolve(listOf(watch()), reachable = emptySet()),
                    resolve(listOf(watch()), linked = false),
                )

            assertEquals(
                listOf(
                    WatchStatus.NOT_PAIRED,
                    WatchStatus.NO_PERMISSION,
                    WatchStatus.CONNECTED,
                    WatchStatus.DISCONNECTED,
                    WatchStatus.NOT_PAIRED,
                ),
                steps.map { it.status },
            )
        }
    }

    @Nested
    inner class ActiveWatch {
        @Test
        fun `지원 워치가 여럿이면 마지막으로 연결한 워치를 고른다`() {
            val old = watch(nodeId = "old", lastConnectedAt = earlier)
            val recent = watch(nodeId = "recent", lastConnectedAt = later)

            assertEquals("recent", WatchConnection.activeWatch(listOf(old, recent))?.nodeId)
            assertEquals("recent", WatchConnection.activeWatch(listOf(recent, old))?.nodeId)
        }

        @Test
        fun `연결한 적 없는 워치보다 연결한 적 있는 워치를 고른다`() {
            val never = watch(nodeId = "never", lastConnectedAt = null)
            val known = watch(nodeId = "known", lastConnectedAt = earlier)

            assertEquals("known", WatchConnection.activeWatch(listOf(never, known))?.nodeId)
        }

        @Test
        fun `연결 시각이 같으면 nodeId 순으로 같은 워치를 고른다`() {
            val a = watch(nodeId = "a", lastConnectedAt = null)
            val b = watch(nodeId = "b", lastConnectedAt = null)

            assertEquals("a", WatchConnection.activeWatch(listOf(b, a))?.nodeId)
            assertEquals("a", WatchConnection.activeWatch(listOf(a, b))?.nodeId)
        }

        @Test
        fun `더 최근에 연결했더라도 지원하지 않는 워치는 고르지 않는다`() {
            val unsupported = watch(nodeId = "old-model", supported = false, lastConnectedAt = later)
            val supported = watch(nodeId = "galaxy", lastConnectedAt = earlier)

            assertEquals("galaxy", WatchConnection.activeWatch(listOf(unsupported, supported))?.nodeId)
        }

        @Test
        fun `상태는 고른 워치 기준으로 정한다`() {
            val offline = watch(nodeId = "recent", lastConnectedAt = later)
            val online = watch(nodeId = "old", lastConnectedAt = earlier)

            val state = resolve(listOf(offline, online), reachable = setOf("old"))

            assertEquals("recent", state.watch?.nodeId)
            assertEquals(WatchStatus.DISCONNECTED, state.status)
        }
    }

    @Nested
    inner class SupportedModel {
        @Test
        fun `Wear OS 3(API 30) 이상이면 지원한다`() {
            assertTrue(WatchConnection.isSupported(wearSdkInt = 30))
            assertTrue(WatchConnection.isSupported(wearSdkInt = 34))
        }

        @Test
        fun `Wear OS 3보다 낮으면 지원하지 않는다`() {
            assertFalse(WatchConnection.isSupported(wearSdkInt = 28))
        }

        @Test
        fun `워치 앱이 아직 SDK를 알리지 않았으면 지원하는 것으로 보고 설치를 안내한다`() {
            // 워치 앱은 minSdk 30이라 설치되면 SDK를 알린다. 알리기 전에는 막지 않는다.
            assertTrue(WatchConnection.isSupported(wearSdkInt = null))
        }
    }
}
