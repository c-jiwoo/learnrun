package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.RunId

/** 009가 수준 안내 전에 기다리는 004 판정·승급 저장 진입점. */
fun interface ReportStageFinalizer {
    suspend fun finalizeRun(runId: RunId)
}
