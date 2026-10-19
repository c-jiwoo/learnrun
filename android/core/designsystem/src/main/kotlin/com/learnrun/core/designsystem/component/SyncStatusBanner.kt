package com.learnrun.core.designsystem.component

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R

/**
 * 배너에 보일 동기화 상태. designsystem은 domain에 의존하지 않아 호출하는 쪽이 SyncStatus에서 바꿔 넘긴다.
 * DELAYED는 대기가 길어진 경우다. WorkManager는 Doze·강제 중지 중에 돌지 않아 5분 안에 못 보낼 수 있다(research 5절).
 */
enum class SyncBannerState {
    IDLE,
    SYNCING,
    WAITING,
    DELAYED,
    ACTION_REQUIRED,
}

internal data class SyncBannerMessage(
    @param:StringRes val text: Int,
    val pendingCount: Int,
    val warning: Boolean,
)

/** 보일 문구. 보낼 것이 없고 확인할 것도 없으면 null이라 배너를 숨긴다. */
internal fun syncBannerMessage(
    state: SyncBannerState,
    pendingCount: Int,
): SyncBannerMessage? =
    when {
        state == SyncBannerState.ACTION_REQUIRED -> SyncBannerMessage(R.string.sync_banner_action_required, pendingCount, warning = true)
        pendingCount <= 0 || state == SyncBannerState.IDLE -> null
        state == SyncBannerState.SYNCING -> SyncBannerMessage(R.string.sync_banner_syncing, pendingCount, warning = false)
        state == SyncBannerState.DELAYED -> SyncBannerMessage(R.string.sync_banner_delayed, pendingCount, warning = true)
        else -> SyncBannerMessage(R.string.sync_banner_waiting, pendingCount, warning = false)
    }

/** 동기화 대기 건수와 지연을 알려 주는 공통 배너. 보일 것이 없으면 아무것도 그리지 않는다. */
@Composable
fun SyncStatusBanner(
    state: SyncBannerState,
    pendingCount: Int,
    modifier: Modifier = Modifier,
) {
    val message = syncBannerMessage(state, pendingCount) ?: return
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = if (message.warning) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (message.warning) colors.onErrorContainer else colors.onSecondaryContainer,
    ) {
        // 확인 필요 문구에는 건수가 없다.
        val counted = state != SyncBannerState.ACTION_REQUIRED
        Text(
            text = if (counted) stringResource(message.text, message.pendingCount) else stringResource(message.text),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
