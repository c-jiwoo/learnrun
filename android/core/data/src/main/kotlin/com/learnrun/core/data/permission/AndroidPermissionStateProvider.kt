package com.learnrun.core.data.permission

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.Bundle
import androidx.core.content.edit
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.LocationRevocation
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.permission.PermissionFlow
import com.learnrun.core.domain.permission.PermissionFlowProgress
import com.learnrun.core.domain.port.PermissionStateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * OS 권한을 읽어 [PermissionState]로 바꾸고 계정 DB `permission_states`에 남긴다(data-model 13절).
 * OS가 원본이라 DB가 잠겨 있으면 메모리 값만 쓴다. OS 버전별 차이는 다음과 같다.
 * - API 28: 전경 위치 허용이 곧 항상 허용이고, 동작 권한이 없다.
 * - API 29+: ACCESS_BACKGROUND_LOCATION, ACTIVITY_RECOGNITION을 따로 본다.
 * - API 33+: POST_NOTIFICATIONS를 따로 본다. 그 아래는 알림 설정 on/off만 읽는다.
 * "다시 묻지 않음"은 Activity 없이 알 수 없어 UI adapter가 [onActionResult]로 알려 준다.
 */
class AndroidPermissionStateProvider(
    context: Context,
    private val databases: UserDatabaseProvider,
    private val clock: Clock,
    private val scope: CoroutineScope,
    deviceId: Id? = null,
) : PermissionStateProvider {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val state = MutableStateFlow<PermissionState?>(null)

    // SharedPreferences 첫 읽기가 주 스레드에서 돌지 않게 scope(Default)에서 처음 쓸 때 읽는다.
    private val deviceId = scope.async(start = CoroutineStart.LAZY) { deviceId ?: Companion.deviceId(appContext) }

    // 달리는 중에 받을 사람이 없으면 버린다. 006은 달리기 동안만 구독한다.
    private val revocations = MutableSharedFlow<LocationRevocation>(extraBufferCapacity = 8)

    /** 앱 복귀와 OS 설정에서 돌아올 때 다시 읽는다. 둘 다 Activity resume으로 들어온다. */
    fun refreshOnResume(application: Application) {
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    scope.launch { refresh() }
                }

                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    override fun observe(): Flow<PermissionState> = state.onStart { if (state.value == null) refresh() }.filterNotNull()

    override fun locationRevocations(): Flow<LocationRevocation> = revocations.asSharedFlow()

    override suspend fun refresh(): PermissionState = mutex.withLock { refreshLocked() }

    private suspend fun refreshLocked(): PermissionState {
        val current = state.value
        // 프로세스가 죽은 사이 회수됐을 수 있어 메모리 값이 없으면 저장된 값과 비교한다.
        val previous = current ?: readStored()
        val location = location()
        val observed =
            PermissionState(
                deviceId = deviceId.await(),
                location = location,
                activity = activity(),
                notification = notification(),
                // DB에 쓸 때는 이 값을 쓰지 않는다. 저장된 값이 있으면 아래 save 결과로 바뀐다.
                batteryGuideSeen = previous?.batteryGuideSeen ?: false,
                // 저장된 false는 믿지 않는다. 앱이 꺼진 사이 설정에서 "매번 묻기"로 바꿨을 수 있어 다음 요청 결과로 다시 정한다(FR-010).
                locationCanRequest = location != LocationPermission.NONE || current?.locationCanRequest ?: true,
                activityApplicable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                notificationApplicable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                observedAt = clock.now(),
            )
        val saved = save(observed)
        // 배터리 안내는 한 번 보면 끝이다. 앞서 DB에 못 썼으면 여기서 다시 쓰고, 그래도 실패하면 메모리 true를 남긴다.
        if (saved != null && observed.batteryGuideSeen && !saved.batteryGuideSeen) writeBatteryGuideSeen(saved)
        val next = saved?.let { if (observed.batteryGuideSeen) it.copy(batteryGuideSeen = true) else it } ?: observed
        state.value = next
        if (previous != null && next.location < previous.location) {
            revocations.tryEmit(LocationRevocation(previous.location, next.location, next.observedAt))
        }
        return next
    }

    override suspend fun requestNext(progress: PermissionFlowProgress): PermissionAction? = PermissionFlow.next(refresh(), progress)

    override suspend fun onActionResult(
        action: PermissionAction,
        canAskAgain: Boolean?,
    ): PermissionState =
        mutex.withLock {
            val canRequest =
                when (action) {
                    PermissionAction.RequestForegroundLocation -> canAskAgain

                    // 설정에서 "매번 묻기"로 바꿨을 수 있다. 실제로 막혔는지는 다음 요청 결과로 다시 정한다.
                    PermissionAction.OpenAppSettings -> true

                    else -> null
                }
            if (canRequest != null) {
                val base = state.value ?: refreshLocked()
                state.value = base.copy(locationCanRequest = canRequest)
            }
            if (action == PermissionAction.ShowBatteryGuide) markBatteryGuideSeen()
            refreshLocked()
        }

    override fun openSettings(): PermissionAction = PermissionAction.OpenAppSettings

    // 배터리 안내를 봤거나 건너뛴 것을 남긴다(US3). 메모리에 true를 두면 뒤따르는 refreshLocked가 DB에 쓴다.
    private suspend fun markBatteryGuideSeen() {
        val base = state.value ?: refreshLocked()
        state.value = base.copy(batteryGuideSeen = true)
    }

    // refresh의 saveObserved는 battery_guide_seen 열을 건드리지 않으므로 따로 쓴다.
    private suspend fun writeBatteryGuideSeen(stored: PermissionState) {
        try {
            databases.currentOrNull()?.permissionStateDao()?.markBatteryGuideSeen(stored.toEntity().deviceId)
        } catch (_: SQLiteException) {
            // 메모리 값은 남아 있고 다음 refresh에서 다시 쓴다.
        } catch (_: IllegalStateException) {
            // 쓰는 사이 로그아웃으로 DB가 닫혔다.
        }
    }

    private fun granted(permission: String): Boolean = appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun location(): LocationPermission {
        val foreground = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        return when {
            !foreground -> LocationPermission.NONE
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> LocationPermission.ALWAYS
            granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) -> LocationPermission.ALWAYS
            else -> LocationPermission.WHILE_IN_USE
        }
    }

    // 비적용 버전은 OS가 막지 않으므로 GRANTED로 둔다.
    private fun activity(): GrantState =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(Manifest.permission.ACTIVITY_RECOGNITION)) {
            GrantState.GRANTED
        } else {
            GrantState.DENIED
        }

    private fun notification(): GrantState {
        val enabled =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                granted(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                appContext.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true
            }
        return if (enabled) GrantState.GRANTED else GrantState.DENIED
    }

    private suspend fun readStored(): PermissionState? =
        try {
            databases
                .currentOrNull()
                ?.permissionStateDao()
                ?.get(deviceId.await().toString())
                ?.toDomain()
        } catch (_: SQLiteException) {
            null
        } catch (_: IllegalStateException) {
            // 읽는 사이 로그아웃으로 DB가 닫혔다.
            null
        }

    /** 권한 열만 쓰고 저장된 행을 돌려준다. DB가 없거나 실패하면 null. */
    private suspend fun save(state: PermissionState): PermissionState? =
        try {
            databases
                .currentOrNull()
                ?.permissionStateDao()
                ?.saveObserved(state.toEntity())
                ?.toDomain()
        } catch (_: SQLiteException) {
            // OS가 원본이라 저장에 실패해도 다음 refresh에서 다시 쓴다.
            null
        } catch (_: IllegalStateException) {
            // 쓰는 사이 로그아웃으로 DB가 닫혔다. 다음 계정 DB에는 다음 refresh가 쓴다.
            null
        }

    companion object {
        private const val PREFS = "learnrun_device"
        private const val KEY_DEVICE_ID = "device_id"

        /** 설치마다 한 번 만드는 기기 id. 재설치하면 새로 만든다(data-model 13절: 재설치 후 복원하지 않음). */
        fun deviceId(context: Context): Id {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.getString(KEY_DEVICE_ID, null)?.let { return Id(UUID.fromString(it)) }
            val created = UUID.randomUUID()
            prefs.edit { putString(KEY_DEVICE_ID, created.toString()) }
            return Id(created)
        }
    }
}
