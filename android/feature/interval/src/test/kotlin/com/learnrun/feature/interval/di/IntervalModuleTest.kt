package com.learnrun.feature.interval.di

import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.tracking.RunPolicyKey
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

// T014: IntervalPolicy는 006 엔진 정책 map에 INTERVAL key로 들어간다.
class IntervalModuleTest {
    private val provider = IntervalModule::class.java.getMethod("intervalPolicy")

    @Test
    fun `INTERVAL key로 IntervalPolicy를 제공한다`() {
        assertNotNull(provider.getAnnotation(IntoMap::class.java))
        assertEquals(RunPolicyKey.INTERVAL.name, provider.getAnnotation(StringKey::class.java).value)
        assertSame(IntervalPolicy, IntervalModule.intervalPolicy())
    }
}
