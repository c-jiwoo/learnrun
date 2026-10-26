package com.learnrun.feature.records.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.list.RecordsMessage

@Composable
fun PerceivedExertionInput(
    saved: Int?,
    saving: Boolean,
    onSelect: (Int) -> Unit,
) {
    val choices = listOf("거뜬해요", "괜찮아요", "적당해요", "힘들어요", "한계예요")
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text("체감 강도", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        RecordsMessage(saved?.let { "저장된 체감 강도 $it · ${choices.getOrNull(it - 1) ?: "정보 없음"}" } ?: "아직 고르지 않았어요")
        choices.forEachIndexed { index, label ->
            LearnRunSecondaryButton("${index + 1} $label", { onSelect(index + 1) }, enabled = !saving)
        }
    }
}
