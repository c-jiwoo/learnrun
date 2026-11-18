package com.learnrun.app.simulator.server

import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// T049~T052·T065·T071·T072: 대시보드 shell이 참조하는 정적 파일을 실제 debug assets에서 모두 받을 수 있다. 외부 CDN을 참조하지 않는다.
class DashboardAssetsTest {
    // Gradle 단위 테스트의 작업 디렉터리는 모듈 폴더다.
    private val root = File("src/debug/assets/simulator")
    private val server =
        SimulatorServer(
            assets = { path -> File(root, path).takeIf { it.isFile }?.inputStream() },
            observations = { ObservationStream("sim-1", snapshotState = { JsonObject(emptyMap()) }) },
            port = 0,
        )

    @AfterEach
    fun tearDown() = server.close()

    @Test
    fun `index가 참조하는 정적 파일을 모두 준다`() {
        server.open()
        val port = server.listeningPort
        val index = RawHttp.request(port, "GET", "/")
        assertEquals(200, index.status)

        val references = Regex("""(?:src|href)="(/assets/[^"]+)"""").findAll(index.body).map { it.groupValues[1] }.toList()
        assertTrue(references.size >= 12, "참조: $references")
        references.forEach { path ->
            assertEquals(200, RawHttp.request(port, "GET", path).status, path)
        }
        // 런타임 CDN을 쓰지 않는다. OSM 타일만 HTTPS로 받는다.
        assertTrue(!index.body.contains("cdn.") && !index.body.contains("unpkg"))
        val scripts =
            listOf(
                "app.js",
                "map.js",
                "charts.js",
                "status.js",
                "controls.js",
                "gpx.js",
                "course.js",
                "judgement.js",
                "execution.js",
            ).joinToString("\n") {
                File(root, it).readText()
            }
        assertEquals(
            listOf("https://tile.openstreetmap.org"),
            Regex("""https?://[a-z0-9.-]+""")
                .findAll(scripts)
                .map {
                    it.value
                }.distinct()
                .toList(),
        )
    }

    @Test
    fun `토큰과 세션 키를 브라우저 저장소나 URL에 넣지 않는다`() {
        val app = File(root, "app.js").readText()

        // 설명 주석이 아니라 실제 사용을 본다.
        assertTrue(!app.contains("localStorage.") && !app.contains("sessionStorage.") && !app.contains("document.cookie"))
        assertTrue(!Regex("""[?&](token|sessionKey)=""").containsMatchIn(app))
        // 연결 명령의 #token= 은 읽자마자 주소에서 지운다(T094).
        assertTrue(app.contains("#token=") && app.contains("history.replaceState"))
    }
}
