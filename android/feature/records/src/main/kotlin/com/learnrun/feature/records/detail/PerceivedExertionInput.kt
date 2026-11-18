package com.learnrun.feature.records.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.learnrun.core.designsystem.component.LearnRunNumberKeys
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.list.RecordsMessage

private val choices = listOf("거뜬해요", "괜찮아요", "적당해요", "힘들어요", "한계예요")

/** 체감 강도 1~5. 저장된 값이 있으면 그 키가 눌려 있고, 저장 중에는 누를 수 없다. */
@Composable
fun PerceivedExertionInput(
    saved: Int?,
    saving: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        Text("오늘 얼마나 힘들었나요?", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        LearnRunNumberKeys(choices, saved, onSelect, enabled = !saving)
        RecordsMessage(saved?.let { "저장된 체감 강도 $it · ${choices.getOrNull(it - 1) ?: "정보 없음"}" } ?: "아직 고르지 않았어요")
    }
}
