package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.feature.prerun.R

/**
 * "오늘 목표" 카드(2026-11-16, 옛 "스테이지 정보"). 스테이지·목표 줄(app이 넣는 slot, 004가 확정한 목표·목표 페이스 포함)을 담는다. 재측정 교체 예약 안내는 004 2.0.0에서 없앴다.
 * 단계는 [PreRunHeader]가 맨 위에 보여 준다. 이번 주 회차 줄은 2026-11-06에 뺐다.
 */
@Composable
fun TodayRunCard(
    state: PreRunState,
    modifier: Modifier = Modifier,
    selectionPanel: @Composable () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            stringResource(R.string.prerun_section_today_run),
            style = LearnRunTheme.typography.title,
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        selectionPanel()
    }
}
