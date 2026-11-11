package com.learnrun.feature.tracking.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioAttributes
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.TextUtils
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 삼성 한국어 음성1의 오프라인 출력. 프레임워크 자동 연결이 거절되는 기기에서 표준 TTS 서비스에 직접 연결한다.
 * AOSP ITextToSpeechService/Callback의 Parcel 계약을 사용한다(리플렉션 없음).
 * 공개 SDK 계약이 아니므로 초기화·통신 실패는 unavailable로 반환하고 호출자가 기본 TTS로 전환한다.
 * 검증 기기: SM-F711N, Android 15 / One UI 7, 삼성 TTS 3.5.02.16.
 */
internal class SamsungTtsVoiceOutput(
    context: Context,
    private val attributes: AudioAttributes,
) : VoiceOutput {
    private class Utterance(
        val onStarted: () -> Unit,
    ) {
        val started = AtomicBoolean(false)
        val done = CompletableDeferred<SpeakOutcome>()
    }

    private val context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connected = CompletableDeferred<IBinder?>()
    val ready = CompletableDeferred<Boolean>()
    private val caller = Binder()

    // 동기 Binder 계약을 IO에서 순서대로 실행한다. 호출자는 stop/해제 요청의 원격 응답을 기다리지 않는다.
    private val requests = Channel<() -> Unit>(Channel.UNLIMITED)
    private val requestWorker =
        scope.launch {
            for (request in requests) request()
        }
    private val utterances = ConcurrentHashMap<String, Utterance>()
    private val closed = AtomicBoolean(false)
    private val generation = AtomicLong()

    @Volatile private var remote: IBinder? = null

    private val bindingAttempted = AtomicBoolean(false)

    @Volatile private var usable = false

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName,
                service: IBinder,
            ) {
                connected.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName) = disconnected()

            override fun onBindingDied(name: ComponentName) = disconnected()

            override fun onNullBinding(name: ComponentName) = disconnected()
        }

    private val callback =
        object : Binder() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                if (code == INTERFACE_TRANSACTION) {
                    reply?.writeString(CALLBACK)
                    return true
                }
                if (code !in 1..7) return super.onTransact(code, data, reply, flags)
                data.enforceInterface(CALLBACK)
                val utterance = data.readString()?.let(utterances::get)
                when (code) {
                    1 -> {
                        if (utterance != null && !utterance.done.isCompleted &&
                            utterance.started.compareAndSet(false, true)
                        ) {
                            utterance.onStarted()
                        }
                    }

                    2 -> {
                        utterance?.done?.complete(SpeakOutcome.DONE)
                    }

                    3 -> {
                        utterance?.done?.complete(SpeakOutcome.INTERRUPTED)
                    }

                    4 -> {
                        Log.w(TAG, "Samsung synthesis failed: ${data.readInt()}")
                        usable = false
                        utterance?.done?.complete(SpeakOutcome.TTS_UNAVAILABLE)
                    }
                    // 5~7은 PCM/범위 알림이다. 재생은 삼성 서비스가 담당하므로 별도로 보관하지 않는다.
                }
                return true
            }
        }

    private val initialization =
        scope.launch {
            try {
                val initialized =
                    withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                        withContext(Dispatchers.Main.immediate) {
                            if (!closed.get()) {
                                bindingAttempted.set(true)
                                val accepted =
                                    this@SamsungTtsVoiceOutput.context.bindService(
                                        Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE).setComponent(
                                            ComponentName("com.samsung.SMT", "com.samsung.SMT.SamsungTTSService"),
                                        ),
                                        connection,
                                        Context.BIND_AUTO_CREATE,
                                    )
                                if (!accepted) connected.complete(null)
                            }
                        }
                        if (!bindingAttempted.get()) return@withTimeoutOrNull false
                        remote = connected.await() ?: return@withTimeoutOrNull false
                        if (remote?.interfaceDescriptor != SERVICE) return@withTimeoutOrNull false
                        val voices = transaction(13) { createTypedArrayList(Voice.CREATOR).orEmpty() }
                        if (voices.none { it.name == VOICE && !it.isNetworkConnectionRequired }) {
                            Log.i(TAG, "Samsung offline voice1 is not installed")
                            return@withTimeoutOrNull false
                        }
                        val status =
                            transaction(14, {
                                writeStrongBinder(caller)
                                writeString(VOICE)
                            }) { readInt() }
                        if (status != TextToSpeech.SUCCESS) return@withTimeoutOrNull false
                        transaction(12, {
                            writeStrongBinder(caller)
                            writeStrongBinder(callback)
                        }) { Unit }
                        true
                    } == true
                usable = initialized && !closed.get()
                ready.complete(usable)
                if (usable) Log.i(TAG, "Samsung ready: $VOICE") else releaseConnection()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Samsung initialization failed; using default TTS", error)
                ready.complete(false)
                releaseConnection()
            } finally {
                ready.complete(false)
                if (!usable) releaseConnection()
            }
        }

    override suspend fun speak(
        text: String,
        onStarted: () -> Unit,
    ): SpeakOutcome {
        val requestedGeneration = generation.get()
        if (!ready.await() || !usable || closed.get()) return SpeakOutcome.TTS_UNAVAILABLE
        if (requestedGeneration != generation.get()) return SpeakOutcome.INTERRUPTED
        val id = UUID.randomUUID().toString()
        val utterance = Utterance(onStarted)
        utterances[id] = utterance
        return try {
            val accepted =
                requests
                    .trySend {
                        if (closed.get() || requestedGeneration != generation.get()) {
                            utterance.done.complete(SpeakOutcome.INTERRUPTED)
                        } else {
                            try {
                                val status =
                                    transaction(1, {
                                        writeStrongBinder(caller)
                                        writeInt(1)
                                        TextUtils.writeToParcel(text, this, 0)
                                        writeInt(TextToSpeech.QUEUE_FLUSH)
                                        writeTypedObject(
                                            Bundle().apply {
                                                putString("language", "kor")
                                                putString("country", "KOR")
                                                putString("variant", "l05")
                                                putString("voiceName", VOICE)
                                                putInt("rate", 100)
                                                putInt("pitch", 100)
                                                // streamType를 주면 navigation 속성을 덮어쓰므로 넣지 않는다.
                                                putParcelable("audioAttributes", attributes)
                                            },
                                            0,
                                        )
                                        writeString(id)
                                    }) { readInt() }
                                if (status != TextToSpeech.SUCCESS) {
                                    usable = false
                                    Log.w(TAG, "Samsung speak rejected: $status")
                                    utterance.done.complete(SpeakOutcome.TTS_UNAVAILABLE)
                                }
                            } catch (error: Exception) {
                                Log.w(TAG, "Samsung speak failed; using default TTS", error)
                                usable = false
                                utterance.done.complete(SpeakOutcome.TTS_UNAVAILABLE)
                            }
                        }
                    }.isSuccess
            if (!accepted) {
                SpeakOutcome.TTS_UNAVAILABLE
            } else {
                // 콜백을 잃어도 안내 큐가 영구 정지하지 않도록 제한한다. 30초는 실기기 검증이 필요한 초안 값이다.
                withTimeoutOrNull(SPEECH_TIMEOUT_MS) { utterance.done.await() } ?: run {
                    Log.w(TAG, "Samsung speech callback timed out")
                    stop()
                    usable = false
                    SpeakOutcome.TTS_UNAVAILABLE
                }
            }
        } catch (error: CancellationException) {
            stop()
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Samsung speak failed; using default TTS", error)
            usable = false
            SpeakOutcome.TTS_UNAVAILABLE
        } finally {
            utterances.remove(id)
        }
    }

    override fun stop() {
        generation.incrementAndGet()
        utterances.values.forEach { it.done.complete(SpeakOutcome.INTERRUPTED) }
        if (closed.get()) return
        requests.trySend {
            try {
                if (remote != null) transaction(6, { writeStrongBinder(caller) }) { readInt() }
            } catch (error: Exception) {
                Log.w(TAG, "Samsung stop failed", error)
            }
        }
    }

    fun shutdown() {
        if (!closed.compareAndSet(false, true)) return
        usable = false
        generation.incrementAndGet()
        ready.complete(false)
        utterances.values.forEach { it.done.complete(SpeakOutcome.INTERRUPTED) }
        initialization.cancel()
        val service = remote
        requests.trySend {
            try {
                if (service != null) {
                    transaction(6, { writeStrongBinder(caller) }, service) { readInt() }
                    transaction(12, {
                        writeStrongBinder(caller)
                        writeStrongBinder(null)
                    }, service) { Unit }
                }
            } catch (error: Exception) {
                Log.w(TAG, "Samsung shutdown failed", error)
            }
        }
        requests.close()
        scope.launch {
            // 응답 없는 원격 요청과 무관하게 binding은 반환한다. 원격 정리만 IO에 남을 수 있다.
            releaseConnection()
            requestWorker.join()
            scope.cancel()
        }
    }

    private fun disconnected() {
        usable = false
        connected.complete(null)
        utterances.values.forEach { it.done.complete(SpeakOutcome.TTS_UNAVAILABLE) }
        Log.w(TAG, "Samsung service disconnected; using default TTS")
    }

    private fun releaseConnection() {
        if (bindingAttempted.compareAndSet(true, false)) {
            try {
                // bindService가 false를 반환하거나 SecurityException을 던진 경우도 해제한다(Context 계약).
                context.unbindService(connection)
            } catch (error: IllegalArgumentException) {
                Log.w(TAG, "Samsung binding was already released", error)
            }
        }
        remote = null
    }

    private fun <T> transaction(
        code: Int,
        write: Parcel.() -> Unit = {},
        service: IBinder? = remote,
        read: Parcel.() -> T,
    ): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SERVICE)
            data.write()
            val service = service ?: throw RemoteException("Samsung service is unavailable")
            if (!service.transact(code, data, reply, 0)) throw RemoteException("Unsupported TTS transaction: $code")
            reply.readException()
            return reply.read()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private companion object {
        const val TAG = "LearnRunSamsungTts"
        const val SERVICE = "android.speech.tts.ITextToSpeechService"
        const val CALLBACK = "android.speech.tts.ITextToSpeechCallback"
        const val VOICE = "ko-KR-SMTl05"

        // 연결 대기 5초도 초기 값이다. 느린 기기에서 첫 안내 지연과 함께 검증한다.
        const val CONNECT_TIMEOUT_MS = 5_000L
        const val SPEECH_TIMEOUT_MS = 30_000L
    }
}
