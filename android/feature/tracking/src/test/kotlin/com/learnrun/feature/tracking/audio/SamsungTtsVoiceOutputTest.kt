package com.learnrun.feature.tracking.audio

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioAttributes
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.speech.tts.Voice
import android.text.TextUtils
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 실제 Parcel 계약과 응답 없는 원격 호출을 검증한다. 음성 모델이나 외부 엔진은 사용하지 않는다. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SamsungTtsVoiceOutputTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `시작 중복 콜백은 한 번만 알리고 성공 콜백은 DONE으로 변환한다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            try {
                assertTrue(output.ready.await())
                var starts = 0
                val result = async(Dispatchers.Default) { output.speak("안내") { starts++ } }
                context.engine.awaitSpeech()
                context.engine.callback(1)
                context.engine.callback(1)
                context.engine.callback(2)
                assertEquals(SpeakOutcome.DONE, withTimeout(5_000) { result.await() })
                assertEquals(1, starts)
                assertEquals(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, context.engine.attributes?.usage)
            } finally {
                output.shutdown()
            }
        }

    @Test fun `시작 전 오류 콜백은 기본 엔진으로 전환한다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val samsung = SamsungTtsVoiceOutput(context, speechAttributes())
            var fallbackCalls = 0
            val fallback =
                object : VoiceOutput {
                    override suspend fun speak(
                        text: String,
                        onStarted: () -> Unit,
                    ): SpeakOutcome {
                        fallbackCalls++
                        onStarted()
                        return SpeakOutcome.DONE
                    }

                    override fun stop() = Unit
                }
            try {
                assertTrue(samsung.ready.await())
                val result = async(Dispatchers.Default) { FallbackVoiceOutput(samsung, fallback).speak("안내") {} }
                context.engine.awaitSpeech()
                context.engine.callback(4)
                assertEquals(SpeakOutcome.DONE, withTimeout(5_000) { result.await() })
                assertEquals(1, fallbackCalls)
            } finally {
                samsung.shutdown()
            }
        }

    @Test fun `시작 후 오류 콜백은 unavailable이고 중복 재생하지 않는다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            try {
                assertTrue(output.ready.await())
                var starts = 0
                val result = async(Dispatchers.Default) { output.speak("안내") { starts++ } }
                context.engine.awaitSpeech()
                context.engine.callback(1)
                context.engine.callback(4)
                assertEquals(SpeakOutcome.TTS_UNAVAILABLE, withTimeout(5_000) { result.await() })
                assertEquals(1, starts)
            } finally {
                output.shutdown()
            }
        }

    @Test fun `엔진 중단 콜백은 INTERRUPTED로 변환한다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            try {
                assertTrue(output.ready.await())
                val result = async(Dispatchers.Default) { output.speak("안내") {} }
                context.engine.awaitSpeech()
                context.engine.callback(3)
                assertEquals(SpeakOutcome.INTERRUPTED, withTimeout(5_000) { result.await() })
            } finally {
                output.shutdown()
            }
        }

    @Test fun `speak Binder가 멈춰도 stop과 발화 대기는 즉시 끝난다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val gate = CountDownLatch(1)
            context.engine.blockSpeech = gate
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            try {
                assertTrue(output.ready.await())
                val result = async(Dispatchers.Default) { output.speak("안내") {} }
                context.engine.awaitSpeech()
                val start = System.nanoTime()
                output.stop()
                assertTrue("stop must not wait for Binder", System.nanoTime() - start < TimeUnit.SECONDS.toNanos(1))
                assertEquals(SpeakOutcome.INTERRUPTED, withTimeout(1_000) { result.await() })
            } finally {
                gate.countDown()
                output.shutdown()
            }
        }

    @Test fun `stop Binder가 멈춰도 shutdown과 binding 해제는 기다리지 않는다`() =
        runBlocking {
            val context = SamsungTtsTestContext()
            val gate = CountDownLatch(1)
            context.engine.blockStop = gate
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            try {
                assertTrue(output.ready.await())
                output.stop()
                assertTrue(context.engine.stopEntered.await(5, TimeUnit.SECONDS))
                val start = System.nanoTime()
                output.shutdown()
                assertTrue("shutdown must not wait for Binder", System.nanoTime() - start < TimeUnit.SECONDS.toNanos(1))
                assertTrue(context.unbound.await(5, TimeUnit.SECONDS))
                assertEquals(1, context.unbindCalls.get())
            } finally {
                gate.countDown()
                output.shutdown()
            }
        }

    @Test fun `bind false도 한 번 해제하고 이미 해제된 연결 예외를 처리한다`() =
        runBlocking {
            val context = SamsungTtsTestContext(acceptBind = false, unbindThrows = true)
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            assertFalse(output.ready.await())
            assertTrue(context.unbound.await(5, TimeUnit.SECONDS))
            output.shutdown()
            output.shutdown()
            assertEquals(1, context.unbindCalls.get())
        }

    @Test fun `bind 권한 예외도 한 번 해제한다`() =
        runBlocking {
            val context = SamsungTtsTestContext(throwOnBind = true)
            val output = SamsungTtsVoiceOutput(context, speechAttributes())
            assertFalse(output.ready.await())
            assertTrue(context.unbound.await(5, TimeUnit.SECONDS))
            output.shutdown()
            assertEquals(1, context.unbindCalls.get())
        }
}

internal fun speechAttributes(): AudioAttributes =
    AudioAttributes
        .Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

internal class SamsungTtsTestContext(
    private val acceptBind: Boolean = true,
    private val throwOnBind: Boolean = false,
    private val unbindThrows: Boolean = false,
) : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
    val engine = SamsungTestBinder()
    val unbound = CountDownLatch(1)
    val unbindCalls = AtomicInteger()

    override fun getApplicationContext(): Context = this

    override fun bindService(
        service: Intent,
        conn: ServiceConnection,
        flags: Int,
    ): Boolean {
        if (throwOnBind) throw SecurityException("Test denied binding")
        if (acceptBind) conn.onServiceConnected(ComponentName("com.samsung.SMT", "SamsungTTSService"), engine)
        return acceptBind
    }

    override fun unbindService(conn: ServiceConnection) {
        unbindCalls.incrementAndGet()
        unbound.countDown()
        if (unbindThrows) throw IllegalArgumentException("Test connection already released")
    }
}

/** 실제 서비스와 같은 Parcel 계약으로 요청을 읽고 콜백을 보내는 fake다. */
internal class SamsungTestBinder : Binder() {
    @Volatile var blockSpeech: CountDownLatch? = null

    @Volatile var blockStop: CountDownLatch? = null

    @Volatile var attributes: AudioAttributes? = null
    private val speechEntered = CountDownLatch(1)
    val stopEntered = CountDownLatch(1)
    private var listener: IBinder? = null
    private var id: String? = null

    init {
        attachInterface(null, "android.speech.tts.ITextToSpeechService")
    }

    override fun onTransact(
        code: Int,
        data: Parcel,
        reply: Parcel?,
        flags: Int,
    ): Boolean {
        data.enforceInterface("android.speech.tts.ITextToSpeechService")
        reply!!.writeNoException()
        when (code) {
            13 -> {
                reply.writeTypedList(listOf(Voice("ko-KR-SMTl05", Locale.KOREA, 500, 200, false, emptySet())))
            }

            14 -> {
                reply.writeInt(0)
            }

            12 -> {
                data.readStrongBinder()
                listener = data.readStrongBinder()
            }

            1 -> {
                data.readStrongBinder()
                assertEquals(1, data.readInt())
                TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(data)
                data.readInt()
                attributes = data.readTypedObject(Bundle.CREATOR)?.getParcelable("audioAttributes")
                id = data.readString()
                speechEntered.countDown()
                blockSpeech?.await(5, TimeUnit.SECONDS)
                reply.writeInt(0)
            }

            6 -> {
                stopEntered.countDown()
                blockStop?.await(5, TimeUnit.SECONDS)
                reply.writeInt(0)
            }

            else -> {
                error("Unexpected transaction $code")
            }
        }
        return true
    }

    suspend fun awaitSpeech() =
        withTimeout(5_000) {
            while (speechEntered.count != 0L) delay(10)
        }

    fun callback(code: Int) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken("android.speech.tts.ITextToSpeechCallback")
            data.writeString(id)
            if (code == 3) data.writeInt(1)
            if (code == 4) data.writeInt(-3)
            checkNotNull(listener).transact(code, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }
}
