package com.learnrun.feature.tracking.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunHoldKeycapButton
import com.learnrun.core.designsystem.component.LearnRunHoldStyle
import com.learnrun.core.designsystem.component.LearnRunIconBadge
import com.learnrun.core.designsystem.component.LearnRunInlineNote
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunMapHandle
import com.learnrun.core.designsystem.component.LearnRunNoticeCard
import com.learnrun.core.designsystem.component.LearnRunProgressBar
import com.learnrun.core.designsystem.component.LearnRunProgressTone
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunRunPill
import com.learnrun.core.designsystem.component.LearnRunStatTile
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapRoute
import com.learnrun.core.designsystem.component.RunMapTagPlacement
import com.learnrun.core.designsystem.component.RunNoteTone
import com.learnrun.core.designsystem.component.RunPillTone
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.feature.tracking.R
import com.learnrun.feature.tracking.ui.map.KakaoRunMapRenderer
import com.learnrun.feature.tracking.ui.map.LiveRouteCameraState
import com.learnrun.feature.tracking.ui.map.LiveRouteMap
import com.learnrun.feature.tracking.ui.map.LiveRouteMapArgs
import com.learnrun.feature.tracking.ui.map.rememberLiveRouteCameraState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import com.learnrun.core.designsystem.R as DesignR

// 달리기 화면의 상태별 카드: 일시정지, 목표 도달, 목표 전 종료 확인, 위치 끊김, 펼친 지도.

/** 멈춘 동안 첫 카드. 멈춘 종류 태그, 멈춘 지 지난 시간, 이번 연속 구간에서 이어 달린 시간. */
@Composable
internal fun PausedCard(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
    values: RunExtras,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier = Modifier.fillMaxWidth().testTag(RunScreenTags.PAUSED_CARD), contentPadding = runCardPadding()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LearnRunRunPill(
                text = stringResource(R.string.run_paused_manual),
                tone = RunPillTone.NEUTRAL,
                icon = DesignR.drawable.ic_lucide_pause,
                modifier = Modifier.testTag(RunScreenTags.STATUS),
            )
            Spacer(Modifier.weight(1f))
            Text(text = stringResource(R.string.run_paused_for), color = colors.textSecondary, style = typography.caption)
            Text(
                text = clock(values.pausedForMs),
                color = colors.textPrimary,
                style = typography.numberSmall,
                modifier = Modifier.padding(start = spacing.xxs),
            )
        }
        Text(
            text = stringResource(R.string.run_paused_manual_title),
            color = colors.textPrimary,
            style = typography.headlineLarge,
            modifier = Modifier.padding(top = spacing.md),
        )
        if (streak != null) {
            Row(modifier = Modifier.fillMaxWidth().padding(top = spacing.sm), verticalAlignment = Alignment.Bottom) {
                NumberText(
                    text = clock(streak.currentMs),
                    color = colors.textDisabled,
                    style = typography.numberBig,
                    modifier = Modifier.weight(1f).testTag(RunScreenTags.REMAINING),
                )
                Text(
                    text = stringResource(R.string.run_streak_label, streak.segment),
                    color = colors.textSecondary,
                    style = typography.labelSmall,
                )
            }
            LearnRunProgressBar(
                streak.currentMs.toFloat() / streak.goalMs,
                Modifier.padding(top = spacing.md),
                tone = LearnRunProgressTone.PAUSED,
            )
            ProgressCaption(stringResource(R.string.run_streak_ends, streak.segment), clock(streak.goalMs))
        } else {
            NumberText(
                text = clock(snapshot.movingMs),
                color = colors.textDisabled,
                style = typography.numberBig,
                modifier = Modifier.padding(top = spacing.sm).testTag(RunScreenTags.REMAINING),
            )
        }
    }
}

/** 다시 달리면 연속 구간이 새로 시작된다는 노란 안내. */
@Composable
internal fun PausedNotice(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
    values: RunExtras,
) {
    val next = values.streakSegment + 1
    val body =
        listOfNotNull(
            when {
                snapshot.journeyKind == JourneyKind.REDUCE -> {
                    stringResource(R.string.run_paused_resume_notice)
                }

                snapshot.journeyKind == JourneyKind.HOLD && snapshot.continuousGoalMs == null -> {
                    stringResource(
                        R.string.run_paused_distance_notice,
                    )
                }

                else -> {
                    stringResource(R.string.run_paused_manual_notice, next)
                }
            },
            journeyRule(snapshot, streak),
        ).joinToString(" ")
    LearnRunNoticeCard(
        // 아래 지표 카드와 한 묶음으로 보이지 않게 조금 더 띄운다.
        modifier = Modifier.padding(bottom = LearnRunTheme.spacing.xl),
        title =
            stringResource(
                if (snapshot.journeyKind ==
                    JourneyKind.REDUCE
                ) {
                    R.string.run_paused_resume_title
                } else {
                    R.string.run_paused_notice_title
                },
            ),
        body = body,
    )
}

/**
 * 이어 달리는 시간 축의 연속 시간 조건 안내(006 FR-040). 기록 도전은 승급, 기록 유지는 완료 조건으로 말한다.
 * 연속 시간 조건이 없는 거리 축([streak]이 null)이나 다른 종류는 null이다.
 */
@Composable
private fun streakRule(
    kind: RunKind,
    streak: Streak?,
): String? {
    val goal = streak?.goalMs ?: return null
    return when (kind) {
        RunKind.CHALLENGE -> stringResource(R.string.run_rule_challenge_streak, minutes(goal))
        RunKind.MAINTENANCE -> stringResource(R.string.run_rule_maintenance_streak, minutes(goal))
        else -> null
    }
}

/**
 * 목표를 채운 순간의 카드(006 FR-025). 기록은 끝낼 때까지 이어진다.
 * 연속 조건이 있는 달리기([streak])는 연속 목표 시간을, 거리를 채우는 달리기는 목표 거리를 말한다(FR-038·FR-039).
 * 연속 조건이 없으면 연속 달성 칸 대신 이동 시간을 보인다.
 */
@Composable
internal fun GoalCard(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val text = goalCardText(snapshot, streak)
    LearnRunCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = spacing.sm)
                .enterUp()
                .testTag(RunScreenTags.GOAL_CARD),
        contentPadding = PaddingValues(horizontal = spacing.xl, vertical = spacing.cardPadding),
    ) {
        LearnRunRunPill(
            text = stringResource(R.string.run_goal_tag),
            tone = RunPillTone.PRIMARY,
            icon = DesignR.drawable.ic_lucide_check,
            modifier = Modifier.testTag(RunScreenTags.STATUS),
        )
        Text(
            text = stringResource(R.string.run_goal_title),
            color = colors.textPrimary,
            style = typography.display,
            modifier = Modifier.padding(top = spacing.md),
        )
        Text(
            text = text.body,
            color = colors.textStrong,
            style = typography.body,
            modifier = Modifier.padding(top = spacing.sm),
        )
        Row(modifier = Modifier.fillMaxWidth().padding(top = spacing.lg), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            LearnRunStatTile(text.tileValue, text.tileLabel, Modifier.weight(1f), highlighted = true)
            LearnRunStatTile(km(snapshot.distanceMeters), stringResource(R.string.run_distance_km), Modifier.weight(1f))
            LearnRunStatTile(
                paceText(snapshot.averagePaceSecPerKm) ?: stringResource(R.string.run_no_value),
                stringResource(R.string.run_average_pace),
                Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.padding(top = spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            LiveDot()
            Text(text = stringResource(R.string.run_goal_recording), color = colors.successText, style = typography.label)
            Text(text = clock(snapshot.elapsedMs), color = colors.successText, style = typography.numberSmall)
        }
        LearnRunInlineNote(
            text = text.note,
            modifier = Modifier.padding(top = spacing.md),
        )
    }
}

private class GoalCardText(
    val body: String,
    val tileValue: String,
    val tileLabel: String,
    val note: String,
)

@Composable
private fun goalCardText(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
): GoalCardText {
    val goalDistance = snapshot.goalDistanceMeters
    return when {
        streak != null -> {
            val minutes = minutes(streak.goalMs)
            GoalCardText(
                body = stringResource(R.string.run_goal_body, minutes),
                tileValue = clock(streak.goalMs),
                tileLabel = stringResource(R.string.run_goal_streak),
                note = stringResource(R.string.run_goal_note, minutes),
            )
        }

        goalDistance != null -> {
            val goalKm = km(goalDistance)
            GoalCardText(
                body = stringResource(R.string.run_goal_body_distance, goalKm),
                tileValue = clock(snapshot.movingMs),
                tileLabel = stringResource(R.string.run_lost_moving),
                note = stringResource(R.string.run_goal_note_distance, goalKm),
            )
        }

        else -> {
            GoalCardText(
                body = stringResource(R.string.run_goal_body_plain),
                tileValue = clock(snapshot.movingMs),
                tileLabel = stringResource(R.string.run_lost_moving),
                note = stringResource(R.string.run_goal_note_plain),
            )
        }
    }
}

/** 기록이 이어지고 있음을 알리는 초록 점. */
@Composable
private fun LiveDot() {
    val colors = LearnRunTheme.colors
    val halo = LearnRunTheme.spacing.xxs
    Box(
        Modifier
            .padding(halo)
            .size(LearnRunTheme.sizes.statusDot)
            .drawBehind {
                drawCircle(colors.success.copy(alpha = LIVE_HALO_ALPHA), radius = size.minDimension / 2 + halo.toPx())
                drawCircle(colors.success)
            },
    )
}

private const val LIVE_HALO_ALPHA = 0.18f

/** 아래 버튼 둘을 담는 자리. 조작 독 대신 화면 아래에 둔다. */
@Composable
private fun BottomActions(
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = spacing.xl, end = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) { content() }
}

@Composable
internal fun GoalActions(
    onFinish: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier,
) {
    BottomActions(modifier) {
        LearnRunHoldKeycapButton(
            text = stringResource(R.string.run_goal_finish),
            holdMillis = TrackingTokens.FINISH_HOLD_MS,
            onHoldComplete = onFinish,
            modifier = Modifier.testTag(RunScreenTags.GOAL_FINISH),
        )
        LearnRunKeycapButton(text = stringResource(R.string.run_continue), onClick = onContinue, style = LearnRunKeycapStyle.SECONDARY)
    }
}

@Composable
private fun durationObject(ms: Long): String = objectText(durationText(ms))

@Composable
private fun objectText(text: String): String = stringResource(objectParticleResource(text), text)

internal fun objectParticleResource(text: String): Int {
    val last = text.trimEnd().lastOrNull()?.code ?: return R.string.run_object_reul
    val hasFinalConsonant = last in 0xAC00..0xD7A3 && (last - 0xAC00) % 28 != 0
    return if (hasFinalConsonant) R.string.run_object_eul else R.string.run_object_reul
}

/** 이전 기록은 기존 축 문구를 유지하고, 새 러닝은 시작 당시 여정으로 안내한다. */
@Composable
private fun journeyRule(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
): String? {
    val challenge = snapshot.kind == RunKind.CHALLENGE
    if (snapshot.kind == RunKind.ASSESSMENT) return null
    return when (snapshot.journeyKind) {
        JourneyKind.EXTEND -> {
            val time = snapshot.continuousGoalMs ?: return null
            if (challenge) {
                val distance = snapshot.goalDistanceMeters ?: return null
                stringResource(R.string.run_rule_extend_challenge, durationObject(time), km(distance))
            } else {
                stringResource(R.string.run_rule_extend_maintenance, durationObject(time))
            }
        }

        JourneyKind.HOLD -> {
            val goal =
                snapshot.continuousGoalMs?.let {
                    durationObject(it)
                }
                    ?: snapshot.goalDistanceMeters?.let {
                        objectText(stringResource(R.string.run_distance_value, km(it)))
                    }
                    ?: return null
            stringResource(if (challenge) R.string.run_rule_hold_challenge else R.string.run_rule_hold_maintenance, goal)
        }

        JourneyKind.REDUCE -> {
            if (challenge) stringResource(R.string.run_rule_challenge_no_promotion) else null
        }

        null -> {
            streakRule(snapshot.kind, streak)
        }
    }
}

/** 목표 전에 종료를 길게 눌렀을 때 한 번 더 묻는 카드. 확인하는 동안에도 기록은 이어진다. */
@Composable
internal fun EndConfirmCard(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val challenge = snapshot.kind == RunKind.CHALLENGE
    // 첫 측정·재측정은 일찍 끝내도 여기까지 잰 값으로 저장하고 003 FR-009의 무효 기준으로만 판정한다. 승급·XP 문장은 쓰지 않는다.
    val assessment = snapshot.kind == RunKind.ASSESSMENT
    // 기록 도전은 통과 못 하면 실패, 기록 유지는 목표 양을 못 채운 미완료로 저장된다(006 FR-039·FR-040).
    val emphasis = stringResource(if (challenge) R.string.run_end_body_emphasis else R.string.run_end_body_emphasis_maintenance)
    val rule =
        journeyRule(snapshot, streak)
            ?: if (challenge) stringResource(R.string.run_rule_challenge_no_promotion) else null
    LearnRunCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = spacing.sm)
                .enterUp()
                .testTag(RunScreenTags.END_CONFIRM),
        contentPadding = PaddingValues(horizontal = spacing.xl, vertical = spacing.cardPadding),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            LearnRunIconBadge(DesignR.drawable.ic_lucide_triangle_alert, colors.warningBackground, colors.warningLip, colors.tileAmber.lip)
            Text(text = stringResource(R.string.run_end_title), color = colors.textPrimary, style = typography.display)
        }
        Text(
            text =
                if (assessment) {
                    AnnotatedString(
                        stringResource(
                            R.string.run_end_body_assessment,
                            minutes(AssessmentRules.MIN_MOVING_MS),
                            AssessmentRules.MIN_DISTANCE_METERS.toInt(),
                        ),
                    )
                } else {
                    buildAnnotatedString {
                        append(stringResource(R.string.run_end_body_prefix))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.paceSlow.text)) {
                            append(emphasis)
                        }
                        append(stringResource(R.string.run_end_body_suffix))
                        rule?.let { append(" $it") }
                    }
                },
            color = colors.textStrong,
            style = typography.body,
            modifier = Modifier.padding(top = spacing.md),
        )
        // 거리 축과 측정은 연속 시간 조건이 없어(FR-038) 최고 연속 칸을 그리지 않는다.
        if (streak != null && !assessment) {
            val goal = streak.goalMs
            val best = streak.bestMs
            Column(
                modifier =
                    Modifier
                        .padding(top = spacing.section)
                        .fillMaxWidth()
                        .background(colors.keyDisabled, LearnRunTheme.shapes.inset)
                        .padding(bottom = LearnRunTheme.elevation.option.lip)
                        .background(colors.field, LearnRunTheme.shapes.inset)
                        .padding(spacing.section),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.run_best_streak),
                        color = colors.textStrong,
                        style = typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.run_end_goal, clock(goal)),
                        color = colors.textSecondary,
                        style = typography.labelSmall,
                    )
                }
                NumberText(
                    text = clock(best),
                    color = colors.textPrimary,
                    style = typography.numberLarge,
                    modifier = Modifier.padding(top = spacing.xxs),
                )
                LearnRunProgressBar(best.toFloat() / goal, Modifier.padding(top = spacing.md), track = colors.keyDisabled)
                Text(
                    text = stringResource(R.string.run_end_left, durationText(goal - best)),
                    color = colors.primaryText,
                    style = typography.labelSmall,
                    modifier = Modifier.padding(top = spacing.xs),
                )
            }
        }
        if (!assessment) {
            val goalDistance = snapshot.goalDistanceMeters
            if (snapshot.journeyKind == JourneyKind.EXTEND && goalDistance != null) {
                Text(
                    text = stringResource(R.string.run_end_distance_summary, km(snapshot.distanceMeters), km(goalDistance)),
                    color = colors.textStrong,
                    style = typography.body,
                    modifier = Modifier.padding(top = spacing.md),
                )
            } else if (snapshot.journeyKind == JourneyKind.HOLD && goalDistance != null && snapshot.continuousGoalMs == null) {
                Text(
                    text =
                        stringResource(
                            R.string.run_end_hold_distance,
                            km(snapshot.maxContinuousDistanceMeters ?: 0.0),
                            km(goalDistance),
                        ),
                    color = colors.textStrong,
                    style = typography.body,
                    modifier = Modifier.padding(top = spacing.md),
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            LiveDot()
            Text(
                text = stringResource(if (assessment) R.string.run_end_status_assessment else R.string.run_end_status),
                color = colors.textSecondary,
                style = typography.caption,
            )
        }
    }
}

@Composable
internal fun EndConfirmActions(
    onContinue: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier,
) {
    BottomActions(modifier) {
        LearnRunKeycapButton(
            text = stringResource(R.string.run_continue),
            onClick = onContinue,
            modifier = Modifier.testTag(RunScreenTags.END_CONTINUE),
        )
        LearnRunHoldKeycapButton(
            text = stringResource(R.string.run_end_hold),
            holdMillis = TrackingTokens.FINISH_HOLD_MS,
            onHoldComplete = onFinish,
            style = LearnRunHoldStyle.CAUTION,
            modifier = Modifier.testTag(RunScreenTags.END_HOLD),
        )
    }
}

/** 위치 서비스가 꺼져 기록을 멈췄을 때(006 FR-008). 그때까지의 기록은 저장돼 있다. */
@Composable
internal fun LocationLostCard(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val best = streak?.bestMs
    LearnRunCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = spacing.sm)
                .enterUp()
                .testTag(RunScreenTags.LOCATION_LOST),
        contentPadding = PaddingValues(horizontal = spacing.xl, vertical = spacing.cardPadding),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            LearnRunIconBadge(DesignR.drawable.ic_lucide_map_pin_off, colors.cautionBackground, colors.cautionLip, colors.cautionText)
            Text(text = stringResource(R.string.run_lost_title), color = colors.textPrimary, style = typography.headline)
        }
        Text(
            text = stringResource(R.string.run_lost_body),
            color = colors.textStrong,
            style = typography.body,
            modifier = Modifier.padding(top = spacing.md),
        )
        Row(modifier = Modifier.fillMaxWidth().padding(top = spacing.lg), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            LearnRunStatTile(clock(snapshot.movingMs), stringResource(R.string.run_lost_moving), Modifier.weight(1f))
            LearnRunStatTile(km(snapshot.distanceMeters), stringResource(R.string.run_distance_km), Modifier.weight(1f))
            if (best != null) LearnRunStatTile(clock(best), stringResource(R.string.run_best_streak), Modifier.weight(1f))
        }
        if (streak != null && streak.bestMs < streak.goalMs) {
            LearnRunInlineNote(
                text = stringResource(R.string.run_lost_note, clock(streak.bestMs), minutes(streak.goalMs)),
                tone = RunNoteTone.WARNING,
                modifier = Modifier.padding(top = spacing.md),
            )
        }
    }
}

@Composable
internal fun LocationLostActions(
    onShowResult: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
) {
    BottomActions(modifier) {
        LearnRunKeycapButton(text = stringResource(R.string.run_lost_result), onClick = onShowResult)
        LearnRunKeycapButton(
            text = stringResource(R.string.run_lost_settings),
            onClick = onOpenSettings,
            style = LearnRunKeycapStyle.SECONDARY,
        )
    }
}

/**
 * 지도를 펼친 화면(017 US3). 실제로 달린 길 전체를 위 흐린 띠·아래 시트 밖에 맞추고, 끝난 1km마다 그 구간 페이스를 띄운다.
 * 손으로 끌거나 확대하면 따라가기를 멈추고, "내 위치"를 누르면 지금 위치로 돌아와 따라간다. 아래 시트에 남은 시간·현재 페이스·보조 지표만 남긴다.
 * 시트 손잡이를 누르거나 위로 올리면 [onCollapse]. 지도 오류 상태([RunUiState.mapFailed])는 작은 지도와 같이 쓴다.
 */
@Composable
internal fun ExpandedMap(
    state: RunUiState,
    snapshot: RunSessionSnapshot,
    values: RunExtras,
    onCollapse: () -> Unit,
    kakaoMap: KakaoRunMapRenderer? = null,
    onMapError: () -> Unit = {},
    camera: LiveRouteCameraState = rememberLiveRouteCameraState(),
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val streak = streakOf(snapshot, values)
    val noValue = stringResource(R.string.run_no_value)
    val dot = runMapDot(snapshot, state.routeCurrent)
    if (camera.locating) {
        LaunchedEffect(Unit) {
            delay(LOCATE_EMPHASIS_MS)
            camera.locateShown()
        }
    }
    Box(modifier = Modifier.fillMaxSize().testTag(RunScreenTags.MAP_EXPANDED)) {
        LiveRouteMap(
            args =
                LiveRouteMapArgs(
                    route = state.route,
                    // "내 위치" 직후에는 정확도 원을 넓게 그린다.
                    dot = if (camera.locating && dot == RunMapDot.RUN) RunMapDot.LOCATE else dot,
                    tag = stringResource(R.string.run_map_now, clock(streak?.currentMs ?: snapshot.movingMs)),
                    contentDescription = stringResource(R.string.run_map_description, km(snapshot.distanceMeters)),
                    mode = camera.mode,
                    padTop = RunMapDefaults.ExpandedPadTop,
                    padBottom = RunMapDefaults.ExpandedPadBottom,
                    padSide = RunMapDefaults.ExpandedPadSide,
                    // 페이스가 없는 1km도 자리를 지켜 다음 표시에 페이스가 밀리지 않게 한다.
                    kilometerPaces = state.route.kilometers.map { paceText(it.paceSecPerKm) ?: noValue },
                    tagPlacement = RunMapTagPlacement.UPPER_LEFT,
                    showHeading = false,
                    gesturesEnabled = true,
                    freeView = camera.freeView,
                ),
            kakao = kakaoMap,
            mapFailed = state.mapFailed,
            onMapError = onMapError,
            onUserMove = { view -> camera.onUserMove(view ?: camera.freeView) },
            modifier = Modifier.fillMaxSize(),
        )
        LearnRunRoundIconButton(
            icon = DesignR.drawable.ic_lucide_target,
            contentDescription = stringResource(R.string.run_map_locate),
            onClick = camera::locate,
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = spacing.md, end = spacing.screenHorizontal)
                    .testTag(RunScreenTags.MAP_LOCATE),
        )
        // 위쪽 상태 표시줄 아래가 지도에 묻히지 않게 흐린 띠를 둔다.
        Box(
            Modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.touchTarget * 2)
                .background(Brush.verticalGradient(listOf(colors.screen.copy(alpha = TOP_FADE_ALPHA), colors.screen.copy(alpha = 0f)))),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(colors.surface, LearnRunTheme.shapes.sheet)
                    .navigationBarsPadding()
                    // 아래 지표가 화면 끝에 붙지 않게 홈 표시줄 높이쯤 띄운다.
                    .padding(start = spacing.xxl, end = spacing.xxl, bottom = spacing.xxl + spacing.xs)
                    .pointerInput(Unit) { detectVerticalDragGestures { _, dragAmount -> if (dragAmount < 0) onCollapse() } },
        ) {
            LearnRunMapHandle(
                contentDescription = stringResource(R.string.run_map_collapse),
                onClick = onCollapse,
                color = colors.cardLip,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Row(modifier = Modifier.fillMaxWidth().padding(top = spacing.xxs), verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(text = stringResource(R.string.run_remaining_time), color = colors.textSecondary, style = typography.labelSmall)
                    NumberText(
                        text = clock((snapshot.remaining as? Remaining.Time)?.ms ?: snapshot.elapsedMs),
                        color = colors.textPrimary,
                        style = typography.numberBig,
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(text = stringResource(R.string.run_current_pace), color = colors.textSecondary, style = typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        PaceStateTag(snapshot.paceState, Modifier.alignByBaseline())
                        NumberText(
                            text = paceText(snapshot.currentPaceSecPerKm) ?: stringResource(R.string.run_pace_waiting),
                            color = colors.paceInRange.line,
                            style = typography.numberLarge,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
            }
            if (streak != null) {
                LearnRunProgressBar(streak.currentMs.toFloat() / streak.goalMs, Modifier.padding(top = spacing.md))
                ProgressCaption(
                    stringResource(R.string.run_streak_progress_segment, streak.segment, clock(streak.currentMs)),
                    clock(streak.goalMs),
                )
            }
            Box(
                Modifier
                    .padding(vertical = spacing.section)
                    .fillMaxWidth()
                    .height(LearnRunTheme.sizes.selectionBorder / 2)
                    .background(colors.line),
            )
            val unit = stringResource(R.string.run_distance_unit)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                listOf(
                    paceText(snapshot.averagePaceSecPerKm) to stringResource(R.string.run_average_pace),
                    "${km(snapshot.distanceMeters)} $unit" to stringResource(R.string.run_distance),
                    clock(snapshot.elapsedMs) to stringResource(R.string.run_elapsed),
                ).forEach { (value, label) ->
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        NumberText(
                            text = withUnit(value ?: stringResource(R.string.run_no_value), unit, typography.labelSmall),
                            color = colors.textPrimary,
                            style = typography.numberStat,
                        )
                        Text(text = label, color = colors.textSecondary, style = typography.caption, maxLines = 1)
                    }
                }
            }
        }
    }
}

private const val TOP_FADE_ALPHA = 0.85f

// "내 위치"를 누른 뒤 정확도 원을 넓게 보여 주는 시간
private const val LOCATE_EMPHASIS_MS = 1_500L

/** 7분 30초, 2분, 45초. */
@Composable
private fun durationText(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1_000).toInt()
    val m = total / 60
    val s = total % 60
    return when {
        m == 0 -> stringResource(R.string.run_seconds, s)
        s == 0 -> stringResource(R.string.run_minutes, m)
        else -> stringResource(R.string.run_minutes_seconds, m, s)
    }
}
