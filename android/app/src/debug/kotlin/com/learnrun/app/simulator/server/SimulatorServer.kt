package com.learnrun.app.simulator.server

import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.core.simulator.course.CourseResources
import com.learnrun.core.simulator.course.CourseValidation
import com.learnrun.core.simulator.course.CourseValidator
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import fi.iki.elonen.NanoWSD
import fi.iki.elonen.NanoWSD.WebSocket
import fi.iki.elonen.NanoWSD.WebSocketFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.BindException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 015 웹 대시보드용 로컬 서버(web-protocol 1절, research 6절). debug 앱에서 켠 동안만 `127.0.0.1:18765`에 연다.
 *
 * - 정적 shell·vendor는 debug assets `simulator/` 아래에서 준다. 경로 traversal은 거절한다.
 * - `POST /session`에 앱 화면의 토큰을 내면 세션 키를 준다. 조회 API는 `Authorization: Bearer <세션 키>`가 있어야 한다.
 * - `GET /ws`는 Origin을 보고 upgrade한 뒤 첫 메시지 auth를 5초 안에 받아야 한다. 인증 뒤 관찰 스트림을 구독하고, 새 실행이 시작되면 [follow]로 다시 붙게 한다.
 * - 인증한 소켓의 조작 명령은 [CommandProcessor]로 넘긴다. 응답은 command.result로 관찰 스트림에 쌓여 구독한 소켓에 간다.
 * - `GET /executions/{id}/export`는 조작 이력을 합친 새 시나리오와 결과를 준다(T063).
 * - 코스 명령(course.save)은 실행과 무관해 [CourseCommands]가 받고 응답을 보낸 소켓에만 준다. `GET /courses`는 기본·저장 코스를 준다(T070).
 * - WS 메시지는 1MiB까지 받는다. 넘으면 SIZE_LIMIT으로 거절한다.
 * - 모든 요청은 Host·Origin을 검사한다. CORS 헤더는 내지 않는다.
 * - 포트가 이미 쓰이면 [PortInUseException]이다. 다른 인터페이스·포트로 옮기지 않는다.
 */
class SimulatorServer(
    private val assets: (String) -> InputStream?,
    private val observations: () -> ObservationStream?,
    private val commands: () -> CommandProcessor? = { null },
    private val exports: (String) -> JsonObject? = { null },
    courses: CourseStore? = null,
    host: String = LOOPBACK,
    port: Int = PORT,
    private val authTimeoutMs: Long = AUTH_TIMEOUT_MS,
    /** 앱에 든 시나리오 목록(GET /scenarios). */
    private val scenarios: () -> JsonArray = { JsonArray(emptyList()) },
    /** 실행 id의 판정(GET /executions/{id}/judgement). 판정 전이면 null이다. */
    private val judgements: (String) -> JsonObject? = { null },
    /** 웹 실행 시작·중단(execution.start·stop). 없으면 FEATURE_UNAVAILABLE이다. */
    private val executions: WebExecutionControl? = null,
    /** 서버를 켠 동안 토큰을 적어 두는 앱 전용 파일. 연결 명령(scripts/simulator_connect.py)이 run-as로 읽는다. */
    private val tokenFile: File? = null,
) : NanoWSD(host, port) {
    class PortInUseException(
        cause: IOException,
    ) : IOException("포트 ${PORT}을 이미 쓰고 있다", cause)

    private val courseStore = courses
    private val courseCommands = courses?.let(::CourseCommands)
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val timers = Executors.newSingleThreadScheduledExecutor { Thread(it, "simulator-ws-timer").apply { isDaemon = true } }

    val access = SimulatorAccess(port = { listeningPort }, onSessionReplaced = ::closeSockets)

    /** 서버를 열고 앱 화면에 보일 토큰을 돌려준다. */
    fun open(): String {
        try {
            start(SOCKET_READ_TIMEOUT, true)
        } catch (e: BindException) {
            throw PortInUseException(e)
        }
        // 소켓 읽기는 SOCKET_READ_TIMEOUT(5초) 동안 받은 게 없으면 끊긴다. 브라우저는 조작할 때만 보내므로 ping으로 pong을 받아 이어 둔다.
        timers.scheduleWithFixedDelay(::keepAlive, PING_INTERVAL_MS, PING_INTERVAL_MS, TimeUnit.MILLISECONDS)
        val token = access.issueToken()
        tokenFile?.let { file ->
            file.parentFile?.mkdirs()
            file.writeText(token)
        }
        return token
    }

    private fun keepAlive() = sockets.toList().forEach { it.keepAlive() }

    /** 소켓을 닫고 토큰·세션을 버린다. */
    fun close() {
        tokenFile?.delete()
        access.revoke()
        closeSockets()
        stop()
        timers.shutdownNow()
    }

    /**
     * 새 실행이 시작되면 다른 실행을 보던 인증 소켓을 닫는다. 구독은 인증 때만 하므로, 실행 전에 붙은 대시보드는 그대로 두면
     * 새 실행 id를 몰라 명령을 보내지 못한다. 정책 위반(1008)이 아닌 코드로 닫아 브라우저가 같은 세션 키로 다시 붙게 한다.
     */
    fun follow(stream: ObservationStream?) {
        if (stream == null) return
        // 앱 메인 스레드에서 부르므로 소켓 쓰기는 서버 타이머 스레드에서 한다. 서버를 끈 뒤면 할 일이 없다.
        runCatching { timers.execute { sockets.toList().forEach { it.follow(stream) } } }
    }

    private fun closeSockets() {
        sockets.toList().forEach { it.closeQuietly("다른 세션이 열렸거나 서버를 껐다") }
    }

    override fun serve(session: IHTTPSession): Response {
        val headers = session.headers
        if (!access.isAllowedHost(headers["host"]) || !access.isAllowedOrigin(headers["origin"])) {
            return error(Response.Status.FORBIDDEN, "UNAUTHORIZED", "허용하지 않은 Host·Origin이다")
        }
        if (isWebsocketRequested(session) && session.uri != "/ws") return error(Response.Status.NOT_FOUND, "NOT_FOUND", "없는 경로")
        return super.serve(session)
    }

    override fun serveHttp(session: IHTTPSession): Response {
        val uri = session.uri
        return when {
            session.method == Method.GET && uri == "/" -> asset("index.html")
            session.method == Method.GET && uri.startsWith("/assets/") -> asset(uri.removePrefix("/assets/"))
            session.method == Method.POST && uri == "/session" -> openSession(session)
            session.method == Method.GET && uri.startsWith("/executions/") -> execution(session)
            session.method == Method.GET && uri == "/courses" -> courseList(session)
            session.method == Method.GET && uri == "/scenarios" -> scenarioList(session)
            else -> error(Response.Status.NOT_FOUND, "NOT_FOUND", "없는 경로")
        }
    }

    override fun openWebSocket(handshake: IHTTPSession): WebSocket = Socket(handshake)

    private fun asset(path: String): Response {
        if (!SAFE_PATH.matches(path) || path.split('/').any { it == ".." || it == "." || it.isEmpty() }) {
            return error(Response.Status.FORBIDDEN, "INVALID_VALUE", "허용하지 않은 경로")
        }
        val stream = assets(path) ?: return error(Response.Status.NOT_FOUND, "NOT_FOUND", "없는 파일")
        return newChunkedResponse(Response.Status.OK, mimeOf(path), stream).also { it.addHeader("X-Content-Type-Options", "nosniff") }
    }

    private fun openSession(session: IHTTPSession): Response {
        val body = readBody(session) ?: return error(Response.Status.BAD_REQUEST, "INVALID_VALUE", "본문이 JSON이 아니다")
        val token = (body["token"] as? JsonPrimitive)?.contentOrNull
        val key = access.openSession(token) ?: return error(Response.Status.UNAUTHORIZED, "UNAUTHORIZED", "토큰이 맞지 않는다")
        return json(Response.Status.OK, JsonObject(mapOf("sessionKey" to JsonPrimitive(key))))
    }

    private fun execution(session: IHTTPSession): Response {
        if (!access.isAuthorized(session.headers["authorization"])) return error(Response.Status.UNAUTHORIZED, "UNAUTHORIZED", "세션 키가 없다")
        val parts = session.uri.removePrefix("/executions/").split('/')
        if (parts.size != 2) return error(Response.Status.NOT_FOUND, "NOT_FOUND", "없는 경로")
        val (id, action) = parts
        if (action == "judgement") {
            val judged = judgements(id) ?: return error(Response.Status.NOT_FOUND, "NOT_JUDGED", "실행 $id 는 아직 판정하지 않았다")
            return json(Response.Status.OK, judged)
        }
        val stream = observations()
        if (stream == null || stream.simulationId != id) return error(Response.Status.NOT_FOUND, "RUN_NOT_FOUND", "실행 $id 를 찾지 못했다")
        return when (action) {
            "snapshot" -> {
                val (state, boundary) = stream.snapshot()
                json(Response.Status.OK, JsonObject(state + ("snapshotSequence" to JsonPrimitive(boundary))))
            }

            "events" -> {
                val after = session.parameters["afterSequence"]?.firstOrNull()?.toLongOrNull() ?: 0L
                val limit = session.parameters["limit"]?.firstOrNull()?.toIntOrNull() ?: ObservationStream.MAX_PAGE
                val page = stream.events(after, limit)
                json(
                    Response.Status.OK,
                    JsonObject(mapOf("events" to JsonArray(page.map { Json.parseToJsonElement(stream.envelope(it)) }))),
                )
            }

            "export" -> {
                exports(id)?.let { body ->
                    json(Response.Status.OK, body).also {
                        it.addHeader("Content-Disposition", "attachment; filename=\"simulation-$id.json\"")
                    }
                } ?: error(Response.Status.CONFLICT, "FEATURE_UNAVAILABLE", "실행 $id 는 내보낼 원본 시나리오가 없다")
            }

            else -> {
                error(Response.Status.NOT_FOUND, "NOT_FOUND", "없는 경로")
            }
        }
    }

    private fun scenarioList(session: IHTTPSession): Response {
        if (!access.isAuthorized(session.headers["authorization"])) return error(Response.Status.UNAUTHORIZED, "UNAUTHORIZED", "세션 키가 없다")
        return json(Response.Status.OK, JsonObject(mapOf("scenarios" to scenarios())))
    }

    // 기본 코스 3종과 저장한 코스, 다음 실행에 쓸 준비 코스 id.
    private fun courseList(session: IHTTPSession): Response {
        if (!access.isAuthorized(session.headers["authorization"])) return error(Response.Status.UNAUTHORIZED, "UNAUTHORIZED", "세션 키가 없다")
        val store = courseStore ?: return error(Response.Status.NOT_FOUND, "FEATURE_UNAVAILABLE", "코스 저장소가 없다")
        val defaults =
            CourseResources.NAMES.mapNotNull { name ->
                (CourseResources.load(name) as? CourseValidation.Valid)?.let { CourseValidator.toJson(it.course) }
            }
        return json(
            Response.Status.OK,
            JsonObject(
                mapOf(
                    "defaults" to JsonArray(defaults),
                    "saved" to JsonArray(store.list().map { CourseValidator.toJson(it) }),
                    "next" to (store.next()?.courseId?.let(::JsonPrimitive) ?: JsonNull),
                ),
            ),
        )
    }

    private fun readBody(session: IHTTPSession): JsonObject? {
        val length = session.headers["content-length"]?.toIntOrNull() ?: return null
        if (length !in 1..MAX_BODY_BYTES) return null
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = session.inputStream.read(bytes, read, length - read)
            if (n < 0) return null
            read += n
        }
        return runCatching { Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject }.getOrNull()
    }

    /** 웹 소켓 하나. 첫 메시지 auth를 받기 전에는 다른 메시지를 거절하고, [authTimeoutMs] 안에 오지 않으면 닫는다. */
    private inner class Socket(
        handshake: IHTTPSession,
    ) : WebSocket(handshake),
        ObservationClient {
        @Volatile private var authenticated = false
        private var timeout: ScheduledFuture<*>? = null
        private var subscription: ObservationStream.Subscription? = null

        // 인증 때 구독한 실행. 실행이 없을 때 붙었으면 null이다.
        @Volatile private var watching: ObservationStream? = null

        override fun onOpen() {
            sockets += this
            timeout = timers.schedule({ if (!authenticated) closeQuietly("인증 시간이 지났다") }, authTimeoutMs, TimeUnit.MILLISECONDS)
        }

        override fun onMessage(message: WebSocketFrame) {
            if (authenticated && message.textPayload.toByteArray(Charsets.UTF_8).size > MAX_FRAME_BYTES) {
                reject("SIZE_LIMIT", "메시지는 ${MAX_FRAME_BYTES}바이트 이하여야 한다")
                return
            }
            val body = runCatching { Json.parseToJsonElement(message.textPayload).jsonObject }.getOrNull()
            if (body == null || body["protocolVersion"]?.jsonPrimitive?.contentOrNull != ObservationStream.PROTOCOL_VERSION) {
                reject("VERSION_UNSUPPORTED", "protocolVersion이 ${ObservationStream.PROTOCOL_VERSION}이 아니다")
                return
            }
            val type = body["type"]?.jsonPrimitive?.contentOrNull
            if (!authenticated) {
                val key = (body["payload"] as? JsonObject)?.get("sessionKey")?.jsonPrimitive?.contentOrNull
                if (type != "auth" || !access.isValidSession(key)) {
                    closeQuietly("인증하지 않았다")
                    return
                }
                authenticated = true
                timeout?.cancel(false)
                observations()?.let {
                    watching = it
                    subscription = it.subscribe(this)
                }
                return
            }
            // 웹 실행 시작·중단. 응답은 누적 로그에 쌓지 않고 보낸 소켓에만 보낸다(course.save와 같다).
            if (type == EXECUTION_START || type == EXECUTION_STOP) {
                val control = executions ?: return reject("FEATURE_UNAVAILABLE", "웹 실행을 지원하지 않는다", body["requestId"])
                val payload = body["payload"] as? JsonObject
                val outcome =
                    if (type == EXECUTION_STOP) {
                        control.stop()
                    } else {
                        val name = (payload?.get("scenario") as? JsonPrimitive)?.contentOrNull
                        val speed = (payload?.get("speed") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                        if (name == null || speed == null) {
                            WebExecutionControl.Outcome.Rejected("INVALID_VALUE", "scenario와 speed가 필요하다")
                        } else {
                            control.start(name, speed)
                        }
                    }
                when (outcome) {
                    WebExecutionControl.Outcome.Applied -> {
                        deliver(
                            resultMessage(
                                JsonObject(
                                    mapOf(
                                        "requestId" to (body["requestId"] ?: JsonNull),
                                        "status" to JsonPrimitive("APPLIED"),
                                        "errors" to JsonArray(emptyList()),
                                    ),
                                ),
                            ),
                        )
                    }

                    is WebExecutionControl.Outcome.Rejected -> {
                        reject(outcome.code, outcome.message, body["requestId"])
                    }
                }
                return
            }
            if (type?.startsWith("course.") == true) {
                val handler = courseCommands
                if (handler ==
                    null
                ) {
                    reject("FEATURE_UNAVAILABLE", "코스 저장소가 없다", body["requestId"])
                } else {
                    deliver(resultMessage(handler.handle(body)))
                }
                return
            }
            // 응답은 관찰 스트림으로 간다. 실행이 없거나 끝나 스트림에 쌓지 않을 때만 바로 보낸다.
            val processor = commands()
            if (processor == null) {
                reject("INVALID_STATE", "진행 중인 실행이 없다", body["requestId"])
                return
            }
            val result = processor.handle(body)
            if (processor.closed) deliver(resultMessage(result))
        }

        private fun reject(
            code: String,
            message: String,
            requestId: JsonElement? = null,
        ) {
            val payload =
                JsonObject(
                    mapOf(
                        "requestId" to (requestId ?: JsonNull),
                        "status" to JsonPrimitive("REJECTED"),
                        "errors" to
                            JsonArray(
                                listOf(
                                    JsonObject(
                                        mapOf(
                                            "path" to JsonPrimitive("$"),
                                            "code" to JsonPrimitive(code),
                                            "message" to JsonPrimitive(message),
                                        ),
                                    ),
                                ),
                            ),
                    ),
                )
            deliver(resultMessage(payload))
        }

        // 스트림에 쌓지 않은 응답. sequence 없이 보낸다.
        private fun resultMessage(payload: JsonObject): String =
            JsonObject(
                mapOf(
                    "protocolVersion" to JsonPrimitive(ObservationStream.PROTOCOL_VERSION),
                    "type" to JsonPrimitive(ObservationPublisher.COMMAND_RESULT),
                    "simulationId" to (observations()?.simulationId?.let(::JsonPrimitive) ?: JsonNull),
                    "payload" to payload,
                ),
            ).toString()

        override fun deliver(message: String): Boolean =
            try {
                send(message)
                true
            } catch (_: IOException) {
                false
            }

        // 이 소켓을 닫기 시작했다. 구독을 정리하며 다시 불리는 close가 처음 정한 종료 코드를 바꾸지 않게 한다.
        @Volatile private var closing = false

        override fun close() {
            if (!closing) closeQuietly("관찰 스트림이 구독을 끊었다")
        }

        fun follow(stream: ObservationStream) {
            if (!authenticated || stream === watching) return
            closeWith(WebSocketFrame.CloseCode.GoingAway, "새 실행이 시작돼 다시 연결한다")
        }

        fun keepAlive() {
            if (authenticated && !closing) runCatching { ping(PING_PAYLOAD) }
        }

        fun closeQuietly(reason: String) = closeWith(WebSocketFrame.CloseCode.PolicyViolation, reason)

        private fun closeWith(
            code: WebSocketFrame.CloseCode,
            reason: String,
        ) {
            closing = true
            runCatching { close(code, reason, false) }
            cleanUp()
        }

        override fun onClose(
            code: WebSocketFrame.CloseCode?,
            reason: String?,
            initiatedByRemote: Boolean,
        ) = cleanUp()

        override fun onPong(pong: WebSocketFrame) = Unit

        override fun onException(exception: IOException) = cleanUp()

        private fun cleanUp() {
            sockets -= this
            timeout?.cancel(false)
            subscription?.let { if (!it.closed) it.close() }
            subscription = null
        }
    }

    private fun json(
        status: Response.Status,
        body: JsonObject,
    ): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString()).also {
            it.addHeader("Cache-Control", "no-store")
        }

    private fun error(
        status: Response.Status,
        code: String,
        message: String,
    ): Response =
        json(
            status,
            JsonObject(
                mapOf("error" to JsonObject(mapOf("code" to JsonPrimitive(code), "message" to JsonPrimitive(message)))),
            ),
        )

    private fun mimeOf(path: String): String =
        when (path.substringAfterLast('.', "")) {
            "html" -> "text/html; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }

    companion object {
        const val LOOPBACK = "127.0.0.1"
        const val PORT = 18765
        const val AUTH_TIMEOUT_MS = 5_000L
        const val EXECUTION_START = "execution.start"
        const val EXECUTION_STOP = "execution.stop"
        private const val PING_INTERVAL_MS = 2_000L
        private val PING_PAYLOAD = byteArrayOf()
        private const val MAX_BODY_BYTES = 4 * 1024
        private const val MAX_FRAME_BYTES = CourseValidator.MAX_BYTES
        private val SAFE_PATH = Regex("[A-Za-z0-9._/-]{1,200}")
    }
}
