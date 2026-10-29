package com.learnrun.wear.connection

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.learnrun.core.data.watch.WatchDataLayerPaths
import com.learnrun.core.data.watch.WatchStatusBatteryCodec

/**
 * 워치 앱의 모델·SDK·측정 권한을 phone이 읽을 수 있게 DataItem으로 올린다(013 US1).
 * phone은 이 값으로 지원 모델과 "권한 없음"을 판단한다. 권한이 바뀔 수 있는 화면 복귀마다 다시 올린다.
 */
class WearStatusPublisher(
    context: Context,
) {
    private val appContext = context.applicationContext

    fun hasExercisePermission(): Boolean =
        EXERCISE_PERMISSIONS.all { ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED }

    private val publication =
        WearStatusPublication(
            readBatteryPercent = {
                appContext.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            },
            send = ::publishStatus,
        )

    fun publish() = publication.publish()

    fun publishBatteryChange() = publication.publishBatteryChange()

    private fun publishStatus(batteryPercent: Int?) {
        val request =
            PutDataMapRequest.create(WatchDataLayerPaths.STATUS_PATH).apply {
                WatchStatusBatteryCodec.write(dataMap, batteryPercent)
                dataMap.putString(WatchDataLayerPaths.KEY_MODEL, Build.MODEL)
                dataMap.putInt(WatchDataLayerPaths.KEY_SDK_INT, Build.VERSION.SDK_INT)
                dataMap.putBoolean(WatchDataLayerPaths.KEY_EXERCISE_PERMISSION, hasExercisePermission())
                // 같은 값이어도 phone이 변경 알림을 받아 다시 읽도록 시각을 넣는다.
                dataMap.putLong(WatchDataLayerPaths.KEY_UPDATED_AT, System.currentTimeMillis())
            }
        Wearable.getDataClient(appContext).putDataItem(request.asPutDataRequest().setUrgent())
    }

    companion object {
        /** 심박·케이던스 측정에 필요한 권한. Wear OS 6(API 36)부터 심박은 READ_HEART_RATE로 묻는다. */
        val EXERCISE_PERMISSIONS: List<String> =
            buildList {
                add(if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS)
                add(Manifest.permission.ACTIVITY_RECOGNITION)
            }

        /** 워치만 달리기의 GPS 권한. 연결 상태("권한 없음")에는 넣지 않는다. 휴대폰+워치는 휴대폰 위치를 쓴다. */
        val LOCATION_PERMISSIONS: List<String> =
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        /** Health Services의 LOCATION은 정확한 위치 권한이 있어야 받는다. */
        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
