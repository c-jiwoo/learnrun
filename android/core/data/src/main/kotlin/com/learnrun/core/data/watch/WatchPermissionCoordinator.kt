package com.learnrun.core.data.watch

import com.learnrun.core.data.health.HealthConnectAccess
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.watch.WatchConnectionState
import com.learnrun.core.domain.watch.WatchStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** 설정 화면이 그리는 워치·Health Connect 상태. 둘은 서로의 상태를 바꾸지 않는다. */
data class WatchSetup(
    val connection: WatchConnectionState,
    val healthConnect: HealthConnectAccess,
)

/**
 * 워치 연결·해제와 권한 읽기를 묶는 use case(013 US1·US5, FR-004).
 *
 * - 연결을 누르면 기기 연결 의도를 켜고, 상태가 처음 CONNECTED가 되면 001 프로필 `watchConnected`를 true로 남긴다.
 * - 해제하면 연결 의도를 끄고 프로필을 false로 바꾼다. 이미 저장된 심박은 지우지 않는다(US1-3).
 * - 워치 측정 권한은 워치 앱이 Data Layer로 알린 값을, Health Connect 권한은 phone에서 따로 읽는다.
 * - 앱을 다시 설치하면 기기 연결 의도는 사라지지만 프로필 이력이 true면 되살리고 권한은 다시 묻는다(US5-5).
 */
class WatchPermissionCoordinator(
    private val connection: PhoneWatchConnection,
    private val links: WatchLinkStore,
    private val healthConnect: HealthConnectPermissionStore,
    private val profiles: ProfileRepository,
    private val scope: CoroutineScope,
) {
    fun observe(): Flow<WatchSetup> = combine(connection.observeState(), healthConnect.observe(), ::WatchSetup)

    /** app 시작 때 한 번 부른다. 프로필 이력 복원과 연결 확인 시 프로필 갱신을 계속 지켜본다. */
    fun start() {
        scope.launch {
            if (profiles.observe().first().watchConnected && !links.current.linked) links.setLinked(true)
            refresh()
        }
        // 연결됐는데 이력이 아직 false일 때만 한 번 남긴다. 해제 직후에는 연결 의도가 꺼져 있어 다시 쓰지 않는다.
        combine(connection.observe(), profiles.observe().map { it.watchConnected }) { status: WatchStatus, saved: Boolean ->
            status == WatchStatus.CONNECTED && !saved
        }.distinctUntilChanged()
            .filter { needsSave -> needsSave && links.current.linked }
            .onEach { profiles.patch(ProfilePatch(watchConnected = Patch.Set(true))) }
            .launchIn(scope)
    }

    /** 설정의 "갤럭시 워치 연결". 이후 설치·권한 단계는 상태의 이유로 안내한다. */
    fun connect() {
        links.setLinked(true)
        scope.launch { refresh() }
    }

    suspend fun disconnect(): DomainResult<UserProfile> {
        links.setLinked(false)
        return profiles.patch(ProfilePatch(watchConnected = Patch.Set(false)))
    }

    /** 앱 복귀·권한 화면 복귀 때 부른다. */
    suspend fun refresh() {
        healthConnect.refresh()
        connection.refresh()
    }
}
