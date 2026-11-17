package com.learnrun.feature.report.card

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.ShapedPressIndication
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
import com.learnrun.core.designsystem.R as DesignR

/**
 * 결과 화면 맨 아래 블록의 "오늘의 한 장"(T073). 자동 카드 미리보기를 그리고, 그린 이미지를 [onAutoCardRendered]로 넘긴다.
 * 사진 카드 없이 결과 화면을 떠나면 이 이미지가 `AUTO` 카드로 저장된다(T075).
 * [onAutoCardRendered]가 null이면(011 기록 상세) 이미지를 꺼내지 않는다. 자동 카드 저장은 결과 화면이 이미 했다.
 * "앨범에서 고르기"와 "사진 촬영하기"를 한 줄에 두고 각각 [onPickFromAlbum]과 [onPick]을 부른다.
 */
@Composable
fun RecordCardSection(
    content: CardContent,
    message: CardMessage?,
    onPick: () -> Unit,
    onAutoCardRendered: ((CardImage) -> Unit)?,
    modifier: Modifier = Modifier,
    onPickFromAlbum: (() -> Unit)? = null,
) {
    val layer = rememberGraphicsLayer()
    val rendered by rememberUpdatedState(onAutoCardRendered)
    // 미리보기를 그린 횟수. 값이 바뀐 뒤 처음 그려졌을 때 layer에서 이미지를 꺼낸다.
    val draws = remember { MutableStateFlow(0) }

    // 그리기 횟수는 화면 상태가 아니라 "이 content로 처음 그려졌는가"를 가르는 표시라 일부러 구독하지 않고 현재 값만 읽는다.
    @SuppressLint("StateFlowValueCalledInComposition")
    val drawsBefore = draws.value
    LaunchedEffect(content, onAutoCardRendered == null) {
        if (onAutoCardRendered == null) return@LaunchedEffect
        draws.first { it > drawsBefore }
        runCatching { layer.toCardImage() }.onSuccess { rendered?.invoke(it) }
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        SectionTitle(stringResource(R.string.report_card_auto_title))
        RecordCardPreview(content = content, photo = null, modifier = Modifier.recordInto(layer) { draws.update { it + 1 } })
        // 지난 러닝을 연 기록 상세는 자동 카드가 이미 저장돼 앨범 안내를 두지 않는다(2026-11-16).
        if (onAutoCardRendered != null) {
            SectionBody(stringResource(R.string.report_card_auto_notice), Modifier.testTag(RecordCardTestTags.AUTO_NOTICE))
        }
        message?.let { CardMessageText(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            onPickFromAlbum?.let {
                LearnRunKeycapButton(
                    text = stringResource(R.string.report_card_pick_album),
                    onClick = it,
                    style = LearnRunKeycapStyle.SECONDARY,
                    leadingIcon = DesignR.drawable.ic_lucide_image,
                    modifier = Modifier.weight(1f).testTag(RecordCardTestTags.PICK_ALBUM),
                )
            }
            LearnRunKeycapButton(
                text = stringResource(R.string.report_card_take_photo),
                onClick = onPick,
                style = LearnRunKeycapStyle.SECONDARY,
                leadingIcon = DesignR.drawable.ic_lucide_camera,
                modifier = Modifier.weight(1f).testTag(RecordCardTestTags.PICK),
            )
        }
    }
}

/**
 * 사진 카드 화면(T073, "공유하기" 시트). 사진 위에 값을 얹은 미리보기, 비교 문구 켜고 끄기, 공유. 공유를 누르면 미리보기를 기록해 [onShare]로 넘긴다.
 * 미리보기를 이미지로 바꾸지 못하면 [onShareFailed]를 부른다.
 * 뒤로 가기·닫기 키·바깥 어둠막은 [onBack]으로 결과 화면에 돌아간다.
 * [onRetake]·[onPickFromAlbum]이 있으면 미리보기 아래에 "다시 찍기"·"앨범에서 고르기"를 둬 사진을 바꾼다(T141).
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
    onRetake: (() -> Unit)? = null,
    onPickFromAlbum: (() -> Unit)? = null,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val content = state.content
    BackHandler(onBack = onBack)
    // 시트 뒤는 이 단계 지형 하늘이다. 결과 화면 위에 시트를 올린 모양을 따른다.
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.screen)
                .background(LearnRunTheme.zones.forStage(content?.stageNumber ?: 1).skyBrush()),
    ) {
        // 시트는 위쪽 하늘을 조금 남기고 화면 끝까지 채운다.
        LearnRunSheet(onDismissRequest = onBack, modifier = Modifier.statusBarsPadding().padding(top = spacing.xxl * 4).fillMaxHeight()) {
            Column(
                // 기록 상세에서 열면 하단 탭 아일랜드가 시트 위에 떠 있어 끝을 그 높이만큼 띄운다. 러닝 직후 결과 화면에서는 0이다.
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalNavIslandInset.current),
                verticalArrangement = Arrangement.spacedBy(spacing.lg),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.report_card_title),
                        style = LearnRunTheme.typography.headline,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    LearnRunRoundIconButton(
                        icon = DesignR.drawable.ic_lucide_x,
                        contentDescription = stringResource(R.string.report_card_back),
                        onClick = onBack,
                        modifier = Modifier.testTag(RecordCardTestTags.BACK),
                    )
                }
                if (content != null) {
                    RecordCardPreview(content = content, photo = photo, modifier = Modifier.recordInto(layer))
                }
                if (onRetake != null || onPickFromAlbum != null) {
                    // 공유하기로 사진 없이 연 창이면 아직 찍은 사진이 없어 "사진 촬영하기"로 쓴다(2026-11-16 UI 검수).
                    val takeLabel = if (state.photoUri == null) R.string.report_card_take_photo else R.string.report_card_retake
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        onRetake?.let {
                            LearnRunSecondaryButton(
                                text = stringResource(takeLabel),
                                onClick = it,
                                enabled = !state.sharing,
                                modifier = Modifier.weight(1f).testTag(RecordCardTestTags.RETAKE),
                            )
                        }
                        onPickFromAlbum?.let {
                            LearnRunSecondaryButton(
                                text = stringResource(R.string.report_card_pick_album),
                                onClick = it,
                                enabled = !state.sharing,
                                modifier = Modifier.weight(1f).testTag(RecordCardTestTags.PICK_ALBUM),
                            )
                        }
                    }
                }
                state.comparison?.let {
                    LearnRunCard(modifier = Modifier.fillMaxWidth()) {
                        ComparisonRow(on = state.comparisonOn, onToggle = onToggleComparison)
                    }
                }
                state.message?.let { CardMessageText(it) }
                LearnRunKeycapButton(
                    text = stringResource(R.string.report_card_share),
                    onClick = {
                        scope.launch {
                            runCatching { layer.toCardImage() }
                                .onSuccess(onShare)
                                .onFailure { if (it !is CancellationException) onShareFailed() }
                        }
                    },
                    leadingIcon = DesignR.drawable.ic_lucide_send,
                    enabled = content != null && (state.photoUri == null || photo != null) && !state.sharing,
                    modifier = Modifier.fillMaxWidth().testTag(RecordCardTestTags.SHARE),
                )
            }
        }
    }
}

/** 비교 문구 켜고 끄기. 줄 전체가 스위치다. */
@Composable
private fun ComparisonRow(
    on: Boolean,
    onToggle: () -> Unit,
) {
    // 눌림 물결은 둥근 칸 안에만 그린다. 글자·스위치가 칸 끝에 붙어 있어 겹 칸만 자른다(S15P31E104-670).
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = { onToggle() })
            .testTag(RecordCardTestTags.COMPARISON),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                Text(
                    text = stringResource(R.string.report_card_comparison),
                    style = LearnRunTheme.typography.title,
                    color = LearnRunTheme.colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.report_card_comparison_detail),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
            LearnRunSwitch(checked = on, onCheckedChange = null)
        }
        ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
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

/**
 * 결과 화면 밖에서 오늘의 한 장을 쓰는 진입점(011 기록 상세). 공유하거나 사진을 고르면 [content] 대신 [RecordCardScreen]을 그리고,
 * 아니면 자동 카드 미리보기 자리와 사진 고르기를 [content]에 넘긴다. 기록을 아직 못 읽었으면 자리는 null이다.
 * 자동 카드 저장(T075)은 결과 화면이 맡았으므로 여기서는 미리보기 이미지를 받지 않는다.
 */
@Composable
fun RecordCardHost(
    viewModel: RecordCardViewModel,
    modifier: Modifier = Modifier,
    content: @Composable (section: (@Composable () -> Unit)?, onPick: () -> Unit) -> Unit,
) {
    val card = rememberRecordCardController(viewModel)
    if (card.state.editing) {
        RecordCardScreen(
            state = card.state,
            photo = card.photo,
            onToggleComparison = viewModel::toggleComparison,
            onShare = card.share,
            onBack = viewModel::closeEditor,
            onShareFailed = viewModel::onShareFailed,
            modifier = modifier,
            onRetake = card.pick,
            onPickFromAlbum = card.pickFromAlbum,
        )
        return
    }
    val auto by viewModel.autoContent.collectAsStateWithLifecycle()
    val section: (@Composable () -> Unit)? =
        auto?.let { value ->
            {
                RecordCardSection(
                    content = value,
                    message = card.state.message,
                    onPick = card.pick,
                    onAutoCardRendered = null,
                    onPickFromAlbum = card.pickFromAlbum,
                )
            }
        }
    content(section, viewModel::openEditor)
}

/**
 * 카메라·사진 선택기·사진 읽기·공유 시트 실행을 [RecordCardViewModel]과 잇는다. `ResultRoute`·[RecordCardHost]가 쓴다.
 * [pick]은 시스템 카메라를 먼저 열고(009 FR-029, T141), 카메라 앱이 없으면 앨범을 연다. [pickFromAlbum]은 앨범을 바로 연다.
 */
class RecordCardController internal constructor(
    val state: RecordCardUiState,
    val photo: ImageBitmap?,
    val pick: () -> Unit,
    val pickFromAlbum: () -> Unit,
    // 미리보기 카드와 함께 사진만 담은 이미지(011 앨범 칸)를 저장한다.
    val share: (CardImage) -> Unit,
    val openEditor: () -> Unit,
)

@Composable
fun rememberRecordCardController(viewModel: RecordCardViewModel): RecordCardController {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> viewModel.onPhotoPicked(uri?.toString()) }
    // 카메라가 사진을 써 넣을 URI. 카메라 앱에 다녀오는 동안 화면이 다시 만들어져도 잃지 않게 저장한다.
    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }
    val camera =
        rememberLauncherForActivityResult(TakePicture()) { saved ->
            val uri = pendingCapture
            pendingCapture = null
            // 취소하면 아무것도 바꾸지 않는다. 이미 고른 사진이 있으면 그대로 둔다.
            if (saved && uri != null) viewModel.onPhotoPicked(uri)
        }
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
    val pickFromAlbum = {
        try {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            viewModel.onPickerUnavailable()
        }
    }
    val current = photo?.takeIf { it.first == uri }?.second
    return RecordCardController(
        state = state,
        openEditor = viewModel::openEditor,
        photo = current,
        share = { image -> viewModel.share(image, current?.let { PhotoOnlyImage(it.asAndroidBitmap()) }) },
        pick = {
            val target = runCatching { CardCameraCapture.newPhotoUri(context, keep = uri) }.getOrNull()
            if (target == null) {
                pickFromAlbum()
            } else {
                try {
                    pendingCapture = target.toString()
                    camera.launch(target)
                } catch (e: ActivityNotFoundException) {
                    // 카메라 앱이 없는 기기는 앨범으로 고른다.
                    pendingCapture = null
                    pickFromAlbum()
                }
            }
        },
        pickFromAlbum = pickFromAlbum,
    )
}
