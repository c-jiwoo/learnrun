package com.learnrun.feature.records.distance

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.ComparisonCategory
import com.learnrun.core.domain.records.ComparisonTargetCatalog
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.withSmallUnit
import kotlinx.coroutines.awaitCancellation
import java.util.Locale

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

/**
 * 누적 거리 카드. 큰 총 거리와 비교 문구 한두 줄, 높이 비교 대상(에펠탑~에베레스트)을 세운 섬 그림을 둔다.
 * 카드를 누르면 다른 비교 대상을 고른다(FR-018). 누적이 0이면 비교 대신 첫 달리기 안내만 둔다.
 */
@Composable
fun CumulativeDistanceCard(
    state: CumulativeDistanceState,
    onRotate: () -> Unit,
    onRetry: () -> Unit,
) {
    val card = state.card
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val comparable = card != null && !card.emptyGuide
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("records_cumulative_distance").clickable(
            enabled = comparable,
            onClickLabel = "다른 대상으로 비교하기",
            onClick = onRotate,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        RecordsCardTitle("누적 거리", trailing = if (comparable) "누르면 다른 대상이 나와요" else null)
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
                Text(
                    withSmallUnit(distanceText(card.totalMeters), LearnRunTheme.typography.title),
                    style = LearnRunTheme.typography.numberLarge,
                    color = colors.textPrimary,
                )
                card.phrases.forEachIndexed { index, phrase ->
                    if (index == 0) {
                        Text(highlightNumber(phrase.displayValue), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                    } else {
                        Text(phrase.displayValue, style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                }
                LandmarkScene(Modifier.padding(top = spacing.sm))
                LandmarkLabels()
            }
        }
    }
}

/** 비교 문구 안 숫자를 강조 색으로 칠한다. 글자는 바꾸지 않는다. */
@Composable
private fun highlightNumber(text: String): AnnotatedString {
    val accent = LearnRunTheme.colors.primaryText
    return buildAnnotatedString {
        append(text)
        Regex("""[0-9][0-9.,]*[^ ]*""").find(text)?.let { addStyle(SpanStyle(color = accent), it.range.first, it.range.last + 1) }
    }
}

private val landmarks = ComparisonTargetCatalog.targets.filter { it.category == ComparisonCategory.HEIGHT }

@Composable
private fun LandmarkLabels() {
    Row(Modifier.fillMaxWidth()) {
        landmarks.forEach { target ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    target.name.removeSuffix(" 높이"),
                    style = LearnRunTheme.typography.labelSmall,
                    color = LearnRunTheme.colors.textPrimary,
                    maxLines = 1,
                )
                Text(
                    String.format(Locale.KOREA, "%.2fkm", target.distanceMeters / 1_000),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
        }
    }
}
