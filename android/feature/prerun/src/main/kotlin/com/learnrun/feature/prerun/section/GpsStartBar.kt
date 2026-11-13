package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.learnrun.core.designsystem.R as DesignR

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
    // 휴대폰만으로 달리는데 휴대폰 위치를 아직 안 골라 시작 키가 잠겼다(005 FR-012).
    needsPhonePosition: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = LearnRunTheme.spacing.xl, vertical = LearnRunTheme.spacing.lg),
) {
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
            val phrase =
                when (gps) {
                    GpsStatus.READY -> PreRunPhrases.GPS_READY
                    GpsStatus.SLOW -> PreRunPhrases.GPS_SLOW
                    GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_OFF -> null
                    else -> PreRunPhrases.GPS_SEARCHING
                }
            phrase?.let {
                Text(
                    PreRunPhrases.text(it),
                    Modifier.testTag("prerun_gps_status"),
                    color = if (gps == GpsStatus.READY) LearnRunTheme.colors.successText else LearnRunTheme.colors.textSecondary,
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
        val button = Modifier.testTag(PreRunTestTags.PRIMARY_ACTION)
        when (action) {
            is PreRunPrimaryAction.Start -> {
                // GPS가 잡혀도 휴대폰 위치를 고르기 전에는 키가 잠긴다. 회색 키만 보고 헤매지 않게 이유를 바로 위에 둔다(S15P31E104-586).
                if (needsPhonePosition && !action.enabled) {
                    Text(
                        PreRunPhrases.text(PreRunPhrases.PHONE_POSITION_REQUIRED),
                        Modifier.testTag("prerun_phone_position_required"),
                        color = LearnRunTheme.colors.cautionText,
                        style = LearnRunTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                    )
                }
                LearnRunKeycapButton(
                    stringResource(R.string.prerun_start),
                    onStart,
                    button,
                    enabled = action.enabled && !waitingForWatchStart,
                    leadingIcon = DesignR.drawable.ic_lucide_play,
                )
            }

            is PreRunPrimaryAction.SendToWatch -> {
                LearnRunKeycapButton(
                    stringResource(R.string.prerun_send_to_watch),
                    onStart,
                    button,
                    enabled = action.enabled && !waitingForWatchStart,
                    leadingIcon = DesignR.drawable.ic_lucide_play,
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

@Preview(name = "GPS 준비 완료 · 휴대폰 위치 안 고름", showBackground = true)
@Composable
private fun PhonePositionRequiredPreview() {
    LearnRunTheme {
        GpsStartBar(GpsStatus.READY, PreRunPrimaryAction.Start(false), false, {}, {}, needsPhonePosition = true)
    }
}

@Preview(name = "워치로 보낸 뒤", showBackground = true)
@Composable
private fun WatchSentPreview() {
    LearnRunTheme {
        GpsStartBar(GpsStatus.NOT_USED, PreRunPrimaryAction.SendToWatch(false), false, {}, {}, watchSent = true)
    }
}
