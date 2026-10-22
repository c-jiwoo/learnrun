package com.learnrun.feature.report.card

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.feature.report.R
import com.learnrun.feature.report.sections.SectionBody
import com.learnrun.feature.report.sections.SectionTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 결과 화면 맨 아래 블록의 "오늘의 한 장"(T073). 자동 카드 미리보기를 그리고, 그린 이미지를 [onAutoCardRendered]로 넘긴다.
 * 사진 카드 없이 결과 화면을 떠나면 이 이미지가 `AUTO` 카드로 저장된다(T075). [onPick]은 사진 선택기를 연다.
 */
@Composable
fun RecordCardSection(
    content: CardContent,
    message: CardMessage?,
    onPick: () -> Unit,
    onAutoCardRendered: (CardImage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layer = rememberGraphicsLayer()
    val rendered by rememberUpdatedState(onAutoCardRendered)
    // 미리보기를 그린 횟수. 값이 바뀐 뒤 처음 그려졌을 때 layer에서 이미지를 꺼낸다.
    val draws = remember { MutableStateFlow(0) }

    // 그리기 횟수는 화면 상태가 아니라 "이 content로 처음 그려졌는가"를 가르는 표시라 일부러 구독하지 않고 현재 값만 읽는다.
    @SuppressLint("StateFlowValueCalledInComposition")
    val drawsBefore = draws.value
    LaunchedEffect(content) {
        draws.first { it > drawsBefore }
        runCatching { layer.toCardImage() }.onSuccess { rendered(it) }
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        SectionTitle(stringResource(R.string.report_card_auto_title))
        RecordCardPreview(content = content, photo = null, modifier = Modifier.recordInto(layer) { draws.update { it + 1 } })
        SectionBody(stringResource(R.string.report_card_auto_notice))
        message?.let { CardMessageText(it) }
        LearnRunSecondaryButton(
            text = stringResource(R.string.report_card_pick),
            onClick = onPick,
            modifier = Modifier.fillMaxWidth().testTag(RecordCardTestTags.PICK),
        )
    }
}

/**
 * 사진 카드 화면(T073). 사진 위에 값을 얹은 미리보기, "비교 문구 넣기", 공유. 공유를 누르면 미리보기를 기록해 [onShare]로 넘긴다.
 * 미리보기를 이미지로 바꾸지 못하면 [onShareFailed]를 부른다.
 * 뒤로 가기는 [onBack]으로 결과 화면에 돌아간다.
 */
@Composable
fun RecordCardScreen(
    state: RecordCardUiState,
    photo: ImageBitmap?,
    onToggleComparison: () -> Unit,
    onShare: (CardImage) -> Unit,
    onBack: () -> Unit,
    onShareFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .verticalScroll(rememberScrollState())
                .systemBarsPadding()
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = stringResource(R.string.report_card_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
        )
        val content = state.content
        if (content != null) {
            RecordCardPreview(content = content, photo = photo, modifier = Modifier.recordInto(layer))
        }
        state.comparison?.let {
            LearnRunSecondaryButton(
                text = stringResource(if (state.comparisonOn) R.string.report_card_comparison_off else R.string.report_card_comparison_on),
                onClick = onToggleComparison,
                modifier = Modifier.fillMaxWidth().testTag(RecordCardTestTags.COMPARISON),
            )
        }
        state.message?.let { CardMessageText(it) }
        LearnRunPrimaryButton(
            text = stringResource(R.string.report_card_share),
            onClick = {
                scope.launch {
                    runCatching { layer.toCardImage() }
                        .onSuccess(onShare)
                        .onFailure { if (it !is CancellationException) onShareFailed() }
                }
            },
            enabled = content != null && photo != null && !state.sharing,
            modifier = Modifier.fillMaxWidth().testTag(RecordCardTestTags.SHARE),
        )
        LearnRunTextButton(
            text = stringResource(R.string.report_card_back),
            onClick = onBack,
            modifier = Modifier.testTag(RecordCardTestTags.BACK),
        )
    }
}

@Composable
private fun CardMessageText(message: CardMessage) {
    val text =
        when (message) {
            CardMessage.PICKER_UNAVAILABLE -> R.string.report_card_picker_unavailable
            CardMessage.PHOTO_FAILED -> R.string.report_card_photo_failed
            CardMessage.SHARE_FAILED -> R.string.report_card_share_failed
        }
    Text(
        text = stringResource(text),
        modifier = Modifier.testTag(RecordCardTestTags.MESSAGE),
        style = LearnRunTheme.typography.bodySmall,
        color = LearnRunTheme.colors.cautionText,
    )
}

/** 사진 선택기·사진 읽기·공유 시트 실행을 [RecordCardViewModel]과 잇는다. `ResultRoute`가 쓴다. */
class RecordCardController internal constructor(
    val state: RecordCardUiState,
    val photo: ImageBitmap?,
    val pick: () -> Unit,
)

@Composable
fun rememberRecordCardController(viewModel: RecordCardViewModel): RecordCardController {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> viewModel.onPhotoPicked(uri?.toString()) }
    var photo by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }

    val uri = state.photoUri
    LaunchedEffect(uri) {
        if (uri == null) {
            photo = null
        } else if (photo?.first != uri) {
            val decoded = CardPhotoDecoder.decode(context, uri.toUri())
            if (decoded == null) viewModel.onPhotoFailed() else photo = uri to decoded.asImageBitmap()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.shareRequests.collect { request ->
            if (ShareLauncher.launch(context, request.imagePath)) viewModel.onShareOpened(request.cardId) else viewModel.onShareFailed()
        }
    }
    return RecordCardController(
        state = state,
        photo = photo?.takeIf { it.first == uri }?.second,
        pick = {
            try {
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            } catch (e: ActivityNotFoundException) {
                viewModel.onPickerUnavailable()
            }
        },
    )
}
