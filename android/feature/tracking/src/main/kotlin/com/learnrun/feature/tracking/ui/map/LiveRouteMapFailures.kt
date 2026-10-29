package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 달리는 도중 카카오맵 오류가 난 run(017 data-model 3절, FR-011). 오류가 나면 그 run이 끝날 때까지 대체 화면을 쓴다.
 * 작은 지도·펼친 지도·화면을 다시 만들어도 같은 값을 보도록 화면 밖(프로세스 범위)에 둔다. 다른 run이면 자동으로 풀린다.
 * 프로세스가 죽었다 이어 달리면 기록은 남아 있지 않아 카카오맵을 다시 시도한다.
 */
@Singleton
class LiveRouteMapFailures
    @Inject
    constructor() {
        private val failed = MutableStateFlow<RunId?>(null)

        /** 오류가 난 run. 없으면 null이다. */
        val failedRun: StateFlow<RunId?> = failed.asStateFlow()

        fun markFailed(runId: RunId) {
            failed.value = runId
        }

        fun isFailed(runId: RunId?): Boolean = runId != null && failed.value == runId
    }
