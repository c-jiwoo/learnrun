package com.learnrun.feature.tracking.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunHoldKeycapButton
import com.learnrun.core.designsystem.component.LearnRunInlineNote
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunRunPill
import com.learnrun.core.designsystem.component.LearnRunStatTile
import com.learnrun.core.designsystem.component.RunPillTone
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.feature.tracking.R
import com.learnrun.core.designsystem.R as DesignR

/**
 * 자동 종료를 끈 러닝이 목표를 채운 순간의 카드(006 FR-025, Figma 228:2). 기록은 끝낼 때까지 이어진다.
 * 2026-11-11(S15P31E104-533)에 지웠다가 2026-11-17(S15P31E104-689) 설정으로 끈 러닝에만 되살렸다.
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

/** 목표 도달 카드 아래 키. 길게 눌러 끝내면 종료 확인 없이 결과로 가고, "계속 달리기"는 카드를 닫는다. */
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
