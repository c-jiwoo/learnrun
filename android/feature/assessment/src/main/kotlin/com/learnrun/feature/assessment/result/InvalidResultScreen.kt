package com.learnrun.feature.assessment.result

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.R
import com.learnrun.core.designsystem.R as DesignR

object InvalidResultTestTags {
    const val RETRY = "assessment_invalid_retry"
    const val EMPHASIS = "assessment_invalid_emphasis"
}

// 원본은 844 높이 화면에서 위 300을 지도에 쓴다.
private const val MAP_FRACTION = 0.32f

/**
 * 무효 측정 결과(FR-017·021, research R6·R12). 체감 강도를 묻지 않고 이유·해결 방법과 "다시 재기"만 준다.
 * 마지막 유효 측정 뒤 3회 이상 이어지면 반복된 사유의 해결 방법을 강조한다. 첫 유효 측정 전이면 스테이지 잠금이 그대로라고 알린다.
 */
@Composable
fun InvalidResultScreen(
    state: AssessmentResultUiState.Invalid,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val reason = stringResource(reasonText(state.reason))
    AssessmentDioramaFrame(
        background = SolidColor(colors.screen),
        modifier = modifier,
        bottom = {
            LearnRunKeycapButton(
                text = stringResource(R.string.assessment_invalid_retry),
                onClick = onRetry,
                leadingIcon = DesignR.drawable.ic_lucide_rotate_ccw,
                modifier = Modifier.testTag(InvalidResultTestTags.RETRY),
            )
        },
    ) { viewport ->
        // 무효 기록의 경로는 받지 않으므로 지도에는 GPS 상태 점만 둔다. 점 색으로 무엇이 문제였는지 보여 준다.
        RunMap(
            meters = 0,
            dot = reasonDot(state.reason),
            contentDescription = reason,
            modifier = Modifier.fillMaxWidth().height(viewport * MAP_FRACTION),
            padTop = RunMapDefaults.CardPadding,
        )
        Column(modifier = Modifier.padding(horizontal = spacing.xxl)) {
            LearnRunTag(text = stringResource(R.string.assessment_invalid_title), tone = LearnRunTagTone.WARNING)
            Spacer(Modifier.height(spacing.md))
            Text(text = reason, style = LearnRunTheme.typography.headline, color = colors.textPrimary)
            if (state.firstMeasurement) {
                Spacer(Modifier.height(spacing.sm))
                Text(
                    text = stringResource(R.string.assessment_invalid_locked),
                    style = LearnRunTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
        Spacer(Modifier.height(spacing.xl))
        val advice = state.advice
        LearnRunCard(
            modifier =
                Modifier
                    .padding(horizontal = spacing.screenHorizontal)
                    .fillMaxWidth()
                    .then(if (advice.emphasis) Modifier.testTag(InvalidResultTestTags.EMPHASIS) else Modifier),
        ) {
            if (advice.emphasis) {
                Text(
                    text = stringResource(R.string.assessment_invalid_streak, advice.streak),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.cautionText,
                )
                Spacer(Modifier.height(spacing.md))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                CheckBullet()
                Text(
                    text = stringResource(tipText(advice.tip, emphasis = advice.emphasis)),
                    modifier = Modifier.weight(1f),
                    style = if (advice.emphasis) LearnRunTheme.typography.title else LearnRunTheme.typography.body,
                    color = colors.textPrimary,
                )
            }
        }
    }
}

/** 해결 방법 앞 주요 색 원형 체크. */
@Composable
private fun CheckBullet() {
    Box(
        modifier =
            Modifier
                .clip(LearnRunTheme.shapes.circle)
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

// 권한이 꺼졌거나 이유를 모르면 위치를 알 수 없으므로 점을 그리지 않는다.
private fun reasonDot(reason: InvalidReason?): RunMapDot =
    when (reason) {
        InvalidReason.POOR_GPS -> RunMapDot.WEAK
        InvalidReason.SHORT_MOVING_TIME, InvalidReason.SHORT_DISTANCE -> RunMapDot.PAUSE
        InvalidReason.PERMISSION_REVOKED, null -> RunMapDot.NONE
    }

private fun reasonText(reason: InvalidReason?): Int =
    when (reason) {
        InvalidReason.PERMISSION_REVOKED -> R.string.assessment_invalid_reason_permission
        InvalidReason.POOR_GPS -> R.string.assessment_invalid_reason_poor_gps
        InvalidReason.SHORT_MOVING_TIME -> R.string.assessment_invalid_reason_short_time
        InvalidReason.SHORT_DISTANCE -> R.string.assessment_invalid_reason_short_distance
        null -> R.string.assessment_invalid_reason_unknown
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
