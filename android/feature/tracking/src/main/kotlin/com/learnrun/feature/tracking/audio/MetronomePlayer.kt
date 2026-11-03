package com.learnrun.feature.tracking.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/** 메트로놈 소리를 내는 쪽. [MetronomePlayer]와 테스트 fake가 구현한다. */
interface MetronomeSound {
    /** 재생을 시작한다. 오디오 출력을 만들지 못하거나 재생을 시작하지 못하면 false를 돌려준다. */
    fun start(spm: Int): Boolean

    fun stop()

    /** 0.0~1.0. 음성 안내 동안 0.3으로 낮춘다(FR-027). */
    fun setGain(gain: Float)
}

/** PCM16 mono 출력 한 개. 실제로는 [AudioTrackOutput]이고, Robolectric에서 AudioTrack을 못 쓰는 테스트는 fake를 쓴다. */
interface PcmOutput {
    fun setVolume(gain: Float)

    fun play()

    /** 쓴 프레임 수. 음수면 출력이 망가진 것이다. */
    fun write(
        buffer: ShortArray,
        offset: Int,
        size: Int,
    ): Int

    fun stop()

    fun release()
}

/** [PcmOutput]을 만든다. 만들지 못하면 예외를 던진다. */
fun interface PcmOutputFactory {
    fun open(
        sampleRate: Int,
        minFrames: Int,
    ): PcmOutput
}

/**
 * 비트 위치를 프레임 단위로 계산한다(research 12절). 비트 k의 시작 프레임은 round(k × 프레임/비트)라 오래 돌려도 오차가 쌓이지 않는다.
 * [fill]은 [startFrame]부터 버퍼 길이만큼 클릭과 무음을 써 넣는다.
 */
class BeatClock(
    private val sampleRate: Int,
    spm: Int,
    private val click: ShortArray,
) {
    val framesPerBeat: Double = sampleRate * 60.0 / spm

    /** k번째 비트가 시작하는 프레임. */
    fun beatFrame(k: Long): Long = Math.round(k * framesPerBeat)

    fun fill(
        buffer: ShortArray,
        startFrame: Long,
    ) {
        buffer.fill(0)
        val end = startFrame + buffer.size
        // 이 버퍼에 걸치는 비트(이전 비트 클릭 꼬리 포함)를 모두 그린다.
        var k = floor((startFrame - click.size) / framesPerBeat).toLong().coerceAtLeast(0)
        while (true) {
            val beat = beatFrame(k)
            if (beat >= end) break
            for (i in click.indices) {
                val frame = beat + i
                if (frame in startFrame until end) buffer[(frame - startFrame).toInt()] = click[i]
            }
            k += 1
        }
    }

    companion object {
        /** 짧은 클릭(감쇠하는 2kHz 사인). */
        fun click(
            sampleRate: Int,
            durationMs: Int = 30,
        ): ShortArray {
            val frames = sampleRate * durationMs / 1_000
            return ShortArray(frames) { i ->
                val t = i.toDouble() / sampleRate
                val envelope = exp(-t * 120)
                (sin(2 * PI * 2_000 * t) * envelope * Short.MAX_VALUE * 0.8).toInt().toShort()
            }
        }
    }
}

/** AudioTrack 기반 [PcmOutput]. 48kHz mono PCM16, `PERFORMANCE_MODE_LOW_LATENCY`, 미디어 음량을 따른다. */
class AudioTrackOutput private constructor(
    private val track: AudioTrack,
) : PcmOutput {
    override fun setVolume(gain: Float) {
        track.setVolume(gain)
    }

    override fun play() = track.play()

    override fun write(
        buffer: ShortArray,
        offset: Int,
        size: Int,
    ): Int = track.write(buffer, offset, size)

    override fun stop() = track.stop()

    override fun release() = track.release()

    companion object : PcmOutputFactory {
        // 사용자가 켠 러닝 비트는 시스템 효과음 음소거와 분리하고 음악·음성 코칭과 같은 미디어 음량을 따른다.
        internal fun audioAttributes(): AudioAttributes =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

        override fun open(
            sampleRate: Int,
            minFrames: Int,
        ): PcmOutput {
            val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track =
                AudioTrack
                    .Builder()
                    .setAudioAttributes(audioAttributes())
                    .setAudioFormat(
                        AudioFormat
                            .Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    ).setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setBufferSizeInBytes(minBuffer.coerceAtLeast(minFrames * 2))
                    .build()
            return AudioTrackOutput(track)
        }
    }
}

/**
 * PCM 스트리밍 메트로놈(research 12절, T069).
 * 전용 스레드가 [BeatClock]으로 클릭과 무음을 프레임 단위로 써 넣어 누적 드리프트가 없다.
 * 오디오 포커스는 잡지 않아 음악과 같이 들린다. 출력을 만들거나 재생을 시작하지 못하면 [start]가 false를 돌려준다.
 * [start]·[stop]은 출력 생성과 스레드 join(최대 200ms)을 하므로 메인 스레드가 아닌 곳에서 부른다(MetronomeController가 오디오 전용 스레드에서 부른다).
 */
class MetronomePlayer(
    private val outputs: PcmOutputFactory = AudioTrackOutput,
) : MetronomeSound {
    @Volatile private var running = false

    @Volatile private var gain = 1f
    private var thread: Thread? = null

    @Volatile private var track: PcmOutput? = null

    @Synchronized
    override fun start(spm: Int): Boolean {
        stop()
        val audio =
            try {
                outputs.open(SAMPLE_RATE, CHUNK_FRAMES * 2)
            } catch (_: RuntimeException) {
                return false
            }
        try {
            audio.setVolume(gain)
            audio.play()
        } catch (_: RuntimeException) {
            runCatching { audio.release() }
            return false
        }
        track = audio
        running = true
        val clock = BeatClock(SAMPLE_RATE, spm, BeatClock.click(SAMPLE_RATE))
        thread =
            Thread({
                val buffer = ShortArray(CHUNK_FRAMES)
                var frame = 0L
                // write는 버퍼가 빌 때까지 막히므로 쓴 프레임 수가 곧 재생 위치다.
                while (running) {
                    clock.fill(buffer, frame)
                    val written = runCatching { audio.write(buffer, 0, buffer.size) }.getOrDefault(-1)
                    if (written < 0) break
                    frame += buffer.size
                }
            }, "metronome").apply {
                priority = Thread.MAX_PRIORITY
                start()
            }
        return true
    }

    @Synchronized
    override fun stop() {
        running = false
        thread?.join(JOIN_MS)
        thread = null
        track?.run {
            runCatching { stop() }
            runCatching { release() }
        }
        track = null
    }

    override fun setGain(gain: Float) {
        this.gain = gain
        track?.let { runCatching { it.setVolume(gain) } }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val CHUNK_FRAMES = 960
        const val JOIN_MS = 200L
    }
}
