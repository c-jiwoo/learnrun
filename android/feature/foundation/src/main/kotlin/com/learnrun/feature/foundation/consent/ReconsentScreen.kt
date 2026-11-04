package com.learnrun.feature.foundation.consent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LocalScreenCovered
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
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
 * 덮여 있는 동안 [content]에는 [LocalScreenCovered]를 true로 넘긴다.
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
            // 덮인 동안 아래 홈이 "봤다"를 기록하지 않게 알린다(012 FR-025 목표 달성 카드).
            CompositionLocalProvider(LocalScreenCovered provides (covered || LocalScreenCovered.current)) { content() }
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
    // Surface가 뒤 화면으로 가는 터치를 막는다.
    Surface(color = LearnRunTheme.colors.screen, modifier = Modifier.fillMaxSize().testTag(ConsentTestTags.RECONSENT_CHECKING)) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                color = LearnRunTheme.colors.primary.mid,
                modifier = Modifier.semantics { contentDescription = description },
            )
        }
    }
}

/** 바뀐 동의 문구를 항목마다 다시 묻는 화면. 가입 동의와 같은 금고 디오라마 아래 항목 카드를 늘어놓는다. */
@Composable
fun ReconsentScreen(
    state: ReconsentUiState,
    onAgree: (ConsentKind) -> Unit,
    onDecline: (ConsentKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Surface(color = colors.surface, modifier = modifier.fillMaxSize().testTag(ConsentTestTags.RECONSENT_SCREEN)) {
        FirstRunScaffold(scene = FirstRunScene.CONSENT) {
            FirstRunHeading(
                title = stringResource(R.string.reconsent_title),
                message = stringResource(R.string.reconsent_description),
            )
            state.items.forEach { item ->
                LearnRunCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                        Text(text = stringResource(item.kind.title()), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                        // 고지 본문은 서버 consent_documents가 원본이다.
                        Text(text = item.text, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            LearnRunKeycapButton(
                                text = stringResource(R.string.reconsent_decline),
                                onClick = { onDecline(item.kind) },
                                style = LearnRunKeycapStyle.SECONDARY,
                                modifier = Modifier.weight(1f).testTag(ConsentTestTags.reconsentDecline(item.kind)),
                            )
                            LearnRunKeycapButton(
                                text = stringResource(R.string.reconsent_agree),
                                onClick = { onAgree(item.kind) },
                                modifier = Modifier.weight(1f).testTag(ConsentTestTags.reconsentAgree(item.kind)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "재동의 · 두 항목", widthDp = 390, heightDp = 1000)
@Composable
private fun ReconsentScreenPreview() {
    LearnRunTheme {
        ReconsentScreen(
            state =
                ReconsentUiState(
                    items =
                        listOf(
                            ReconsentItem(ConsentKind.AI_FEEDBACK, consentId = null, textVersion = "v2", text = "바뀐 AI 피드백 고지 본문"),
                            ReconsentItem(ConsentKind.TRAINING, consentId = null, textVersion = "v2", text = "바뀐 학습 활용 고지 본문"),
                        ),
                ),
            onAgree = {},
            onDecline = {},
        )
    }
}
