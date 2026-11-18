package com.learnrun.wear

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.learnrun.wear.connection.WearStatusPublisher
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class WearApplication : Application() {
    val statusPublisher: WearStatusPublisher by lazy { WearStatusPublisher(this) }

    override fun onCreate() {
        super.onCreate()
        // sticky 방송으로 프로세스 시작 시 잔량도 알리고, 화면 밖에서 바뀐 잔량도 다시 올린다.
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action == Intent.ACTION_BATTERY_CHANGED) statusPublisher.publishBatteryChange()
                }
            },
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}
