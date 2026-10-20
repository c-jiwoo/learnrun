package com.learnrun.feature.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * 012 `RunReminderPrompt(onDone, onSkip)` 대역. 알림 단계 slot(`reminderContent`)에 넣어 002 화면 테스트에서 쓴다.
 * 시간·요일 선택과 알림 설정 저장은 012가 하므로 여기에는 두 버튼만 있다.
 */
@Composable
fun FakeReminderPrompt(
    onDone: () -> Unit,
    onSkip: () -> Unit,
) {
    Column {
        Button(onClick = onDone) { Text(FakeReminderLabels.DONE) }
        TextButton(onClick = onSkip) { Text(FakeReminderLabels.SKIP) }
    }
}

/** 테스트가 버튼을 찾을 때 쓰는 글자. */
object FakeReminderLabels {
    const val DONE = "알림 켜기"
    const val SKIP = "건너뛰기"
}
