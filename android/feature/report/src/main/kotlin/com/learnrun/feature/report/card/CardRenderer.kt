package com.learnrun.feature.report.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.StageNode
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.feature.report.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.math.max

/**
 * 기록 카드 렌더러(T072, research 10절). 미리보기 composable을 [recordInto]로 [GraphicsLayer]에 기록하고,
 * [toCardImage]로 1080×1350 PNG를 만든다. 사진은 [CardPhotoDecoder]가 Bitmap으로 다시 그리므로 EXIF(위치 포함)가 결과 파일에 남지 않는다.
 * 카드에는 스테이지·달린 시간·"목표 페이스를 지킨 시간 N%"·선택한 비교 문구만 얹고 경로·위치·닉네임은 넣지 않는다(FR-031).
 */
object CardRenderer {
    /** 결과 PNG 크기(4:5). 화면 크기와 상관없이 이 크기로 다시 그린다. */
    const val WIDTH_PX = 1080
    const val HEIGHT_PX = 1350
    const val ASPECT_RATIO = WIDTH_PX.toFloat() / HEIGHT_PX
}

// 섬 장면은 카드 위쪽 0.6을 쓰고, 노드는 원래 크기의 0.8로 둔다.
private const val ISLAND_HEIGHT_FRACTION = 0.6f
private const val NODE_SCALE = 0.8f

object RecordCardTestTags {
    const val PREVIEW = "report_card_preview"
    const val PHOTO = "report_card_photo"
    const val PICK = "report_card_pick"
    const val PICK_ALBUM = "report_card_pick_album"
    const val RETAKE = "report_card_retake"
    const val COMPARISON = "report_card_comparison"
    const val SHARE = "report_card_share"
    const val BACK = "report_card_back"
    const val MESSAGE = "report_card_message"
    const val AUTO_NOTICE = "report_card_auto_notice"
}

/**
 * 카드 미리보기. [photo]가 없으면 자동 카드로, 스테이지 지형의 하늘 그라데이션(디자인 시스템 배경)을 깐다.
 * 값은 아래쪽 흰 카드 면에 얹어 어떤 사진 위에서도 읽히게 한다.
 */
@Composable
fun RecordCardPreview(
    content: CardContent,
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography
    val time = LocalTimeFormatter.current
    val zone = LearnRunTheme.zones.forStage(content.stageNumber ?: 1)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .aspectRatio(CardRenderer.ASPECT_RATIO)
                .clip(LearnRunTheme.shapes.card)
                .background(zone.skyBrush())
                .testTag(RecordCardTestTags.PREVIEW),
    ) {
        if (photo != null) {
            Image(
                bitmap = photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().testTag(RecordCardTestTags.PHOTO),
            )
        }
        val stage = content.stageNumber
        if (photo == null && stage != null) {
            // 사진이 없으면 그 단계 섬 장면을 배경으로 둔다.
            Box(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(ISLAND_HEIGHT_FRACTION).padding(spacing.xxl),
                contentAlignment = Alignment.Center,
            ) {
                Island(stage = stage, pad = StageNodeState.CURRENT, modifier = Modifier.fillMaxSize())
                StageNode(stage = stage, state = StageNodeState.CURRENT, scale = NODE_SCALE)
            }
        }
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(spacing.lg)
                    .background(colors.surface, LearnRunTheme.shapes.card)
                    .padding(spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.xxs),
        ) {
            content.stageNumber?.let {
                Text(stringResource(R.string.report_card_stage, it), style = typography.title, color = colors.primaryText)
            }
            Text(stringResource(R.string.report_card_elapsed), style = typography.caption, color = colors.textSecondary)
            Text(time.elapsed(content.elapsedMs), style = typography.numberLarge, color = colors.textPrimary)
            content.inRangeRatioPercent?.let {
                Text(stringResource(R.string.report_card_ratio, it), style = typography.label, color = colors.textStrong)
            }
            content.comparisonText?.let {
                Text(it, style = typography.bodySmall, color = colors.textStrong)
            }
        }
    }
}

/**
 * 이 composable이 그리는 내용을 [layer]에 기록하고 화면에도 그린다. 기록한 내용은 [toCardImage]로 꺼낸다.
 * [onRecorded]는 기록할 때마다 불린다. 그리기 단계라 snapshot 상태를 바꾸지 않는다.
 */
fun Modifier.recordInto(
    layer: GraphicsLayer,
    onRecorded: () -> Unit = {},
): Modifier =
    drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
        onRecorded()
    }

/** 기록한 미리보기를 카드 PNG로 바꾼다. */
suspend fun GraphicsLayer.toCardImage(): CardImage = BitmapCardImage(toImageBitmap().asAndroidBitmap())

/**
 * [source]를 1080×1350으로 다시 그려 PNG로 쓴다. 새 Bitmap에 픽셀만 옮기므로 원본 사진의 EXIF·위치 메타데이터가 따라오지 않는다.
 * GraphicsLayer가 하드웨어 Bitmap을 주면 소프트웨어 Bitmap으로 바꿔 그린다.
 */
class BitmapCardImage(
    private val source: Bitmap,
) : CardImage {
    override fun writePng(out: OutputStream) {
        val readable = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        val card = Bitmap.createBitmap(CardRenderer.WIDTH_PX, CardRenderer.HEIGHT_PX, Bitmap.Config.ARGB_8888)
        try {
            Canvas(card).drawBitmap(
                readable,
                null,
                Rect(0, 0, CardRenderer.WIDTH_PX, CardRenderer.HEIGHT_PX),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
            )
            check(card.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) { "카드 PNG를 쓰지 못했다" }
        } finally {
            card.recycle()
            if (readable !== source) readable.recycle()
        }
    }

    private companion object {
        // PNG는 무손실이라 무시되는 값이다.
        const val PNG_QUALITY = 100
    }
}

/**
 * 사진 카드의 사진만 담은 이미지(011 DEC-011-16). [source]를 카드와 같은 1080×1350에 가운데 맞춰 잘라(미리보기의 Crop과 같다)
 * 새 Bitmap에 다시 그리고 WebP로 쓴다. 픽셀만 옮기므로 원본 사진의 EXIF·위치 메타데이터가 따라오지 않는다.
 */
class PhotoOnlyImage(
    private val source: Bitmap,
) : CardPhoto {
    override fun writeWebp(out: OutputStream) {
        val readable = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        val card = Bitmap.createBitmap(CardRenderer.WIDTH_PX, CardRenderer.HEIGHT_PX, Bitmap.Config.ARGB_8888)
        try {
            Canvas(card).drawBitmap(
                readable,
                centerCrop(readable.width, readable.height),
                Rect(0, 0, CardRenderer.WIDTH_PX, CardRenderer.HEIGHT_PX),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
            )
            check(card.compress(webpFormat(), WEBP_QUALITY, out)) { "사진 이미지를 쓰지 못했다" }
        } finally {
            card.recycle()
            if (readable !== source) readable.recycle()
        }
    }

    companion object {
        private const val WEBP_QUALITY = 85

        // API 30 전에는 WEBP 하나뿐이고 quality가 100 미만이면 손실 압축이다.
        @Suppress("DEPRECATION")
        private fun webpFormat(): Bitmap.CompressFormat =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

        /** [width]×[height] 사진에서 카드 비율(4:5)로 가운데를 자른 영역. */
        fun centerCrop(
            width: Int,
            height: Int,
        ): Rect {
            val target = CardRenderer.WIDTH_PX.toFloat() / CardRenderer.HEIGHT_PX
            return if (width.toFloat() / height > target) {
                val w = (height * target).toInt()
                val left = (width - w) / 2
                Rect(left, 0, left + w, height)
            } else {
                val h = (width / target).toInt()
                val top = (height - h) / 2
                Rect(0, top, width, top + h)
            }
        }
    }
}

/** 사진 선택기로 고른 사진을 메모리 Bitmap으로 읽는다. 회전(EXIF orientation)은 적용하고 나머지 메타데이터는 버린다. */
object CardPhotoDecoder {
    // 카드 긴 변의 두 배까지만 읽는다. 큰 원본을 그대로 올리지 않는다.
    private const val MAX_SIDE_PX = CardRenderer.HEIGHT_PX * 2

    suspend fun decode(
        context: Context,
        uri: Uri,
    ): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = max(info.size.width, info.size.height)
                    if (longest > MAX_SIDE_PX) {
                        val scale = MAX_SIDE_PX.toFloat() / longest
                        decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                    }
                }
            }.getOrNull()
        }
}
