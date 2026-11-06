package com.learnrun.app.records

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.domain.fatigue.report.FatigueSectionMapper
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.feature.report.sections.FatigueSlotSection

/**
 * 011 기록 상세의 008 피로도 카드(2026-11-06). 결과 화면의 피로 자리와 같은 저장된 판정([FatigueSectionMapper])을 그대로 옮기고
 * 다시 판정하지 않는다. 008이 마감하기 전에 끝난 옛 기록은 저장된 판정이 없어 카드를 그리지 않는다.
 */
@Composable
fun RecordFatigueCard(
    runs: RunRepository,
    runId: RunId,
    modifier: Modifier = Modifier,
) {
    val record by remember(runId) { runs.observe(runId) }.collectAsStateWithLifecycle(initialValue = null)
    val model =
        remember(record) {
            record?.let { run -> run.tracking.fatigueEvaluation?.let { evaluation -> FatigueSectionMapper.map(run, evaluation) } }
        }
    FatigueSlotSection(model = model, modifier = modifier)
}
