package com.learnrun.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.delay

/**
 * 토스트에 띄울 문구. [show]로 띄우면 `motion.toastMillis` 뒤에 저절로 사라지고, 떠 있는 중에 다시 [show]하면 시간을 처음부터 다시 잰다.
 * 화면에서 [rememberLearnRunToastState]로 하나 만들어 [LearnRunToastHost]에 넘긴다.
 */
@Stable
class LearnRunToastState {
    /** 지금 떠 있는 문구. 없으면 null이다. */
    var message: String? by mutableStateOf(null)
        private set

    // 사라지는 동안에도 마지막 문구를 그대로 그리려고 따로 들고 있는다.
    internal var lastMessage: String by mutableStateOf("")
        private set

    // 같은 문구를 다시 띄워도 타이머가 다시 돌게 띄울 때마다 올린다.
    internal var showCount: Int by mutableIntStateOf(0)
        private set

    fun show(message: String) {
        this.message = message
        lastMessage = message
        showCount++
    }

    fun dismiss() {
        message = null
    }
}

@Composable
fun rememberLearnRunToastState(): LearnRunToastState = remember { LearnRunToastState() }

/**
 * 화면 아래 가운데에 잠깐 떴다 사라지는 짧은 안내. 어두운 둥근 면에 흰 글자를 가운데 맞춰 쓴다.
 * 화면 크기를 채우지 않으니 쓰는 쪽이 화면 전체 `Box` 안에 두고 `Modifier.align(Alignment.BottomCenter)`와 아래 여백을 넘긴다.
 * 문구가 바뀌면 접근성 서비스가 읽어 준다.
 */
@Composable
fun LearnRunToastHost(
    state: LearnRunToastState,
    modifier: Modifier = Modifier,
) {
    val motion = LearnRunTheme.motion
    LaunchedEffect(state, state.showCount) {
        if (state.message != null) {
            delay(motion.toastMillis.toLong())
            state.dismiss()
        }
    }
    AnimatedVisibility(
        visible = state.message != null,
        modifier = modifier,
        enter = fadeIn(motion.short.tween()),
        exit = fadeOut(motion.exit.tween()),
    ) {
        ToastBubble(state.lastMessage)
    }
}

@Composable
private fun ToastBubble(message: String) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.iconTile
    val shadow = LearnRunTheme.elevation.option
    Text(
        text = message,
        style = LearnRunTheme.typography.label,
        color = colors.onAccent,
        textAlign = TextAlign.Center,
        modifier =
            Modifier
                .padding(horizontal = spacing.lg)
                .dropShadow(
                    shape = shape,
                    shadow = Shadow(radius = shadow.shadowBlur, color = shadow.shadowColor, offset = DpOffset(0.dp, shadow.shadowOffsetY)),
                ).clip(shape)
                .background(colors.inverseSurface)
                .padding(horizontal = spacing.lg, vertical = spacing.md)
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Preview(name = "토스트 · 짧은 문구", heightDp = 200)
@Composable
private fun LearnRunToastShortPreview() {
    PreviewScreen {
        val state = remember { LearnRunToastState().apply { show("프로필 사진을 바꿨어요") } }
        Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview / 2)) {
            LearnRunToastHost(state, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Preview(name = "토스트 · 두 줄로 넘치는 문구", widthDp = 320, heightDp = 220)
@Composable
private fun LearnRunToastLongPreview() {
    PreviewScreen {
        val state = remember { LearnRunToastState().apply { show("사진을 올리지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.") } }
        Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview / 2)) {
            LearnRunToastHost(state, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Preview(name = "토스트 · 숨김", heightDp = 200)
@Composable
private fun LearnRunToastHiddenPreview() {
    PreviewScreen {
        Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview / 2)) {
            LearnRunToastHost(rememberLearnRunToastState(), Modifier.align(Alignment.BottomCenter))
        }
    }
}
