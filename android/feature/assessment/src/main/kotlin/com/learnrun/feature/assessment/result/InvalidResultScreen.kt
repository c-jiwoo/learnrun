package com.learnrun.feature.assessment.result

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapJumpTrack
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.feature.assessment.AssessmentDemo
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.assessmentTopBarGap
import com.learnrun.feature.assessment.durationText
import com.learnrun.core.designsystem.R as DesignR

object InvalidResultTestTags {
    const val RETRY = "assessment_invalid_retry"
    const val EMPHASIS = "assessment_invalid_emphasis"
    const val CLOSE = "assessment_invalid_close"
    const val ROUTE_MAP = "assessment_invalid_route_map"
    const val MEASURED = "assessment_invalid_measured"
    const val MOVING_LEFT = "assessment_invalid_moving_left"
}

// 원본 지도는 390×300이다. 첫 화면에 "다시 재기"까지 보이도록 높이를 줄였다.
private const val MAP_ASPECT = 390f / 220f

// 지도 위 문제 아이콘 타일은 살짝 기울어 있다(원본 rotate(-6deg)).
private const val ICON_TILT = -6f

private const val MS_PER_SECOND = 1_000L

/**
 * 무효 측정 결과(FR-017·021, research R6·R12). 체감 강도를 묻지 않고 이유·해결 방법과 "다시 재기"만 준다.
 * 마지막 유효 측정 뒤 3회 이상 이어지면 반복된 사유의 해결 방법을 강조한다. [onClose]가 있으면 왼쪽 위 닫기 키를 보인다.
 * [routeMap]이 있으면 이 측정에서 실제로 달린 길을 그린다(017 US4, 카카오맵 또는 지도 배경 없는 경로).
 * 없으면(화면 뼈대 테스트·미리보기) 가상 지도를 그리고, 신호가 약했던 기록은 튄 경로를 보여 준다(경로는 [AssessmentDemo] 테스트용 값).
 */
@Composable
fun InvalidResultScreen(
    state: AssessmentResultUiState.Invalid,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    routeMap: (@Composable (Modifier) -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val stagger = LearnRunTheme.motion.staggerMillis
    val reason = stringResource(reasonText(state.reason))
    AssessmentDioramaFrame(
        background = Brush.verticalGradient(listOf(colors.surfaceSunken, colors.field, colors.surface)),
        modifier = modifier,
        bottom = {
            LearnRunKeycapButton(
                text = stringResource(if (state.saveFailed) R.string.assessment_invalid_retry_save else R.string.assessment_invalid_retry),
                onClick = onRetry,
                leadingIcon = DesignR.drawable.ic_lucide_rotate_ccw,
                modifier = Modifier.testTag(InvalidResultTestTags.RETRY),
            )
        },
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (routeMap != null) {
                routeMap(Modifier.fillMaxWidth().aspectRatio(MAP_ASPECT).testTag(InvalidResultTestTags.ROUTE_MAP))
            } else if (state.reason == InvalidReason.POOR_GPS) {
                val track = AssessmentDemo.jumpyTrack
                RunMapJumpTrack(
                    track = track,
                    contentDescription = stringResource(R.string.assessment_invalid_map_jumps, track.jumps.size),
                    tag = stringResource(R.string.assessment_invalid_jumps, track.jumps.size),
                )
            } else {
                // 이 기록의 경로는 받지 않으므로 지도에는 GPS 상태 점만 둔다. 점 색으로 무엇이 문제였는지 보여 준다.
                RunMap(
                    meters = 0,
                    dot = reasonDot(state.reason),
                    contentDescription = reason,
                    modifier = Modifier.fillMaxWidth().aspectRatio(MAP_ASPECT),
                    padTop = RunMapDefaults.CardPadding,
                )
            }
            ReasonTile(
                icon = reasonIcon(state.reason),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = assessmentTopBarGap() - spacing.lg),
            )
            if (onClose != null) {
                LearnRunRoundIconButton(
                    icon = DesignR.drawable.ic_lucide_x,
                    contentDescription = stringResource(R.string.assessment_close),
                    onClick = onClose,
                    modifier =
                        Modifier
                            .padding(start = spacing.xl, top = assessmentTopBarGap() - spacing.xxs)
                            .testTag(InvalidResultTestTags.CLOSE),
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = spacing.xxl).enterUp()) {
            Text(text = reason, style = LearnRunTheme.typography.headlineLarge, color = colors.textPrimary)
            Spacer(Modifier.height(spacing.xxs + spacing.xs))
            Text(
                text = stringResource(detailText(state.reason)),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            // 판정에 쓴 값과 10분까지 남은 시간을 보여 왜 무효인지 알 수 있게 한다(S15P31E104-576).
            // 위치 문제(신호 약함·권한 꺼짐)는 더 달린다고 풀리지 않고 거리도 믿기 어려워 시간·거리 부족일 때만 보인다.
            val sustained = state.sustainedMs
            val distance = state.distanceMeters
            val shortRun = state.reason == InvalidReason.SHORT_MOVING_TIME || state.reason == InvalidReason.SHORT_DISTANCE
            if (sustained != null && distance != null && shortRun) {
                Spacer(Modifier.height(spacing.sm))
                // 버틴 시간과 남은 시간을 같은 초 단위에서 계산해 둘을 더하면 정확히 10분이 되게 한다.
                val shownMs = sustained / MS_PER_SECOND * MS_PER_SECOND
                val km = AssessmentFormat.kilometers(distance)
                val measured = stringResource(R.string.assessment_invalid_measured, durationText(shownMs), km)
                Text(
                    text = measured,
                    style = LearnRunTheme.typography.label,
                    color = colors.textPrimary,
                    modifier = Modifier.testTag(InvalidResultTestTags.MEASURED),
                )
                val leftMs = AssessmentRules.MIN_MOVING_MS - shownMs
                if (state.reason == InvalidReason.SHORT_MOVING_TIME && leftMs > 0) {
                    Text(
                        text =
                            stringResource(
                                R.string.assessment_invalid_moving_left,
                                durationText(AssessmentRules.MIN_MOVING_MS),
                                durationText(leftMs),
                            ),
                        style = LearnRunTheme.typography.label,
                        color = colors.cautionText,
                        modifier = Modifier.testTag(InvalidResultTestTags.MOVING_LEFT),
                    )
                }
            }
            if (state.saveFailed) {
                Spacer(Modifier.height(spacing.sm))
                Text(
                    text = stringResource(R.string.assessment_result_save_failed),
                    style = LearnRunTheme.typography.body,
                    color = colors.cautionText,
                )
            }
        }
        Spacer(Modifier.height(spacing.lg))
        val advice = state.advice
        LearnRunCard(
            modifier =
                Modifier
                    .padding(horizontal = spacing.screenHorizontal)
                    .fillMaxWidth()
                    .enterUp(stagger)
                    .then(if (advice.emphasis) Modifier.testTag(InvalidResultTestTags.EMPHASIS) else Modifier),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.xs),
        ) {
            if (advice.emphasis) {
                Text(
                    text = stringResource(R.string.assessment_invalid_streak, advice.streak),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.cautionText,
                    modifier = Modifier.padding(top = spacing.md),
                )
            }
            Text(
                text = stringResource(R.string.assessment_invalid_tips_title),
                style = LearnRunTheme.typography.label,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = spacing.md, bottom = spacing.xxs),
            )
            tips(state.reason, advice.tip, advice.emphasis).forEachIndexed { index, tip ->
                HorizontalDivider(color = colors.line)
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = LearnRunTheme.sizes.touchTarget).padding(vertical = spacing.xxs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CheckBullet()
                    Text(
                        text = stringResource(tip),
                        modifier = Modifier.weight(1f),
                        style = if (advice.emphasis && index == 0) LearnRunTheme.typography.title else LearnRunTheme.typography.body,
                        color = colors.textPrimary,
                    )
                }
            }
        }
        if (state.firstMeasurement) {
            Text(
                text = stringResource(R.string.assessment_invalid_locked),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = spacing.md),
            )
        }
    }
}

/** 지도 위 문제 아이콘 흰 타일. */
@Composable
private fun ReasonTile(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .rotate(ICON_TILT)
                .size(LearnRunTheme.sizes.squareKey)
                .clip(LearnRunTheme.shapes.squareKey)
                .background(LearnRunTheme.colors.surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.size(LearnRunTheme.sizes.iconKey),
        )
    }
}

/** 해결 방법 앞 주요 색 체크 칸. */
@Composable
private fun CheckBullet() {
    Box(
        modifier =
            Modifier
                .clip(LearnRunTheme.shapes.checkbox)
                .background(LearnRunTheme.colors.primary.brush())
                .padding(LearnRunTheme.spacing.xs),
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_check),
            contentDescription = null,
            tint = LearnRunTheme.colors.onAccent,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
    }
}

/** 다시 잴 때 팁 세 줄. 첫 줄은 사유에 맞춘 해결 방법(연속 무효면 강조 문구)이고 나머지는 사유별 보조 팁이다. */
@StringRes
private fun tips(
    reason: InvalidReason?,
    tip: InvalidTip,
    emphasis: Boolean,
): List<Int> {
    val extra =
        when (reason) {
            InvalidReason.POOR_GPS -> {
                listOf(R.string.assessment_invalid_tip_gps_fix, R.string.assessment_invalid_tip_phone_close)
            }

            InvalidReason.SHORT_MOVING_TIME, InvalidReason.SHORT_DISTANCE -> {
                listOf(R.string.assessment_invalid_tip_walk_dont_stop, R.string.assessment_invalid_tip_slow_pace)
            }

            InvalidReason.PERMISSION_REVOKED -> {
                listOf(R.string.assessment_invalid_tip_permission_always, R.string.assessment_invalid_tip_gps_fix)
            }

            null -> {
                listOf(R.string.assessment_invalid_tip_gps_fix, R.string.assessment_invalid_tip_walk_dont_stop)
            }
        }
    // 걷기 강조 문구와 걷기 보조 팁이 겹치면 보조 팁을 GPS 팁으로 바꾼다.
    val others =
        if (tip == InvalidTip.WALKING_IS_NOT_STOP) {
            extra.map { if (it == R.string.assessment_invalid_tip_walk_dont_stop) R.string.assessment_invalid_tip_gps_fix else it }
        } else {
            extra
        }
    return (listOf(tipText(tip, emphasis)) + others).distinct()
}

// 권한이 꺼졌거나 이유를 모르면 위치를 알 수 없으므로 점을 그리지 않는다.
private fun reasonDot(reason: InvalidReason?): RunMapDot =
    when (reason) {
        InvalidReason.POOR_GPS -> RunMapDot.WEAK
        InvalidReason.SHORT_MOVING_TIME, InvalidReason.SHORT_DISTANCE -> RunMapDot.PAUSE
        InvalidReason.PERMISSION_REVOKED, null -> RunMapDot.NONE
    }

@DrawableRes
private fun reasonIcon(reason: InvalidReason?): Int =
    when (reason) {
        InvalidReason.SHORT_MOVING_TIME -> DesignR.drawable.ic_lucide_timer
        InvalidReason.SHORT_DISTANCE -> DesignR.drawable.ic_lucide_route
        InvalidReason.POOR_GPS, InvalidReason.PERMISSION_REVOKED, null -> DesignR.drawable.ic_lucide_map_pin_off
    }

private fun reasonText(reason: InvalidReason?): Int =
    when (reason) {
        InvalidReason.PERMISSION_REVOKED -> R.string.assessment_invalid_reason_permission
        InvalidReason.POOR_GPS -> R.string.assessment_invalid_reason_poor_gps
        InvalidReason.SHORT_MOVING_TIME -> R.string.assessment_invalid_reason_short_time
        InvalidReason.SHORT_DISTANCE -> R.string.assessment_invalid_reason_short_distance
        null -> R.string.assessment_invalid_reason_unknown
    }

private fun detailText(reason: InvalidReason?): Int =
    when (reason) {
        InvalidReason.PERMISSION_REVOKED -> R.string.assessment_invalid_detail_permission
        InvalidReason.POOR_GPS -> R.string.assessment_invalid_detail_poor_gps
        InvalidReason.SHORT_MOVING_TIME -> R.string.assessment_invalid_detail_short_time
        InvalidReason.SHORT_DISTANCE -> R.string.assessment_invalid_detail_short_distance
        null -> R.string.assessment_invalid_detail_unknown
    }

private fun tipText(
    tip: InvalidTip,
    emphasis: Boolean,
): Int =
    when (tip) {
        InvalidTip.ENABLE_PERMISSION -> R.string.assessment_invalid_tip_permission
        InvalidTip.OPEN_SKY -> if (emphasis) R.string.assessment_invalid_tip_open_sky_emphasis else R.string.assessment_invalid_tip_open_sky
        InvalidTip.WALKING_IS_NOT_STOP -> R.string.assessment_invalid_tip_walking
        InvalidTip.RUN_LONGER -> R.string.assessment_invalid_tip_run_longer
        InvalidTip.RUN_FARTHER -> R.string.assessment_invalid_tip_run_farther
    }
