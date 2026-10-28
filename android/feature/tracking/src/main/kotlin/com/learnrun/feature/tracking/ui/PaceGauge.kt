package com.learnrun.feature.tracking.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunPace
import com.learnrun.core.designsystem.component.LearnRunPaceGauge
import com.learnrun.core.designsystem.component.LearnRunPaceTag
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.feature.tracking.R
import java.util.Locale
import kotlin.math.roundToLong

object PaceGaugeTags {
    const val GAUGE = "pace_gauge"
    const val STATE = "pace_gauge_state"
}

/**
 * 느림·목표 범위·빠름 게이지(FR-017, T065). 왼쪽이 느림, 오른쪽이 빠름이고 표시 범위는 목표 범위 양쪽으로 범위 폭만큼 더 둔다.
 * 느림·빠름은 색만 쓰지 않고 라벨로도 구분한다(DESIGN.md 페이스). 목표 페이스가 없으면 그리지 않는다.
 * 지금 페이스를 모르면(멈춤·신호 불량) 위치 표시 없이 흐리게 그린다. [waiting]이면 가운데 라벨이 신호 대기 안내로 바뀐다.
 * 상태 라벨은 [PaceStateTag]가 따로 보인다.
 */
@Composable
fun PaceGauge(
    target: PaceRange?,
    currentPaceSecPerKm: Double?,
    @Suppress("UNUSED_PARAMETER") state: PaceState?,
    modifier: Modifier = Modifier,
    waiting: Boolean = false,
) {
    if (target == null) return
    val width = (target.slowSecPerKm - target.fastSecPerKm).coerceAtLeast(1.0)
    val slowest = target.slowSecPerKm + width
    val fastest = target.fastSecPerKm - width
    // 느릴수록 왼쪽(0), 빠를수록 오른쪽(1).
    val position = currentPaceSecPerKm?.let { ((slowest - it) / (slowest - fastest)).coerceIn(0.0, 1.0).toFloat() }
    LearnRunPaceGauge(
        position = position,
        slowLabel = stringResource(R.string.pace_slow),
        // 신호를 기다리는 동안은 가운데에 범위 대신 다시 잰다는 안내를 둔다.
        rangeLabel = if (waiting) stringResource(R.string.run_pace_waiting_gauge) else paceRangeText(target),
        fastLabel = stringResource(R.string.pace_fast),
        dimmed = position == null,
        modifier = modifier.testTag(PaceGaugeTags.GAUGE),
    )
}

/** 10초 확정 페이스 상태 태그. 상태가 없으면 그리지 않는다. */
@Composable
internal fun PaceStateTag(
    state: PaceState?,
    modifier: Modifier = Modifier,
) {
    val (text, pace) =
        when (state ?: return) {
            PaceState.SLOW -> stringResource(R.string.pace_slow_tag) to LearnRunPace.SLOW
            PaceState.IN_RANGE -> stringResource(R.string.pace_in_range) to LearnRunPace.IN_RANGE
            PaceState.FAST -> stringResource(R.string.pace_fast_tag) to LearnRunPace.FAST
        }
    LearnRunPaceTag(text = text, pace = pace, modifier = modifier.testTag(PaceGaugeTags.STATE))
}

/** 7'35"~8'05". 빠른 끝을 먼저 쓴다. */
@Composable
internal fun paceRangeText(target: PaceRange): String =
    stringResource(R.string.run_pace_range, paceText(target.fastSecPerKm).orEmpty(), paceText(target.slowSecPerKm).orEmpty())

/** 7'05". 초는 반올림한다. */
internal fun paceText(secPerKm: Double?): String? {
    val total = secPerKm?.roundToLong() ?: return null
    return String.format(Locale.US, "%d'%02d\"", total / 60, total % 60)
}
