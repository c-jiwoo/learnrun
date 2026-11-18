package com.learnrun.core.data.watch

import com.learnrun.core.data.health.HealthConnectAccess
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.watch.WatchConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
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
 * - 페어링된 워치는 자동으로 연결 의도를 켠다(2026-11-14, S15P31E104-597). 설정에서 직접 끊었으면 켜지 않는다.
 * - 해제하면 직접 끊음을 남기고 연결 의도를 끈다. 이미 저장된 심박은 지우지 않는다(US1-3).
 *   연결 이력은 프로필에 남기지 않는다(001 프로필 watchConnected 제거, S15P31E104-622). 연결·해제 상태는 기기의 [WatchLinkStore]에만 있다.
 * - 설정의 연결 버튼은 직접 끊은 사용자가 다시 연결할 때 쓴다.
 * - 워치 측정 권한은 워치 앱이 Data Layer로 알린 값을, Health Connect 권한은 phone에서 따로 읽는다.
 * - 연결 의도는 그것을 만든 계정과 함께 저장한다. 로그인한 계정이 다르거나 앱을 다시 설치해 의도가 없으면 그 계정으로 새로 맞추고
 *   자동 연결한다. 다른 계정의 의도가 이 계정 프로필에 쓰이지 않고, 재설치 뒤에는 권한만 다시 묻는다(US5-5).
 * - 연결 확인은 연결 의도가 있을 때만 폴링 없이 지켜본다. 직접 끊은 사용자는 Data Layer를 읽지 않는다.
 */
class WatchPermissionCoordinator(
    private val connection: PhoneWatchConnection,
    private val links: WatchLinkStore,
    private val healthConnect: HealthConnectPermissionStore,
    private val profiles: ProfileRepository,
    private val scope: CoroutineScope,
) {
    fun observe(): Flow<WatchSetup> = combine(connection.observeState(), healthConnect.observe(), ::WatchSetup)

    /**
     * app 시작 때 한 번 부른다. 계정별 연결 의도 맞추기를 계속 지켜본다.
     * 앱을 다시 설치해 기기 값이 없거나 다른 계정이면 그 계정으로 의도를 새로 맞춘다(US5-5). 권한은 저장하지 않고
     * 다시 읽는다. Health Connect는 여기서 refresh하고, 워치 측정 권한은 의도가 복원돼 [WatchAvailabilityObserver]가
     * 구독할 때 워치 보고를 읽는다. 거절돼 있으면 설정 화면이 다시 요청한다.
     */
    fun start() {
        // 같은 계정이면 그대로 둔다. 연결을 눌렀지만 아직 연결되기 전이라 이력이 false일 수 있다.
        profiles
            .observe()
            .distinctUntilChanged { old, new -> old.userId == new.userId }
            .onEach { profile ->
                val owner = profile.userId.toString()
                // 연결 의도가 생기면 WatchAvailabilityObserver가 구독하며 워치 보고(측정 권한)를 새로 읽는다.
                // 페어링된 워치는 자동으로 연결로 본다(S15P31E104-597). 계정이 바뀌거나 재설치면 새로 맞추고, 같은 계정이면 직접
                // 끊지 않은 한 켠다.
                if (links.current.owner != owner) links.adopt(owner) else links.autoLink()
            }.launchIn(scope)
        scope.launch { healthConnect.refresh() }
    }

    /** 설정의 "갤럭시 워치 연결". 지금 로그인한 계정의 의도로 남기고, 설치·권한 단계는 상태의 이유로 안내한다. */
    fun connect() {
        scope.launch {
            links.linkByUser(
                profiles
                    .observe()
                    .first()
                    .userId
                    .toString(),
            )
            refresh()
        }
    }

    suspend fun disconnect() {
        links.unlinkByUser()
    }

    /** 앱 복귀·권한 화면 복귀 때 부른다. */
    suspend fun refresh() {
        healthConnect.refresh()
        connection.refresh()
    }
}
