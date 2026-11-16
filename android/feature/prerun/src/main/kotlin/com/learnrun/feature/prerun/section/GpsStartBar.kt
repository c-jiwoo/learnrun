package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.feature.prerun.PreRunTestTags
import com.learnrun.feature.prerun.R
import kotlinx.coroutines.delay
import com.learnrun.core.designsystem.R as DesignR

object GpsStartBarTags {
    const val CHECK_IN_FIRST = "prerun_check_in_first"
}

private const val CHECK_IN_HINT_MS = 2_500L

/** 시안 218:2·219:2의 GPS 상태와 시작 조작. 2026-11-06부터 화면 아래에 고정하지 않고 내용 끝에서 함께 스크롤한다. 준비 판정과 안내 노출 이력은 ViewModel이 맡는다. */
@Composable
fun GpsStartBar(
    gps: GpsStatus,
    action: PreRunPrimaryAction,
    showJumpNotice: Boolean,
    onStart: () -> Unit,
    onPermission: (PermissionCardKind) -> Unit,
    modifier: Modifier = Modifier,
    waitingForWatchStart: Boolean = false,
    watchSent: Boolean = false,
    onLeave: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(horizontal = LearnRunTheme.spacing.xl, vertical = LearnRunTheme.spacing.lg),
    checkInMissing: Boolean = false,
) {
    // 몸 상태를 고르기 전 잠긴 시작 키를 누르면 이유를 잠깐 보인다(FR-005, 2026-11-16). 평소에는 글을 늘리지 않는다.
    var checkInHint by remember { mutableIntStateOf(0) }
    if (checkInHint > 0) {
        LaunchedEffect(checkInHint) {
            delay(CHECK_IN_HINT_MS)
            checkInHint = 0
        }
    }
    Column(
        modifier.fillMaxWidth().padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 워치로 보낸 뒤에는 휴대폰에서 할 일이 없다(005 US1 AS6). 같은 준비를 다시 보내지 않고 홈으로 나갈 키만 둔다.
        if (watchSent) {
            Text(
                PreRunPhrases.text(PreRunPhrases.WATCH_START),
                Modifier.testTag("prerun_watch_sent"),
                color = LearnRunTheme.colors.textPrimary,
                style = LearnRunTheme.typography.body,
                textAlign = TextAlign.Center,
            )
            LearnRunKeycapButton(
                stringResource(R.string.prerun_watch_sent_home),
                onLeave,
                Modifier.testTag("prerun_watch_sent_home"),
                leadingIcon = DesignR.drawable.ic_lucide_house,
            )
            return@Column
        }
        if (waitingForWatchStart) {
            Text(
                PreRunPhrases.text(PreRunPhrases.WATCH_START_WAIT),
                Modifier.testTag("prerun_watch_start_wait"),
                color = LearnRunTheme.colors.textSecondary,
                style = LearnRunTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        } else if (gps != GpsStatus.NOT_USED) {
            // 잡히면 지도 태그 "위치 잡힘"이 알려 아래에는 따로 쓰지 않는다(2026-11-16).
            val phrase =
                when (gps) {
                    GpsStatus.READY, GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_OFF -> null
                    GpsStatus.SLOW -> PreRunPhrases.GPS_SLOW
                    else -> PreRunPhrases.GPS_SEARCHING
                }
            phrase?.let {
                Text(
                    PreRunPhrases.text(it),
                    Modifier.testTag("prerun_gps_status"),
                    color = LearnRunTheme.colors.textSecondary,
                    style = LearnRunTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (showJumpNotice && !waitingForWatchStart) {
            Text(
                PreRunPhrases.text(PreRunPhrases.GPS_JUMP_NOTICE),
                Modifier.testTag("prerun_gps_jump_notice"),
                color = LearnRunTheme.colors.textSecondary,
                style = LearnRunTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        }
        if (checkInHint > 0 && checkInMissing) {
            Text(
                stringResource(R.string.start_check_in_first),
                Modifier.testTag(GpsStartBarTags.CHECK_IN_FIRST),
                color = LearnRunTheme.colors.cautionText,
                style = LearnRunTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        }
        val button = Modifier.testTag(PreRunTestTags.PRIMARY_ACTION)
        val onLocked: (() -> Unit)? = if (checkInMissing) ({ checkInHint += 1 }) else null
        when (action) {
            is PreRunPrimaryAction.Start -> {
                LearnRunKeycapButton(
                    stringResource(R.string.prerun_start),
                    onStart,
                    button,
                    enabled = action.enabled && !waitingForWatchStart,
                    leadingIcon = DesignR.drawable.ic_lucide_play,
                    onDisabledClick = onLocked,
                )
            }

            is PreRunPrimaryAction.SendToWatch -> {
                LearnRunKeycapButton(
                    stringResource(R.string.prerun_send_to_watch),
                    onStart,
                    button,
                    enabled = action.enabled && !waitingForWatchStart,
                    leadingIcon = DesignR.drawable.ic_lucide_play,
                    onDisabledClick = onLocked,
                )
            }

            is PreRunPrimaryAction.PermissionCard -> {
                LocationPermissionCard(action.kind, { onPermission(action.kind) }, button)
            }
        }
    }
}

@Preview(name = "GPS · 찾는 중", showBackground = true)
@Composable
private fun GpsSearchingPreview() {
    LearnRunTheme {
        GpsStartBar(GpsStatus.SEARCHING, PreRunPrimaryAction.Start(false), false, {}, {})
    }
}

@Preview(name = "GPS · 준비 완료", showBackground = true)
@Composable
private fun GpsReadyPreview() {
    LearnRunTheme {
        GpsStartBar(GpsStatus.READY, PreRunPrimaryAction.Start(true), true, {}, {})
    }
}

@Preview(name = "워치로 보낸 뒤", showBackground = true)
@Composable
private fun WatchSentPreview() {
    LearnRunTheme {
        GpsStartBar(GpsStatus.NOT_USED, PreRunPrimaryAction.SendToWatch(false), false, {}, {}, watchSent = true)
    }
}
