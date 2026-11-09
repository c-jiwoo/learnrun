package com.learnrun.feature.tracking.ui

import com.learnrun.feature.tracking.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RunObjectParticleTest {
    @Test
    fun `분과 시간 형식은 마지막 글자 받침에 맞춰 을을 쓴다`() {
        listOf("5분", "90분", "1시간 30분", "1시간").forEach {
            assertEquals(R.string.run_object_eul, objectParticleResource(it), it)
        }
    }

    @Test
    fun `초와 km 형식은 를을 쓰며 영초와 공백도 처리한다`() {
        listOf("0초", "30초", "7분 30초", "1.5km", "90초 ").forEach {
            assertEquals(R.string.run_object_reul, objectParticleResource(it), it)
        }
    }
}
