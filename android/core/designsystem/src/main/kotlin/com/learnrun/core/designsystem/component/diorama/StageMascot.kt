package com.learnrun.core.designsystem.component.diorama

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.animatorDurationScale
import com.learnrun.core.designsystem.component.contentLoopMillis
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 마스코트 동작. 시트는 정사각형 프레임을 [columns]열로 늘어놓은 한 장이고 [frames]장을 한 주기로 되풀이한다.
 * 프레임마다 캐릭터 크기·위치가 같고 발은 프레임 아래쪽([STAGE_MASCOT_FOOT])에 닿는다.
 */
enum class StageMascotMotion(
    @DrawableRes val sheet: Int,
    val columns: Int,
    val frames: Int,
) {
    /** 오늘 추천 스테이지보다 낮은 스테이지. 24프레임(1초). */
    WALK(R.drawable.mascot_walk, columns = 6, frames = 24),

    /** 오늘 추천 스테이지. 12프레임(0.5초). */
    RUN(R.drawable.mascot_run, columns = 6, frames = 12),

    /** 오늘 추천 스테이지보다 높은 스테이지. 붉은 몸, 휠 레그. 5프레임. */
    HARD_RUN(R.drawable.mascot_hard_run, columns = 5, frames = 5),
    ;

    companion object {
        /** 보고 있는 [stage]를 오늘 추천 스테이지 [recommended]와 견줘 동작을 고른다. */
        fun forStage(
            stage: Int,
            recommended: Int,
        ): StageMascotMotion =
            when {
                stage < recommended -> WALK
                stage == recommended -> RUN
                else -> HARD_RUN
            }
    }
}

/** 프레임 높이에서 발이 닿는 위치(위에서부터 비율). 섬 위에 세울 때 이 점을 땅에 맞춘다. */
const val STAGE_MASCOT_FOOT = 0.93f

private const val MILLIS_PER_SECOND = 1000

/**
 * 홈 섬 위에서 제자리 동작을 되풀이하는 마스코트. [motion] 스프라이트를 `LearnRunTheme.motion.mascotFps`로 넘긴다.
 * 그림은 [modifier] 크기의 정사각형에 맞춰 그린다. 꾸밈 그림이라 접근성 설명은 달지 않는다.
 */
@Composable
fun StageMascot(
    motion: StageMascotMotion,
    modifier: Modifier = Modifier,
) {
    val sheet = ImageBitmap.imageResource(motion.sheet)
    val fps = LearnRunTheme.motion.mascotFps
    // 무한 전환으로 돌려야 테스트가 이 애니메이션을 기다리지 않는다. 값은 그리기 단계에서만 읽는다.
    // 내용 루프라 시스템 애니메이션 배율을 상쇄해 폰 설정과 상관없이 같은 속도로 뛴다. 애니메이션 끄기면 첫 프레임에 멈춘다.
    val cycle = contentLoopMillis(motion.frames * MILLIS_PER_SECOND / fps, animatorDurationScale())
    val position =
        if (cycle == null) {
            remember { mutableFloatStateOf(0f) }
        } else {
            rememberInfiniteTransition(label = "mascot").animateFloat(
                initialValue = 0f,
                targetValue = motion.frames.toFloat(),
                animationSpec = infiniteRepeatable(tween(durationMillis = cycle, easing = LinearEasing)),
                label = "mascotFrame",
            )
        }
    Canvas(modifier) {
        val side = sheet.width / motion.columns
        val f = position.value.toInt().coerceIn(0, motion.frames - 1)
        drawImage(
            image = sheet,
            srcOffset = IntOffset((f % motion.columns) * side, (f / motion.columns) * side),
            srcSize = IntSize(side, side),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = FilterQuality.Medium,
        )
    }
}

@Preview(name = "걷기 · 달리기 · 하드 런", widthDp = 390, heightDp = 160)
@Composable
private fun StageMascotPreview() {
    PreviewScreen {
        Row {
            StageMascotMotion.entries.forEach { StageMascot(it, Modifier.size(120.dp)) }
        }
    }
}
