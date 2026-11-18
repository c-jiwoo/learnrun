package com.learnrun.app.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.judge.PaceJudgementChart
import com.learnrun.feature.report.ResultUiStateFactory
import com.learnrun.feature.report.route.RouteMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 끝난 run의 저장 경로 지도(017 US4). 측정 무효 결과 화면이 쓴다. 009 결과 화면과 같은 지도라
 * 카카오맵을 쓸 수 있으면 카카오맵 위에, 아니면 지도 배경 없이 출발·도착·끊긴 구간을 그린다. 경로가 없으면 "경로 없음"이다.
 * [paceChart]가 있으면 그 판정 창으로 선을 페이스 색으로 칠한다. 기록 상세가 이미 만든 판정 그래프를 넘겨 같은 계산을 두 번 하지 않는다.
 */
@Composable
fun RecordedRouteMap(
    runs: RunRepository,
    runId: RunId,
    modifier: Modifier = Modifier,
    paceChart: PaceJudgementChart? = null,
) {
    val record by remember(runId) { runs.observe(runId) }.collectAsStateWithLifecycle(initialValue = null)
    // 긴 기록은 경로 점이 수천 개라 메인 스레드 밖에서 만든다.
    val route by produceState(RouteMapData.EMPTY, record?.tracking, paceChart) {
        value = record?.let { withContext(Dispatchers.Default) { ResultUiStateFactory.route(it, paceChart) } } ?: RouteMapData.EMPTY
    }
    RouteMap(route = route, modifier = modifier)
}
