package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.GrantState
import java.time.Instant

/** 설정 화면이 상태 아래에 보여 줄 이유와 그때의 [status]. 상태가 같아도 이유마다 안내와 버튼이 다르다. */
enum class WatchSetupIssue(
    val status: WatchStatus,
) {
    // 페어링된 Wear OS 워치가 없다. 연결 버튼을 잠근다.
    NO_WATCH(WatchStatus.NOT_PAIRED),

    // 갤럭시 워치4(Wear OS 3)보다 오래된 워치만 있다.
    UNSUPPORTED_MODEL(WatchStatus.NOT_PAIRED),

    // 쓸 수 있는 워치가 있지만 사용자가 연결하지 않았거나 해제했다.
    NOT_LINKED(WatchStatus.NOT_PAIRED),

    // US5-4: 워치 앱이 지워졌으면 "연결 안 됨"으로 보고 다시 설치하라고 안내한다.
    APP_NOT_INSTALLED(WatchStatus.NOT_PAIRED),

    UNREACHABLE(WatchStatus.DISCONNECTED),
    EXERCISE_PERMISSION_DENIED(WatchStatus.NO_PERMISSION),
}

/** [WatchConnection.resolve] 결과. [watch]는 고른 활성 워치이고, 지원 워치가 없으면 null이다. */
data class WatchConnectionState(
    val status: WatchStatus,
    val issue: WatchSetupIssue?,
    val watch: WatchCapabilities?,
)

/**
 * phone이 본 워치 목록으로 현재 상태를 정하는 규칙(013 data-model 1·2절, spec US1).
 *
 * - 사용자가 연결하지 않았거나 해제했으면 [WatchStatus.NOT_PAIRED]다. 005는 이때 워치 방식을 숨긴다.
 * - 통신이 끊기면 마지막으로 알던 설치·권한보다 [WatchStatus.DISCONNECTED]를 먼저 알린다.
 * - Health Connect 권한은 보지 않는다. 보충 수집 여부만 정한다.
 */
object WatchConnection {
    private val LATEST_FIRST =
        compareByDescending<WatchCapabilities, Instant?>(nullsFirst()) { it.lastConnectedAt }.thenBy { it.nodeId }

    // 갤럭시 워치4가 처음 나온 Wear OS 3의 API 레벨. 워치 앱 minSdk와 같다.
    const val MIN_WEAR_SDK = 30

    /** 워치 앱이 알린 SDK로 지원 여부를 정한다. 아직 모르면 막지 않고 설치를 안내한다. */
    fun isSupported(wearSdkInt: Int?): Boolean = wearSdkInt == null || wearSdkInt >= MIN_WEAR_SDK

    /** 지원 워치 중 마지막으로 연결한 것. 연결 시각이 같거나 없으면 nodeId 순으로 고른다. */
    fun activeWatch(watches: List<WatchCapabilities>): WatchCapabilities? =
        watches
            .filter { it.supported }
            .sortedWith(LATEST_FIRST)
            .firstOrNull()

    fun resolve(
        watches: List<WatchCapabilities>,
        reachableNodeIds: Set<String>,
        linked: Boolean,
    ): WatchConnectionState {
        if (watches.isEmpty()) return WatchSetupIssue.NO_WATCH.let { WatchConnectionState(it.status, it, null) }
        val active =
            activeWatch(watches)
                ?: return WatchSetupIssue.UNSUPPORTED_MODEL.let { WatchConnectionState(it.status, it, null) }
        val issue =
            when {
                !linked -> WatchSetupIssue.NOT_LINKED
                active.nodeId !in reachableNodeIds -> WatchSetupIssue.UNREACHABLE
                !active.appInstalled -> WatchSetupIssue.APP_NOT_INSTALLED
                active.exercisePermission != GrantState.GRANTED -> WatchSetupIssue.EXERCISE_PERMISSION_DENIED
                else -> null
            }
        return WatchConnectionState(issue?.status ?: WatchStatus.CONNECTED, issue, active)
    }
}
