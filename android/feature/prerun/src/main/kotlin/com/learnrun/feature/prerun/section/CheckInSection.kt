package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.component.LearnRunChoiceGroup
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.PreRunCheckIn

/** 통증과 피로도는 필수이고 통증 부위는 선택이다. 안내 시점과 저장은 ViewModel이 결정한다. */
@Composable
fun CheckInSection(
    value: PreRunCheckIn,
    onPain: (Boolean) -> Unit,
    onArea: (PainArea) -> Unit,
    onFatigue: (Int) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunCard(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("오늘 몸 상태", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            if (value.complete) Text("답했어요", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.successText)
        }
        Text("아픈 데가 있나요?", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
        LearnRunChoiceGroup(Modifier.fillMaxWidth()) {
            LearnRunChoiceButton(
                "없어요",
                value.pain == false,
                { onPain(false) },
                Modifier.weight(1f).testTag("checkin_pain_no"),
                accent = false,
            )
            LearnRunChoiceButton(
                "있어요",
                value.pain == true,
                { onPain(true) },
                Modifier.weight(1f).testTag("checkin_pain_yes"),
                accent = false,
            )
        }
        if (value.pain == true) {
            Text("어디가 아픈가요? 여러 곳을 골라도 돼요", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
            PainArea.displayOrder.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                    pair.forEach { area ->
                        LearnRunChoiceButton(
                            area.label(),
                            area in value.painAreas,
                            { onArea(area) },
                            Modifier.weight(1f).testTag("checkin_area_${area.name}"),
                            accent = false,
                            multiple = true,
                        )
                    }
                }
            }
        }
        Text("피로도", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
        LearnRunChoiceGroup(Modifier.fillMaxWidth()) {
            (1..5).forEach { level ->
                LearnRunChoiceButton(
                    level.toString(),
                    value.fatigue == level,
                    { onFatigue(level) },
                    Modifier.weight(1f).testTag("checkin_fatigue_$level"),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("가뿐해요", style = LearnRunTheme.typography.micro, color = LearnRunTheme.colors.textSecondary)
            Text("많이 지쳤어요", style = LearnRunTheme.typography.micro, color = LearnRunTheme.colors.textSecondary)
        }
        LearnRunSecondaryButton("다음", onConfirm, Modifier.testTag("checkin_confirm"))
    }
}

private fun PainArea.label(): String =
    when (this) {
        PainArea.KNEE -> "무릎"
        PainArea.ANKLE -> "발목"
        PainArea.SOLE -> "발바닥"
        PainArea.SHIN -> "정강이"
        PainArea.CALF -> "종아리"
        PainArea.THIGH -> "허벅지"
        PainArea.LOWER_BACK -> "허리"
        PainArea.OTHER -> "기타"
    }
