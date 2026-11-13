package com.learnrun.feature.prerun.section

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    // 잠긴 시작 키를 눌러 이유 안내를 잠깐 띄우는 중이다. 호출자가 몇 초 뒤 끈다.
    showPhonePositionHint: Boolean = false,
    // 휴대폰 위치 때문에 잠긴 시작 키를 눌렀다. 호출자가 안내를 띄우고 위치 선택으로 화면을 옮긴다.
    onBlockedStart: () -> Unit = {},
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
                // GPS가 잡혀도 휴대폰 위치를 고르기 전에는 키가 잠긴다. 늘 보이는 문구는 두지 않고, 잠긴 키를 누를 때만
                // 이유를 잠깐 보인다(S15P31E104-586, 화면 문구 원칙 2026-11-13).
                val blocked = needsPhonePosition && !action.enabled && !waitingForWatchStart
                AnimatedVisibility(
                    visible = blocked && showPhonePositionHint,
                    enter = fadeIn(LearnRunTheme.motion.enter.tween()),
                    exit = fadeOut(LearnRunTheme.motion.exit.tween()),
                ) {
                    Text(
                        PreRunPhrases.text(PreRunPhrases.PHONE_POSITION_REQUIRED),
                        Modifier.testTag(PreRunTestTags.PHONE_POSITION_REQUIRED),
                        color = LearnRunTheme.colors.cautionText,
                        style = LearnRunTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                    )
                }
                // 꺼진 키는 누름을 받지 않으므로, 잠긴 동안에만 키 위에 투명한 칸을 겹쳐 누름을 대신 받는다.
                Box {
                    LearnRunKeycapButton(
                        stringResource(R.string.prerun_start),
                        onStart,
                        button,
                        enabled = action.enabled && !waitingForWatchStart,
                        leadingIcon = DesignR.drawable.ic_lucide_play,
                    )
                    if (blocked) {
                        Spacer(
                            Modifier
                                .matchParentSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClickLabel = PreRunPhrases.text(PreRunPhrases.PHONE_POSITION_REQUIRED),
                                    onClick = onBlockedStart,
                                ).testTag(PreRunTestTags.BLOCKED_START),
                        )
                    }
                }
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
        GpsStartBar(
            GpsStatus.READY,
            PreRunPrimaryAction.Start(false),
            false,
            {},
            {},
            needsPhonePosition = true,
            showPhonePositionHint = true,
        )
    }
}

@Preview(name = "워치로 보낸 뒤", showBackground = true)
@Composable
private fun WatchSentPreview() {
    LearnRunTheme {
        GpsStartBar(GpsStatus.NOT_USED, PreRunPrimaryAction.SendToWatch(false), false, {}, {}, watchSent = true)
    }
}
