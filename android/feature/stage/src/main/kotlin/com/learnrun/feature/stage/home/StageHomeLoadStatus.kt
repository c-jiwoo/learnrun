package com.learnrun.feature.stage.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.stage.R

/** 앱 내 홈과 독립 Route가 같은 조회 실패·재시도 UI를 사용한다. 오류 상세나 저장된 목표는 노출하지 않는다. */
@Composable
fun StageHomeLoadStatus(
    error: StageHomeLoadState.Error?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(LearnRunTheme.spacing.screenHorizontal), contentAlignment = Alignment.Center) {
        if (error == null) {
            val description = stringResource(R.string.stage_loading)
            CircularProgressIndicator(
                Modifier.testTag("stage_loading").semantics { contentDescription = description },
                color = LearnRunTheme.colors.primaryText,
            )
        } else {
            LearnRunCard(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("stage_load_error"),
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            ) {
                Text(
                    stringResource(R.string.stage_load_error_title),
                    style = LearnRunTheme.typography.headlineSmall,
                    color = LearnRunTheme.colors.textPrimary,
                )
                Text(
                    stringResource(if (error.conflict) R.string.stage_load_conflict_message else R.string.stage_load_error_message),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textSecondary,
                )
                LearnRunTextButton(stringResource(R.string.stage_load_retry), onRetry, Modifier.testTag("stage_load_retry"))
            }
        }
    }
}

@Preview
@Composable
private fun ConflictPreview() {
    LearnRunTheme { StageHomeLoadStatus(StageHomeLoadState.Error(conflict = true), {}) }
}

@Preview
@Composable
private fun LoadingPreview() {
    LearnRunTheme { StageHomeLoadStatus(null, {}) }
}
