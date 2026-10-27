package com.learnrun.feature.records.distance

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.list.RecordsMessage
import kotlinx.coroutines.awaitCancellation

@Composable
fun CumulativeDistanceLifecycle(viewModel: CumulativeDistanceViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.onEnter()
            try {
                awaitCancellation()
            } finally {
                viewModel.onExit()
            }
        }
    }
}

@Composable
fun CumulativeDistanceCard(
    state: CumulativeDistanceState,
    onRotate: () -> Unit,
    onRetry: () -> Unit,
) {
    val card = state.card
    LearnRunCard(
        Modifier.testTag("records_cumulative_distance").clickable(
            enabled = card != null && !card.emptyGuide,
            onClickLabel = "다른 대상으로 비교하기",
            onClick = onRotate,
        ),
    ) {
        Text("지금까지 달린 거리", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        when {
            state.failed -> {
                RecordsMessage("누적 거리를 불러오지 못했어요")
                LearnRunTextButton("다시 시도", onRetry)
            }

            card == null -> {
                RecordsMessage("누적 거리를 불러오고 있어요")
            }

            card.emptyGuide -> {
                RecordsMessage("첫 달리기를 하면 비교가 시작돼요")
            }

            else -> {
                Text(distanceText(card.totalMeters), style = LearnRunTheme.typography.numberSmall, color = LearnRunTheme.colors.textStrong)
                card.phrases.forEach { RecordsMessage(it.displayValue) }
            }
        }
    }
}
