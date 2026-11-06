package com.learnrun.feature.stage.home

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.stageGoalText
import java.util.Locale
import kotlin.math.roundToLong

/**
 * 홈 위에 단계 시트나 전체 여정이 떠 있는지. 앱 하단 메뉴가 이 값을 보고 숨어 시트가 화면 아래까지 덮게 한다.
 * 홈이 화면에서 빠지면 false로 돌아간다.
 */
object StageHomeChrome {
    var coversBottomBar by mutableStateOf(false)
        internal set
}

internal const val STAGES_PER_ZONE = 3
internal const val LAST_STAGE = 30
private const val LAST_ZONE = 9

// 이름표에 "정상"을 붙이는 지형(설산). 지형 마지막 단계가 봉우리다.
private const val SUMMIT_ZONE = 7

internal fun zoneOf(stage: Int): Int = ((stage - 1) / STAGES_PER_ZONE).coerceIn(0, LAST_ZONE)

internal fun zoneFirstStage(zone: Int): Int = zone * STAGES_PER_ZONE + 1

internal fun zoneLastStage(zone: Int): Int = zone * STAGES_PER_ZONE + STAGES_PER_ZONE

internal fun isSummit(stage: Int): Boolean = zoneOf(stage) == SUMMIT_ZONE && stage == zoneLastStage(SUMMIT_ZONE)

internal fun TodayRunPlan.current(): Int = requireNotNull(currentStageNumber)

internal fun TodayRunPlan.maxReached(): Boolean = challenge is ChallengeAvailability.AwaitingNextGoal

/** 최고 단계에서 기본 회차가 도전이면 가상의 다음 목표 대신 기록 유지로 보여 준다. */
internal fun nextRunKind(plan: TodayRunPlan): RunSlotKind =
    if (plan.defaultKind == RunSlotKind.CHALLENGE && plan.maxReached()) {
        RunSlotKind.MAINTENANCE
    } else {
        requireNotNull(plan.defaultKind)
    }

/** 단계의 노드 상태. 지금 단계 아래는 통과, 바로 위는 기록 도전, 그 위는 잠김이다. */
internal fun TodayRunPlan.nodeState(stage: Int): StageNodeState {
    val current = current()
    return when {
        stage < current -> StageNodeState.DONE
        stage == current -> StageNodeState.CURRENT
        stage == current + 1 && challenge is ChallengeAvailability.Available -> StageNodeState.NEXT
        else -> StageNodeState.LOCKED
    }
}

/**
 * 홈에서 기록 도전을 준비할 수 있는 단계인지. 바로 위 단계뿐 아니라 그 위 잠긴 단계도 고를 수 있다(FR-019).
 * 계획에 그 단계 목표가 없으면(최고 단계·오래된 계획) 고르지 못한다.
 */
internal fun TodayRunPlan.canChallenge(stage: Int): Boolean =
    stage > current() &&
        (
            stage in challengeTargets ||
                (challenge as? ChallengeAvailability.Available)?.targetStage == stage
        )

/**
 * 단계 목표. 지금·도전·낮은 단계는 plan 값을 쓴다. 위 단계는 [TodayRunPlan.challengeTargets]의 실제 목표를 쓰고,
 * 거기에도 없는 단계만 사다리 규칙(단계마다 같은 폭)으로 이어서 셈한다.
 */
internal fun TodayRunPlan.goalFor(stage: Int): Goal {
    val current = current()
    val maintenance = requireNotNull(maintenance).goal
    (challenge as? ChallengeAvailability.Available)?.takeIf { it.targetStage == stage }?.let { return it.goal }
    if (stage == current) return maintenance
    challengeTargets[stage]?.let { return it.goal }
    lowerStageTargets[stage]?.let { return it.goal }
    return stepGoal(maintenance, stage - current)
}

internal fun TodayRunPlan.paceFor(stage: Int): PaceRange =
    (challenge as? ChallengeAvailability.Available)?.takeIf { it.targetStage == stage }?.paceRange
        ?: challengeTargets[stage]?.paceRange
        ?: lowerStageTargets[stage]?.paceRange
        ?: requireNotNull(maintenance).paceRange

private fun stepGoal(
    base: Goal,
    steps: Int,
): Goal {
    val rule = StageRuleConfig.DEFAULT
    return when (base.axis) {
        Axis.DURATION -> {
            base.copy(
                durationMs =
                    (
                        requireNotNull(
                            base.durationMs,
                        ) + steps * rule.durationStepMs
                    ).coerceIn(rule.minDurationMs, rule.maxDurationMs),
            )
        }

        Axis.DISTANCE -> {
            base.copy(
                distanceMeters =
                    (
                        requireNotNull(
                            base.distanceMeters,
                        ) + steps * rule.distanceStepMeters
                    ).coerceIn(rule.minDistanceMeters, rule.maxDistanceMeters),
            )
        }

        Axis.RECORD -> {
            base.copy(targetTimeMs = (requireNotNull(base.targetTimeMs) - steps * rule.recordStepMs).coerceAtLeast(rule.minRecordMs))
        }

        Axis.WEIGHT -> {
            error("체중 목표는 스테이지 목표가 아니다")
        }
    }
}

/** 한 단계 오를 때 목표가 바뀌는 폭. 기록 줄이기 축은 줄어드는 시간이다. */
internal fun stepOf(axis: Axis): Goal {
    val rule = StageRuleConfig.DEFAULT
    return when (axis) {
        Axis.DISTANCE -> Goal(axis = Axis.DISTANCE, distanceMeters = rule.distanceStepMeters.toDouble())
        Axis.RECORD -> Goal(axis = Axis.DURATION, durationMs = rule.recordStepMs)
        else -> Goal(axis = Axis.DURATION, durationMs = rule.durationStepMs)
    }
}

/** 페이스 범위 가운데 값(초/km). 홈 요약 줄의 페이스와 거리·시간 환산에 쓴다. */
internal fun PaceRange.middle(): Double = (fastSecPerKm + slowSecPerKm) / 2

/** 홈 요약 줄의 거리·시간. 목표가 아닌 쪽은 가운데 페이스로 환산한다. */
internal class HomeSummary(
    val distanceKm: Double,
    val minutes: Long,
)

internal fun summaryOf(
    goal: Goal,
    pace: PaceRange,
): HomeSummary {
    val secPerKm = pace.middle()
    return when (goal.axis) {
        Axis.DURATION -> {
            val seconds = requireNotNull(goal.durationMs) / 1_000.0
            HomeSummary(seconds / secPerKm, (seconds / 60).roundToLong())
        }

        Axis.DISTANCE -> {
            val km = requireNotNull(goal.distanceMeters) / 1_000
            HomeSummary(km, (km * secPerKm / 60).roundToLong())
        }

        Axis.RECORD -> {
            HomeSummary(requireNotNull(goal.distanceMeters) / 1_000, (requireNotNull(goal.targetTimeMs) / 60_000.0).roundToLong())
        }

        Axis.WEIGHT -> {
            error("체중 목표는 스테이지 목표가 아니다")
        }
    }
}

/** 0.1km 단위 거리 글. */
@Composable
internal fun kilometersText(km: Double): String = stringResource(R.string.stage_goal_kilometers, String.format(Locale.ROOT, "%.1f", km))

@Composable
internal fun minutesText(minutes: Long): String = stringResource(R.string.stage_goal_minutes, minutes.toString())

/** 두 목표 사이 범위. 시간 축은 "24~28분"처럼 앞 단위를 줄인다. */
@Composable
internal fun goalRangeText(
    from: Goal,
    to: Goal,
): String {
    val end = stageGoalText(to)
    val fromMs = from.durationMs
    return if (from.axis == Axis.DURATION && fromMs != null && fromMs % 60_000 == 0L) {
        "${fromMs / 60_000}~$end"
    } else {
        "${stageGoalText(from)}~$end"
    }
}

/** 낱말 끝에 받침이 있는지. 숫자와 영문 단위(km·m)는 읽는 소리로 본다. 조사(이에요/예요, 을/를)를 고를 때 쓴다. */
internal fun hasFinalConsonant(word: String): Boolean {
    val last = word.trimEnd().lastOrNull() ?: return false
    return when {
        last in '가'..'힣' -> (last - '가') % 28 != 0
        last.isDigit() -> last in "013678"
        else -> last.lowercaseChar() in "lmnr"
    }
}

/**
 * 숫자 글꼴(Manrope) 줄에 한글(단계·분)이 섞이면 대체 글꼴 높이만큼 줄이 커진다. 레이아웃 높이를 [style] 줄 높이로 고정하고
 * 글자는 그 가운데에 그린다.
 */
@Composable
internal fun Modifier.numberLine(style: TextStyle): Modifier {
    val height = with(LocalDensity.current) { style.lineHeight.toDp() }
    return height(height).wrapContentHeight(unbounded = true)
}

/**
 * 숫자 글꼴 줄의 한글(단계·분)을 본문 한글 글꼴의 굵은 글자로 바꾼다. Manrope에는 한글이 없어 대체 글꼴의 보통 굵기로 그려지는데,
 * 시안은 숫자처럼 굵다.
 */
@Composable
internal fun numberText(text: String): AnnotatedString {
    val hangul = SpanStyle(fontFamily = LearnRunTheme.typography.label.fontFamily, fontWeight = FontWeight.ExtraBold)
    return buildAnnotatedString {
        text.forEach { c -> if (c in '가'..'힣') withStyle(hangul) { append(c) } else append(c) }
    }
}
