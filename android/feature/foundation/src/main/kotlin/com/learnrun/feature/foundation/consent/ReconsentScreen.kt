package com.learnrun.feature.foundation.consent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.feature.foundation.R

/**
 * 앱 실행 때 동의 문구가 바뀌었으면 [content] 대신 재동의 화면을 보여 준다(FR-015).
 * 항목마다 동의하거나 거절하면 바로 [content]로 넘어간다. 거절해도 앱은 쓸 수 있다.
 */
@Composable
fun ReconsentGate(
    consents: ConsentRepository,
    sync: SyncCoordinator,
    content: @Composable () -> Unit,
) {
    val viewModel = viewModel { ReconsentViewModel(consents, sync) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.visible) {
        ReconsentScreen(state = state, onAgree = viewModel::agree, onDecline = viewModel::decline)
    } else {
        content()
    }
}

@Composable
fun ReconsentScreen(
    state: ReconsentUiState,
    onAgree: (ConsentKind) -> Unit,
    onDecline: (ConsentKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize().testTag(ConsentTestTags.RECONSENT_SCREEN)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = stringResource(R.string.reconsent_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                text = stringResource(R.string.reconsent_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.items.forEach { item ->
                HorizontalDivider()
                Text(text = stringResource(item.kind.title()), style = MaterialTheme.typography.titleMedium)
                // 고지 본문은 서버 consent_documents가 원본이다.
                Text(text = item.text, style = MaterialTheme.typography.bodyMedium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onDecline(item.kind) },
                        modifier = Modifier.weight(1f).testTag(ConsentTestTags.reconsentDecline(item.kind)),
                    ) { Text(text = stringResource(R.string.reconsent_decline)) }
                    Button(
                        onClick = { onAgree(item.kind) },
                        modifier = Modifier.weight(1f).testTag(ConsentTestTags.reconsentAgree(item.kind)),
                    ) { Text(text = stringResource(R.string.reconsent_agree)) }
                }
            }
        }
    }
}
