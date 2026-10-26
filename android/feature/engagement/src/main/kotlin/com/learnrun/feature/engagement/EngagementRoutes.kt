package com.learnrun.feature.engagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.feature.engagement.home.HomeEngagementBar
import com.learnrun.feature.engagement.home.WeeklyGoalCard

/** 004 홈 `topBarContent` slot에 넣는 상태 연결 화면. app 모듈이 hiltViewModel로 [viewModel]을 넘긴다. */
@Composable
fun HomeEngagementBarRoute(
    viewModel: EngagementSummaryViewModel,
    modifier: Modifier = Modifier,
) {
    val total by viewModel.totalXp.collectAsStateWithLifecycle()
    val streak by viewModel.streakSummary.collectAsStateWithLifecycle()
    HomeEngagementBar(totalXp = total, currentStreak = streak?.currentStreak, modifier = modifier)
}

/**
 * 004 홈 `bottomCardContent` slot의 이번 주 목표 달성 카드(FR-025). 처음 그릴 때 그 주를 기록하고, 닫으면 이 화면에서만 숨긴다.
 * [reminderEnabled]는 012 알림 설정 켜짐 여부다.
 */
@Composable
fun WeeklyGoalCardRoute(
    viewModel: EngagementSummaryViewModel,
    reminderEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val streak by viewModel.streakSummary.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableStateOf(false) }
    val summary = streak ?: return
    if (dismissed) return
    WeeklyGoalCard(
        summary = summary,
        reminderEnabled = reminderEnabled,
        onShown = viewModel::onGoalCardShown,
        onDismiss = { dismissed = true },
        modifier = modifier,
    )
}

/** 011 나의 기록 상단 요약. 011 화면이 생기기 전에는 app 모듈이 기록 탭 자리 표시 위에 넣는다. */
@Composable
fun EngagementSummaryHeaderRoute(
    viewModel: EngagementSummaryViewModel,
    modifier: Modifier = Modifier,
) {
    val total by viewModel.totalXp.collectAsStateWithLifecycle()
    val streak by viewModel.streakSummary.collectAsStateWithLifecycle()
    EngagementSummaryHeader(totalXp = total, streak = streak, modifier = modifier)
}
