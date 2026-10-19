package com.learnrun.feature.foundation.consent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.feature.foundation.R

/**
 * 로그인한 [userId]의 동의 문구가 바뀌었으면 [content] 위에 재동의 화면을 덮는다(FR-015).
 * 항목마다 동의하거나 거절하면 화면이 걷힌다. 거절해도 앱은 쓸 수 있다.
 * [content]는 늘 그려 둔다. 걷어 냈다가 다시 그리면 NavHost가 새로 만들어져 백스택·탭이 처음으로 돌아간다.
 * 문구를 확인하는 동안에는 확인 중 화면으로 덮어 홈이 잠깐 보였다가 재동의 화면으로 바뀌지 않게 한다.
 */
@Composable
fun ReconsentGate(
    userId: Id,
    consents: ConsentRepository,
    sync: SyncCoordinator,
    content: @Composable () -> Unit,
) {
    val viewModel = viewModel { ReconsentViewModel(consents, sync) }
    LaunchedEffect(viewModel, userId) { viewModel.bind(userId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val checking = state.account != userId
    val covered = checking || state.visible
    Box(modifier = Modifier.fillMaxSize()) {
        // 덮여 있는 동안에는 접근성 서비스가 뒤 화면을 읽지 않게 한다.
        Box(modifier = Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)) {
            content()
        }
        when {
            checking -> ReconsentChecking()
            state.visible -> ReconsentScreen(state = state, onAgree = viewModel::agree, onDecline = viewModel::decline)
        }
    }
}

@Composable
private fun ReconsentChecking() {
    val description = stringResource(R.string.reconsent_checking)
    Surface(modifier = Modifier.fillMaxSize().testTag(ConsentTestTags.RECONSENT_CHECKING)) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = description })
        }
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
