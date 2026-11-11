package com.learnrun.core.designsystem.component.diorama

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.animatorDurationScale

// 그림은 원본 띠에서 휴대폰에 보이는 가운데 절반만 남긴 2:1이다. 높이를 맞추고 가운데를 보여 주므로 좁은 화면에서는 양옆이 잘리고,
// 그림보다 넓은 화면에서는 너비에 맞춰 키워 양끝이 비지 않게 한다.
private const val CROWD_ASPECT = 2f

/**
 * 로그인 첫 화면의 러너 무리. 러너 한 명이 지나가면 무리가 쫓아오고 기록판을 든 코치들이 뒤따르는 13초짜리 그림을 되풀이한다.
 * 홀수 번째는 왼쪽에서 오른쪽으로, 짝수 번째는 좌우를 뒤집어 오른쪽에서 왼쪽으로 달린다.
 * 그림 높이를 [modifier] 높이에 맞추고 가운데를 보여 준다. 배경이 투명해 바탕색 위에 그대로 올린다.
 * 화면에 보이지 않는 동안(앱이 뒤로 가거나 가려졌을 때)은 재생을 멈추고, 다시 보이면 처음부터 튼다.
 * 미리보기와 시스템 애니메이션을 끈 기기에서는 무리가 가운데에 있는 정지 그림을 보여 준다.
 * [contentDescription]이 null이면 장식으로 보고 접근성 트리에서 뺀다.
 */
@Composable
fun RunnerCrowd(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val semantics =
        if (contentDescription == null) {
            Modifier.clearAndSetSemantics { }
        } else {
            Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
        }
    // 내용 루프라 시스템 애니메이션 배율과 상관없이 실제 시간으로 돈다. 애니메이션 끄기(배율 0)면 멈춘 그림을 보여 준다.
    val still = LocalInspectionMode.current || animatorDurationScale() <= 0f
    if (still) {
        Image(
            painter = painterResource(R.drawable.runner_crowd_still),
            contentDescription = null,
            modifier = modifier.clipToBounds().then(semantics),
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
        )
    } else {
        AndroidView(
            factory = { RunnerCrowdView(it) },
            modifier = modifier.clipToBounds().then(semantics),
        )
    }
}

/** 재생 횟수 [play](1부터)가 짝수면 좌우를 뒤집는다. */
internal fun crowdFlipped(play: Int): Boolean = play % 2 == 0

/** 애니메이션 WebP를 한 번씩 재생하고, 끝날 때마다 방향을 바꿔 다시 튼다. 화면에 보이지 않으면 멈춘다. */
@SuppressLint("ViewConstructor")
private class RunnerCrowdView(
    context: Context,
) : View(context) {
    private var play = 1

    // 화면에 보여 재생해야 하는 동안 true. 멈출 때도 끝났다는 알림이 오므로 이 값으로 다음 재생과 구분한다.
    private var playing = false
    private val crowd: AnimatedImageDrawable? =
        runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, R.drawable.runner_crowd)) as? AnimatedImageDrawable
        }.getOrNull()?.also { drawable ->
            drawable.repeatCount = 0
            drawable.callback = this
            drawable.registerAnimationCallback(
                object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(ended: Drawable?) {
                        if (!playing) return
                        play += 1
                        // 끝났다는 알림 안에서 바로 다시 틀면 무시되는 기기가 있어 다음 프레임으로 넘긴다.
                        post { if (playing) drawable.start() }
                    }
                },
            )
        }

    override fun verifyDrawable(who: Drawable): Boolean = who === crowd || super.verifyDrawable(who)

    // 창에 붙고 떨어질 때, 앱이 뒤로 가거나 화면이 가려질 때 모두 여기로 온다.
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible == playing) return
        playing = isVisible
        if (isVisible) crowd?.start() else crowd?.stop()
    }

    override fun onDetachedFromWindow() {
        playing = false
        crowd?.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val drawable = crowd ?: return
        // 높이를 맞추되 그림보다 넓은 화면에서는 너비에 맞춘다(가운데 맞춰 자르기).
        val stripHeight = maxOf(height, (width / CROWD_ASPECT).toInt())
        val stripWidth = (stripHeight * CROWD_ASPECT).toInt()
        val left = (width - stripWidth) / 2
        val top = (height - stripHeight) / 2
        canvas.save()
        canvas.clipRect(0, 0, width, height)
        if (crowdFlipped(play)) canvas.scale(-1f, 1f, width / 2f, 0f)
        drawable.setBounds(left, top, left + stripWidth, top + stripHeight)
        drawable.draw(canvas)
        canvas.restore()
    }
}

@Preview(name = "러너 무리 · 정지 그림", widthDp = 390, heightDp = 280)
@Composable
private fun RunnerCrowdPreview() {
    PreviewScreen { RunnerCrowd(Modifier.fillMaxWidth().height(280.dp)) }
}
