package com.learnrun.feature.tracking.source

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.learnrun.core.domain.tracking.BatteryLevels
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject

/**
 * 휴대폰 배터리 잔량(006 T043, 015 T010에서 port로 분리). `ACTION_BATTERY_CHANGED`는 sticky 브로드캐스트라 구독하면 지금 값을 먼저 받는다.
 * 구독하는 동안만 receiver를 등록한다. 잔량을 읽지 못한 브로드캐스트는 버린다.
 */
class BatteryBroadcastSource
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : BatteryLevels {
        override fun levels(): Flow<Int> =
            callbackFlow {
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(
                            context: Context,
                            intent: Intent,
                        ) {
                            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                            if (level < 0 || scale <= 0) return
                            trySend(level * 100 / scale)
                        }
                    }
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                awaitClose { runCatching { context.unregisterReceiver(receiver) } }
            }
    }
