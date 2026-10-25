package com.learnrun.core.data.health

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.WeightRecord
import com.learnrun.core.data.watch.HealthConnectGrants
import com.learnrun.core.data.watch.WatchRemoteLauncher
import com.learnrun.core.domain.model.GrantState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** phone Health Connect 읽기 권한(013 contracts/health-connect.md 1절). 심박·체중·백그라운드 읽기를 따로 본다. */
data class HealthConnectAccess(
    // Health Connect가 설치돼 있고 쓸 수 있는지. false면 권한은 모두 DENIED다.
    val available: Boolean,
    val heartRate: GrantState,
    val weight: GrantState,
    // 종료 10분 뒤 worker 재확인에만 쓴다. 없으면 다음 앱 실행 때 확인한다.
    val background: GrantState,
) {
    fun toGrants(): HealthConnectGrants = HealthConnectGrants(heartRate, weight)

    companion object {
        val UNAVAILABLE = HealthConnectAccess(false, GrantState.DENIED, GrantState.DENIED, GrantState.DENIED)
    }
}

/** Health Connect SDK 호출 경계. 테스트는 대역을 쓴다. */
interface HealthConnectPermissionSource {
    fun isAvailable(): Boolean

    suspend fun grantedPermissions(): Set<String>
}

class AndroidHealthConnectPermissionSource(
    context: Context,
) : HealthConnectPermissionSource {
    private val appContext = context.applicationContext

    override fun isAvailable(): Boolean = HealthConnectClient.getSdkStatus(appContext) == HealthConnectClient.SDK_AVAILABLE

    override suspend fun grantedPermissions(): Set<String> =
        HealthConnectClient.getOrCreate(appContext).permissionController.getGrantedPermissions()
}

/**
 * Health Connect 권한을 읽어 두고 바뀌면 알린다. 권한 화면에서 돌아오거나 앱이 앞으로 올 때 [refresh]를 부른다.
 * 권한 거절은 워치 연결 상태를 바꾸지 않는다. 보충 수집과 설정 안내에만 쓴다.
 */
class HealthConnectPermissionStore(
    private val source: HealthConnectPermissionSource,
) {
    private val state = MutableStateFlow(HealthConnectAccess.UNAVAILABLE)

    fun observe(): StateFlow<HealthConnectAccess> = state.asStateFlow()

    suspend fun refresh(): HealthConnectAccess {
        val access =
            try {
                if (!source.isAvailable()) {
                    HealthConnectAccess.UNAVAILABLE
                } else {
                    val granted = source.grantedPermissions()
                    HealthConnectAccess(
                        available = true,
                        heartRate = granted.grantOf(READ_HEART_RATE),
                        weight = granted.grantOf(READ_WEIGHT),
                        background = granted.grantOf(READ_IN_BACKGROUND),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // provider가 업데이트 중이거나 응답하지 않으면 지금은 쓸 수 없는 것으로 본다.
                HealthConnectAccess.UNAVAILABLE
            }
        state.value = access
        return access
    }

    private fun Set<String>.grantOf(permission: String): GrantState = if (permission in this) GrantState.GRANTED else GrantState.DENIED

    companion object {
        val READ_HEART_RATE: String = HealthPermission.getReadPermission(HeartRateRecord::class)
        val READ_WEIGHT: String = HealthPermission.getReadPermission(WeightRecord::class)
        val READ_IN_BACKGROUND: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

        /** 설정의 "Health Connect 권한 허용"에서 한 번에 요청하는 권한. */
        val REQUESTED: Set<String> = setOf(READ_HEART_RATE, READ_WEIGHT, READ_IN_BACKGROUND)

        // Android 13 이하에서 따로 설치하는 Health Connect 앱.
        private const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

        /** 권한 요청 화면. 결과는 허용된 권한 목록이다. */
        fun requestContract(): ActivityResultContract<Set<String>, Set<String>> =
            PermissionController.createRequestPermissionResultContract()

        /** 쓸 수 있으면 Health Connect 권한 설정, 없으면 설치 화면을 연다. */
        fun settingsIntent(available: Boolean): Intent =
            if (available) {
                Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
            } else {
                WatchRemoteLauncher.storeIntent(PROVIDER_PACKAGE)
            }
    }
}
