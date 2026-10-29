package com.learnrun.app.simulator.server

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Base64

/** 테스트용 HTTP/1.1 클라이언트. Host·Origin 헤더를 마음대로 넣으려고 소켓으로 직접 보낸다. */
object RawHttp {
    private const val CRLF = "\r\n"

    data class Reply(
        val status: Int,
        val body: String,
    )

    fun request(
        port: Int,
        method: String,
        path: String,
        host: String = "127.0.0.1:$port",
        origin: String? = null,
        authorization: String? = null,
        body: String? = null,
    ): Reply =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5_000
            val request = body?.toByteArray(Charsets.UTF_8)
            val head =
                buildString {
                    append("$method $path HTTP/1.1$CRLF")
                    append("Host: $host$CRLF")
                    origin?.let { append("Origin: $it$CRLF") }
                    authorization?.let { append("Authorization: $it$CRLF") }
                    request?.let { append("Content-Type: application/json${CRLF}Content-Length: ${it.size}$CRLF") }
                    append("Connection: close$CRLF$CRLF")
                }
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.US_ASCII))
                request?.let(::write)
                flush()
            }
            val bytes = socket.getInputStream().readBytes()
            val headerEnd = indexOf(bytes, "$CRLF$CRLF".toByteArray()) + 4
            val reply = String(bytes, 0, headerEnd, Charsets.US_ASCII)
            val status = reply.substringAfter(' ').substringBefore(' ').toInt()
            val payload = bytes.copyOfRange(headerEnd, bytes.size)
            val content = if (reply.contains("Transfer-Encoding: chunked", ignoreCase = true)) dechunk(payload) else payload
            Reply(status, content.toString(Charsets.UTF_8))
        }

    // chunk 크기는 바이트 수다. 한글 본문을 문자로 세면 어긋난다.
    private fun dechunk(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var at = 0
        while (true) {
            val lineEnd = indexOf(bytes, CRLF.toByteArray(), at)
            val size = String(bytes, at, lineEnd - at, Charsets.US_ASCII).trim().toInt(16)
            if (size == 0) return out.toByteArray()
            out.write(bytes, lineEnd + 2, size)
            at = lineEnd + 2 + size + 2
        }
    }

    private fun indexOf(
        bytes: ByteArray,
        target: ByteArray,
        from: Int = 0,
    ): Int {
        for (i in from..bytes.size - target.size) {
            if (target.indices.all { bytes[i + it] == target[it] }) return i
        }
        error("응답에 구분자가 없다")
    }
}

/** 테스트용 WebSocket 클라이언트. 보내는 frame은 RFC 6455대로 mask한다. */
class RawWebSocket(
    port: Int,
    origin: String = "http://127.0.0.1:$port",
) : AutoCloseable {
    private val socket = Socket("127.0.0.1", port).apply { soTimeout = 5_000 }
    private val input = DataInputStream(socket.getInputStream())
    val handshakeStatus: Int

    @Volatile
    var closed = false
        private set

    /** 서버가 보낸 close frame의 코드. 코드 없이 끊겼으면 null이다. */
    @Volatile
    var closeCode: Int? = null
        private set

    init {
        val key = Base64.getEncoder().encodeToString(ByteArray(16).also(SecureRandom()::nextBytes))
        val request =
            "GET /ws HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: $origin\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
        socket.getOutputStream().apply {
            write(request.toByteArray(Charsets.US_ASCII))
            flush()
        }
        val head = readHead(input)
        handshakeStatus = head.substringAfter(' ').substringBefore(' ').toInt()
    }

    fun send(text: String) = write(0x81, text.toByteArray(Charsets.UTF_8))

    // 클라이언트 frame은 mask를 씌워 보낸다. [first]는 FIN과 opcode다.
    private fun write(
        first: Int,
        payload: ByteArray,
    ) {
        val mask = ByteArray(4).also(SecureRandom()::nextBytes)
        val frame = ByteArrayOutputStream()
        frame.write(first)
        when {
            payload.size < 126 -> {
                frame.write(0x80 or payload.size)
            }

            payload.size <= 0xFFFF -> {
                frame.write(0x80 or 126)
                frame.write(payload.size shr 8)
                frame.write(payload.size and 0xFF)
            }

            else -> {
                frame.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) frame.write(((payload.size.toLong() shr shift) and 0xFF).toInt())
            }
        }
        frame.write(mask)
        payload.forEachIndexed { i, b -> frame.write(b.toInt() xor mask[i % 4].toInt()) }
        socket.getOutputStream().apply {
            write(frame.toByteArray())
            flush()
        }
    }

    /** 다음 text 메시지. 닫혔거나 [timeoutMs] 안에 오지 않으면 null이다. */
    fun receive(timeoutMs: Int = 3_000): String? {
        if (closed) return null
        socket.soTimeout = timeoutMs
        return try {
            readText()
        } catch (_: SocketTimeoutException) {
            null
        } catch (_: java.io.EOFException) {
            closed = true
            null
        } catch (_: java.net.SocketException) {
            closed = true
            null
        }
    }

    private fun readText(): String? {
        while (true) {
            val first = input.read()
            if (first < 0) {
                closed = true
                return null
            }
            val opcode = first and 0x0F
            var length = (input.readUnsignedByte() and 0x7F).toLong()
            if (length == 126L) length = input.readUnsignedShort().toLong()
            if (length == 127L) length = input.readLong()
            val payload = ByteArray(length.toInt()).also(input::readFully)
            when (opcode) {
                0x1 -> {
                    return payload.toString(Charsets.UTF_8)
                }

                // 브라우저처럼 ping에는 같은 payload로 pong을 돌려준다.
                0x9 -> {
                    write(0x8A, payload)
                }

                0x8 -> {
                    if (payload.size >= 2) closeCode = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
                    closed = true
                    return null
                }

                else -> {
                    Unit
                }
            }
        }
    }

    /** 닫힐 때까지 메시지를 버리며 기다린다. 닫혔으면 true다. */
    fun awaitClosed(timeoutMs: Int = 3_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!closed && System.currentTimeMillis() < deadline) receive(500)
        return closed
    }

    override fun close() = socket.close()

    private fun readHead(stream: InputStream): String {
        val out = StringBuilder()
        while (!out.endsWith("\r\n\r\n")) {
            val c = stream.read()
            if (c < 0) break
            out.append(c.toChar())
        }
        return out.toString()
    }
}
