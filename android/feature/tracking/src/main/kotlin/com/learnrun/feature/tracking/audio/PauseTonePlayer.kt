package com.learnrun.feature.tracking.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 자동 일시정지·재개 신호음(FR-029, research 7절, T073). 80ms 클릭을 `AudioTrack` 정적 버퍼로 낸다.
 * `USAGE_ASSISTANCE_SONIFICATION`이고 오디오 포커스를 잡지 않아 음악 소리를 낮추지 않는다. 음성 안내가 아니라 로그에 남기지 않는다.
 */
@Singleton
class PauseTonePlayer
    @Inject
    constructor() {
        private val click = BeatClock.click(SAMPLE_RATE, durationMs = 80)
        private var track: AudioTrack? = null

        @Synchronized
        fun play() {
            val audio = track ?: build().also { track = it }
            runCatching {
                audio.stop()
                audio.reloadStaticData()
                audio.play()
            }
        }

        @Synchronized
        fun release() {
            track?.release()
            track = null
        }

        private fun build(): AudioTrack =
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                ).setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(click.size * 2)
                .build()
                .also { it.write(click, 0, click.size) }

        private companion object {
            const val SAMPLE_RATE = 48_000
        }
    }
