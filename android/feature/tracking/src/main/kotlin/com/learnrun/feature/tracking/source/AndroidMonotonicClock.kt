package com.learnrun.feature.tracking.source

import android.content.Context
import android.provider.Settings
import com.learnrun.core.domain.tracking.MonotonicClock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** 부팅 뒤 경과 시간과 부팅 횟수(research 3절). 시간은 모두 이 값의 차이로 잰다. */
class AndroidMonotonicClock
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : MonotonicClock {
        override fun elapsedRealtimeNanos(): Long = android.os.SystemClock.elapsedRealtimeNanos()

        override fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    }
