package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.RunId

/**
 * report가 없는 종료 run의 종료 처리를 마무리한다(009 `FinalizeRunResultUseCase`). 앱 시작 때 계정 DB가 열리면 core:data가 부른다.
 * 같은 run을 이미 처리 중이면 그 처리를 기다린다. 짧은 기록 판정은 판정 엔진이, "워치만" 수신 전 건너뛰기는 종료 처리가 맡는다.
 */
fun interface PendingReportFinalizer {
    suspend fun finalize(runId: RunId)
}
