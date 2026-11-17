package com.learnrun.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.tween as tweenSpec

/** 모션 하나의 길이와 이징. 애니메이션 API에는 [tween]으로 넘긴다. */
@Immutable
data class MotionToken(
    val durationMillis: Int,
    val easing: Easing,
) {
    fun <T> tween(delayMillis: Int = 0): TweenSpec<T> = tweenSpec(durationMillis, delayMillis, easing)
}

// DESIGN.md `모션` 절의 이징. 진입은 빠르게 나왔다가 천천히 멈추고, 퇴장은 천천히 출발해 빠르게 사라진다.
private val EnterEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val ExitEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/** DESIGN.md `모션` 절. 화면과 공용 컴포넌트는 길이·이징·거리를 여기서 꺼내 쓴다. */
@Immutable
data class LearnRunMotion(
    /** 화면 진입, 시트 올라옴. */
    val enter: MotionToken = MotionToken(durationMillis = 350, easing = EnterEasing),
    /** 시트 내려감처럼 사라지는 움직임. */
    val exit: MotionToken = MotionToken(durationMillis = 200, easing = ExitEasing),
    /** 색·글자색 바뀜, 선택 표시. */
    val short: MotionToken = MotionToken(durationMillis = 150, easing = StandardEasing),
    /** 스위치 손잡이, 세그먼트 칸 이동, 진행 막대 채움. */
    val medium: MotionToken = MotionToken(durationMillis = 250, easing = StandardEasing),
    /** 키캡 눌림(lip 줄어듦, 축소). */
    val press: MotionToken = MotionToken(durationMillis = 100, easing = StandardEasing),
    /** 지금 탭을 다시 눌러 목록을 맨 위로 올림. */
    val scrollToTop: MotionToken = MotionToken(durationMillis = 450, easing = StandardEasing),
    val pressScale: Float = 0.97f,
    val enterOffset: Dp = 24.dp,
    val staggerMillis: Int = 60,
    val floatAmplitude: Dp = 4.dp,
    val floatPeriodMillis: Int = 3600,
    val pulsePeriodMillis: Int = 1600,
    val pulseSpread: Dp = 10.dp,
    val pulseWidth: Dp = 3.dp,
    /** 홈 섬을 끌어 한 단계 넘기는 데 필요한 거리. */
    val stageSwipeDistance: Dp = 150.dp,
    /** 손을 뗄 때 속도로 더 나아갈 거리를 내다보는 시간. */
    val stageFlingMillis: Int = 160,
    /** 한 번 튕겨 넘어갈 수 있는 최대 단계 수. */
    val stageFlingMax: Int = 3,
    /** 1단계 앞·마지막 단계 뒤로 끌 때 따라오는 비율(고무줄 저항). */
    val stageEdgeResistance: Float = 0.3f,
    /** 단계에 맞춰 멈추는 스프링. 살짝 넘쳤다 돌아온다. */
    val stageSnapDamping: Float = 0.82f,
    val stageSnapStiffness: Float = 300f,
    /** 1단계·마지막 단계로 멈출 때의 감쇠비. 넘치면 범위 밖에서 다음 단계 쪽으로 튀므로 넘치지 않게 멈춘다. */
    val stageEdgeDamping: Float = 1f,
    /** 섬 이름표·깃발·추천 알약이 떠오를 때 올라오는 거리와 시작 배율. */
    val labelEnterOffset: Dp = 8.dp,
    val labelEnterScale: Float = 0.9f,
    /** 홈 섬 위 마스코트 스프라이트를 넘기는 속도(초당 프레임). 걷기·달리기·하드 런 모두 같다. */
    val mascotFps: Int = 24,
    /** 토스트(LearnRunToastHost)가 떠 있다가 저절로 사라지기까지의 시간. */
    val toastMillis: Int = 2400,
)

internal val LocalLearnRunMotion = staticCompositionLocalOf { LearnRunMotion() }
