package com.learnrun.feature.engagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.feature.engagement.home.HomeEngagementBar

/** 004 홈 `topBarContent` slot에 넣는 상태 연결 화면. app 모듈이 hiltViewModel로 [viewModel]을 넘긴다. */
@Composable
fun HomeEngagementBarRoute(
    viewModel: EngagementSummaryViewModel,
    modifier: Modifier = Modifier,
) {
    val total by viewModel.totalXp.collectAsStateWithLifecycle()
    HomeEngagementBar(totalXp = total, modifier = modifier)
}

/** 011 나의 기록 상단 요약. 011 화면이 생기기 전에는 app 모듈이 기록 탭 자리 표시 위에 넣는다. */
@Composable
fun EngagementSummaryHeaderRoute(
    viewModel: EngagementSummaryViewModel,
    modifier: Modifier = Modifier,
) {
    val total by viewModel.totalXp.collectAsStateWithLifecycle()
    EngagementSummaryHeader(totalXp = total, modifier = modifier)
}
