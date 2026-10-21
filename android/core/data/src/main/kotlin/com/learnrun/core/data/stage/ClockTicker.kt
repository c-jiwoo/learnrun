package com.learnrun.core.data.stage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.learnrun.core.domain.common.Clock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** 구독 중에만 자정과 기기 시각·시간대 변경을 관찰한다. 시각의 원본은 주입한 Clock이다. */
class ClockTicker internal constructor(
    private val context: Context,
    private val clock: Clock,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    fun observeNow(): Flow<Instant> =
        callbackFlow {
            val changes = Channel<Unit>(Channel.CONFLATED)
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent,
                    ) {
                        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
                            changes.trySend(Unit)
                        }
                    }
                }
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            val ticker =
                launch {
                    while (isActive) {
                        val now = clock.now()
                        val zone = clock.zoneId()
                        val midnight =
                            now
                                .atZone(zone)
                                .toLocalDate()
                                .plusDays(1)
                                .atStartOfDay(zone)
                                .toInstant()
                        // 24시간을 더하지 않는다. DST 전환일의 다음 자정도 해당 지역 달력으로 구한다.
                        val remaining = Duration.between(now, midnight)
                        val millis = remaining.toMillis()
                        val waitMillis = (millis + if (remaining.minusMillis(millis).isZero) 0 else 1).coerceAtLeast(1)
                        send(now)
                        coroutineScope {
                            val timer =
                                launch {
                                    wait(waitMillis)
                                    changes.send(Unit)
                                }
                            try {
                                changes.receive()
                            } finally {
                                timer.cancel()
                            }
                        }
                    }
                }
            awaitClose {
                ticker.cancel()
                context.unregisterReceiver(receiver)
            }
        }
}
