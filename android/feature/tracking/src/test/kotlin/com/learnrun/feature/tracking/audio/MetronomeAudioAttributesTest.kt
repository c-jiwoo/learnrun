package com.learnrun.feature.tracking.audio

import android.media.AudioAttributes
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 실제 출력 생성에 쓰는 속성이 시스템 효과음이 아닌 미디어 음량으로 연결되는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MetronomeAudioAttributesTest {
    @Test
    fun `메트로놈 비트는 시스템 효과음 대신 미디어 음량을 따른다`() {
        val attributes = AudioTrackOutput.audioAttributes()

        assertEquals(AudioAttributes.USAGE_MEDIA, attributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, attributes.contentType)
        assertEquals(AudioManager.STREAM_MUSIC, attributes.volumeControlStream)
    }
}
