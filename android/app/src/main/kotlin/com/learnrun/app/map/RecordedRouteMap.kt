package com.learnrun.app.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.feature.report.ResultUiStateFactory
import com.learnrun.feature.report.route.RouteMap

/**
 * 끝난 run의 저장 경로 지도(017 US4). 측정 무효 결과 화면이 쓴다. 009 결과 화면과 같은 지도라
 * 카카오맵을 쓸 수 있으면 카카오맵 위에, 아니면 지도 배경 없이 출발·도착·끊긴 구간을 그린다. 경로가 없으면 "경로 없음"이다.
 */
@Composable
fun RecordedRouteMap(
    runs: RunRepository,
    runId: RunId,
    modifier: Modifier = Modifier,
) {
    val record by remember(runId) { runs.observe(runId) }.collectAsStateWithLifecycle(initialValue = null)
    val tracking = record?.tracking
    val route = remember(tracking) { tracking?.let(ResultUiStateFactory::route) ?: RouteMapData.EMPTY }
    RouteMap(route = route, modifier = modifier)
}
