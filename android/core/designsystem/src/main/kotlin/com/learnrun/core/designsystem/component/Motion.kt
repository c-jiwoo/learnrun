package com.learnrun.core.designsystem.component

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

// DESIGN.md `모션`. 화면은 여기 helper와 LearnRunTheme.motion 토큰으로 움직임을 넣는다.
// 미리보기(LocalInspectionMode)에서는 정지 화면이 비지 않게 끝 상태로 그린다.

/**
 * 처음 그려질 때 [LearnRunTheme.motion]의 `enterOffset`만큼 아래에서 올라오며 페이드한다(0.35초).
 * composition에서 빠졌다가 다시 들어오면(지연 목록 스크롤 등) 다시 올라온다.
 */
fun Modifier.enterUp(delayMillis: Int = 0): Modifier =
    composed {
        val motion = LearnRunTheme.motion
        val inspection = LocalInspectionMode.current
        val progress = remember { Animatable(if (inspection) 1f else 0f) }
        LaunchedEffect(progress) { progress.animateTo(1f, motion.enter.tween(delayMillis)) }
        graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * motion.enterOffset.toPx()
            // 투명도를 그리는 동작마다 곱한다. 오프스크린 버퍼를 쓰면 칸 밖으로 나간 그림자(키캡·카드)가 잘렸다가
            // 다 올라온 순간 튀어나오므로, 그림자도 카드와 같은 투명도로 함께 나타나게 한다.
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    }

/**
 * 자식을 위에서부터 쌓고 순서대로 [Modifier.enterUp]처럼 올라오게 한다. 자식 하나당 `staggerMillis`씩 늦게 시작한다.
 * Column과 달리 자식에 `weight`·`align`을 쓸 수 없다. 자식 높이는 제한 없이 재고, 남는 공간은 [verticalArrangement]로 나눈다.
 */
@Composable
fun StaggeredColumn(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    delayMillis: Int = 0,
    content: @Composable () -> Unit,
) {
    val motion = LearnRunTheme.motion
    val inspection = LocalInspectionMode.current
    // 시작 뒤 지난 시간(ms). 자식마다 자기 지연만큼 빼서 진행도를 구한다.
    val elapsed = remember { Animatable(if (inspection) Float.MAX_VALUE else 0f) }
    val childCount = remember { mutableIntStateOf(0) }
    if (!inspection) {
        LaunchedEffect(elapsed) {
            val count = snapshotFlow { childCount.intValue }.first { it > 0 }
            val total = delayMillis + motion.staggerMillis * (count - 1) + motion.enter.durationMillis
            elapsed.animateTo(total.toFloat(), tween(durationMillis = total, easing = LinearEasing))
            // 다 올라온 뒤 새로 생긴 자식은 바로 보인다.
            elapsed.snapTo(Float.MAX_VALUE)
        }
    }
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        // 측정 결과는 시작 효과만 읽어 레이아웃을 다시 부르지 않는다.
        childCount.intValue = measurables.size
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(childConstraints) }
        val spacing = verticalArrangement.spacing.roundToPx()
        val contentHeight = placeables.sumOf { it.height } + spacing * (placeables.size - 1).coerceAtLeast(0)
        val width = (placeables.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = contentHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
        val positions = IntArray(placeables.size)
        with(verticalArrangement) { arrange(height, IntArray(placeables.size) { placeables[it].height }, positions) }
        val offset = motion.enterOffset.toPx()
        layout(width, height) {
            placeables.forEachIndexed { index, placeable ->
                val x = horizontalAlignment.align(placeable.width, width, layoutDirection)
                placeable.placeRelativeWithLayer(x, positions[index]) {
                    val start = delayMillis + motion.staggerMillis * index
                    val linear = ((elapsed.value - start) / motion.enter.durationMillis).coerceIn(0f, 1f)
                    val fraction = motion.enter.easing.transform(linear)
                    alpha = fraction
                    translationY = (1f - fraction) * offset
                    // enterUp과 같이 칸 밖 그림자가 잘리지 않게 오프스크린 버퍼 없이 투명도를 곱한다.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
            }
        }
    }
}

/**
 * 지연 목록(LazyColumn) 항목을 [StaggeredColumn]처럼 차례로 올라오게 하는 시계. [rememberStaggeredEntrance]로 화면에서 하나 만들고
 * 항목마다 [staggeredEnter]에 순서를 넘긴다. 항목별 [enterUp]과 달리 시계가 화면에 있어,
 * 스크롤로 화면 밖에 나갔다 돌아온 항목은 다시 올라오지 않고 끝난 모습으로 보인다(019 QA-11).
 */
@Stable
class StaggeredEntrance internal constructor(
    internal val delayMillis: Int,
    played: Boolean,
    private val staggerMillis: Int = 0,
    private val enterMillis: Int = 0,
) {
    // 시작 뒤 지난 시간(ms). 다 올라왔으면 MAX_VALUE다.
    internal val elapsed = Animatable(if (played) Float.MAX_VALUE else 0f)

    // 지금까지 그려진 항목 중 가장 뒤 순서. 시계를 얼마나 돌릴지 정한다. 다시 그릴 필요가 없어 상태로 두지 않는다.
    internal var lastIndex = 0
        private set

    internal fun register(index: Int) {
        if (index > lastIndex) lastIndex = index
    }

    internal val done: Boolean get() = elapsed.value == Float.MAX_VALUE

    /** 전체 진행도. 막 시작했으면 0, 마지막 항목까지 다 올라왔으면 1이다. */
    val progress: Float
        get() {
            if (done) return 1f
            val total = delayMillis + staggerMillis * lastIndex + enterMillis
            return if (total <= 0) 1f else (elapsed.value / total).coerceIn(0f, 1f)
        }
}

/**
 * 탭 첫 화면을 하단 탭으로 새로 열 때마다 바뀌는 값. [rememberStaggeredEntrance]가 이 값이 바뀌면 다시 재생한다.
 * 홈은 탭을 오가도 back stack의 같은 화면 기록이 남아, 저장된 '이미 재생함'이 남아 다시 올라오지 않았다(S15P31E104-644).
 * 하위 화면에서 뒤로 돌아올 때는 값이 그대로라 끝난 모습이다. 탭 첫 화면 밖에서는 기본값(0) 그대로다.
 */
val LocalTabEntranceKey = compositionLocalOf { 0 }

/**
 * [StaggeredEntrance]를 만들고 시계를 돌린다. 같은 화면 기록(back stack entry)에서는 한 번만 재생해,
 * 하위 화면에서 뒤로 돌아오면 끝난 모습이다. 탭을 옮겨 새로 열면([LocalTabEntranceKey]가 바뀌면) 다시 재생한다.
 * 미리보기는 끝 상태로 그리고, 시스템 애니메이션을 끄면 Compose 기본 동작대로 바로 끝난다.
 */
@Composable
fun rememberStaggeredEntrance(delayMillis: Int = 0): StaggeredEntrance {
    val motion = LearnRunTheme.motion
    val inspection = LocalInspectionMode.current
    val replay = LocalTabEntranceKey.current
    // 재생을 마친 탭 열기 값. 저장된 값은 key와 상관없이 되살아나므로 '재생함' 대신 어느 열기에서 재생했는지를 저장한다.
    var playedFor by rememberSaveable { mutableStateOf(if (inspection) replay else null) }
    val entrance =
        remember(replay) { StaggeredEntrance(delayMillis, playedFor == replay, motion.staggerMillis, motion.enter.durationMillis) }
    if (!entrance.done) {
        LaunchedEffect(entrance) {
            // 첫 프레임에 보이는 항목이 순서를 알린 뒤 시작한다.
            withFrameNanos { }
            // 도는 사이 더 뒤 항목이 그려지면 그 항목까지 이어서 돌린다.
            while (true) {
                val total = (entrance.delayMillis + motion.staggerMillis * entrance.lastIndex + motion.enter.durationMillis).toFloat()
                if (entrance.elapsed.value >= total) break
                val remaining = (total - entrance.elapsed.value).toInt().coerceAtLeast(1)
                entrance.elapsed.animateTo(total, tween(durationMillis = remaining, easing = LinearEasing))
            }
            // 다 올라온 뒤 새로 그려지는 항목은 바로 보인다.
            entrance.elapsed.snapTo(Float.MAX_VALUE)
            playedFor = replay
        }
    }
    return entrance
}

/**
 * [entrance] 시계에 맞춰 [index]번째로 올라온다. 순서가 같은 항목(한 카드를 나눈 조각 등)은 함께 올라온다.
 * 기본은 칸 밖 그림자가 잘리지 않게 그리는 동작마다 투명도를 곱한다. 홈 섬 그림처럼 겹친 그림이 많아 서로 비쳐 보이면 안 되면
 * [compositingStrategy]에 [CompositingStrategy.Auto]를 넘겨 한 장으로 흐린다. 이때 칸 밖에 그린 부분은 올라오는 동안 잘린다.
 */
fun Modifier.staggeredEnter(
    entrance: StaggeredEntrance,
    index: Int,
    compositingStrategy: CompositingStrategy = CompositingStrategy.ModulateAlpha,
): Modifier =
    composed {
        val motion = LearnRunTheme.motion
        entrance.register(index)
        graphicsLayer {
            val start = entrance.delayMillis + motion.staggerMillis * index
            val linear = ((entrance.elapsed.value - start) / motion.enter.durationMillis).coerceIn(0f, 1f)
            val fraction = motion.enter.easing.transform(linear)
            alpha = fraction
            translationY = (1f - fraction) * motion.enterOffset.toPx()
            // 기본은 enterUp과 같이 칸 밖 그림자가 잘리지 않게 오프스크린 버퍼 없이 투명도를 곱한다.
            this.compositingStrategy = compositingStrategy
        }
    }

/**
 * 섬처럼 떠 있는 그림을 위아래로 천천히 움직인다. 값을 넘기지 않으면 `floatAmplitude`·`floatPeriodMillis`를 쓴다.
 * 레이아웃 위치는 그대로 두고 그리기만 옮긴다.
 */
fun Modifier.floating(
    amplitude: Dp? = null,
    periodMillis: Int? = null,
): Modifier =
    composed {
        val motion = LearnRunTheme.motion
        if (LocalInspectionMode.current) return@composed Modifier
        val distance = amplitude ?: motion.floatAmplitude
        val period = periodMillis ?: motion.floatPeriodMillis
        // 제자리(0)에서 출발해 위아래로 오간다. 사인 곡선이라 끝에서 저절로 느려진다.
        val turn by rememberInfiniteTransition(label = "floating").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Restart),
            label = "floatingPhase",
        )
        graphicsLayer { translationY = sin(turn * 2f * PI.toFloat()) * distance.toPx() }
    }

/**
 * 둥근 요소 둘레에서 링이 퍼지며 사라지기를 반복한다(현재 단계 노드). 링은 요소 테두리에서 [inset]만큼 바깥에서 시작해
 * `pulseSpread`만큼 퍼진다. 레이아웃 크기 밖으로 그려지고, 이 modifier 뒤에 오는 그림보다 아래에 깔린다.
 */
fun Modifier.pulseRing(
    color: Color,
    inset: Dp = 0.dp,
    width: Dp? = null,
): Modifier =
    composed {
        val motion = LearnRunTheme.motion
        if (LocalInspectionMode.current) return@composed Modifier
        val stroke = width ?: motion.pulseWidth
        val progress by rememberInfiniteTransition(label = "pulseRing").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(motion.pulsePeriodMillis, easing = motion.enter.easing), RepeatMode.Restart),
            label = "pulseRingProgress",
        )
        // 링은 매 프레임 다시 그린다. 자기 layer를 둬서 바깥 layer(홈의 섬 그림 등)를 프레임마다 다시 기록하지 않게 한다.
        graphicsLayer().drawBehind {
            val strokePx = stroke.toPx()
            val radius = size.minDimension / 2 + inset.toPx() + motion.pulseSpread.toPx() * progress - strokePx / 2
            drawCircle(color, radius, alpha = 1f - progress, style = Stroke(strokePx))
        }
    }

/**
 * 진행 값(0~1)을 부드럽게 따라간다. 처음에는 [initial]에서 [target]까지 채우고, 이후 [target]이 바뀌면 거기까지 이어서 움직인다.
 * 처음부터 채우는 움직임이 필요 없으면 [initial]에 [target]을 넘긴다.
 */
@Composable
fun animatedProgress(
    target: Float,
    initial: Float = 0f,
): State<Float> {
    val motion = LearnRunTheme.motion
    val inspection = LocalInspectionMode.current
    val clamped = target.coerceIn(0f, 1f)
    val progress = remember { Animatable(if (inspection) clamped else initial.coerceIn(0f, 1f)) }
    LaunchedEffect(clamped) { progress.animateTo(clamped, motion.medium.tween()) }
    return progress.asState()
}

/**
 * 시스템 "애니메이터 길이 배율"(개발자 옵션·접근성의 애니메이션 배율). Compose 애니메이션은 이 값을 길이에 곱한다.
 * 마스코트·지형 연출처럼 화면 전환이 아닌 내용 루프는 [contentLoopMillis]로 이 값을 상쇄해 실제 시간 속도로 돌린다.
 * 설정이 바뀌면 다시 읽는다. 미리보기는 1이다.
 */
@Composable
fun animatorDurationScale(): Float {
    if (LocalInspectionMode.current) return 1f
    val resolver = LocalContext.current.contentResolver
    val scale = remember { mutableFloatStateOf(readAnimatorDurationScale(resolver)) }
    DisposableEffect(resolver) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    scale.floatValue = readAnimatorDurationScale(resolver)
                }
            }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return scale.floatValue
}

private fun readAnimatorDurationScale(resolver: ContentResolver): Float =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/**
 * 실제 [realMillis] 동안 한 바퀴 돌게 시스템 배율 [durationScale]을 상쇄한 tween 길이. 배율이 0(애니메이션 끄기)이면 null이고,
 * 쓰는 쪽은 루프를 돌리지 않고 멈춘 그림을 그린다(움직임 줄이기 존중).
 */
fun contentLoopMillis(
    realMillis: Int,
    durationScale: Float,
): Int? = if (durationScale <= 0f) null else (realMillis / durationScale).roundToInt().coerceAtLeast(1)

@Preview(name = "enterUp")
@Composable
private fun EnterUpPreview() {
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth().enterUp()) {
            Text("아래에서 올라와요", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        }
    }
}

@Preview(name = "StaggeredColumn")
@Composable
private fun StaggeredColumnPreview() {
    PreviewScreen {
        StaggeredColumn(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            listOf("첫째", "둘째", "셋째").forEach {
                LearnRunTag(text = it)
            }
        }
    }
}

@Preview(name = "staggeredEnter")
@Composable
private fun StaggeredEnterPreview() {
    PreviewScreen {
        val entrance = rememberStaggeredEntrance()
        LazyColumn(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            itemsIndexed(listOf("첫째", "둘째", "셋째")) { index, text ->
                LearnRunCard(Modifier.fillMaxWidth().staggeredEnter(entrance, index)) {
                    Text(text, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
                }
            }
        }
    }
}

@Preview(name = "floating")
@Composable
private fun FloatingPreview() {
    PreviewScreen {
        Box(
            Modifier
                .floating()
                .size(LearnRunTheme.sizes.squareKey)
                .clip(LearnRunTheme.shapes.squareKey)
                .background(LearnRunTheme.colors.primary.brush()),
        )
    }
}

@Preview(name = "pulseRing")
@Composable
private fun PulseRingPreview() {
    PreviewScreen {
        Box(Modifier.padding(LearnRunTheme.spacing.xl)) {
            Box(
                Modifier
                    .pulseRing(LearnRunTheme.colors.primary.mid, inset = LearnRunTheme.spacing.sm)
                    .size(LearnRunTheme.sizes.squareKey)
                    .clip(LearnRunTheme.shapes.circle)
                    .background(LearnRunTheme.colors.primary.brush()),
            )
        }
    }
}

@Preview(name = "animatedProgress")
@Composable
private fun AnimatedProgressPreview() {
    PreviewScreen {
        val progress by animatedProgress(target = 0.6f)
        Row(
            Modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.progressBar)
                .clip(LearnRunTheme.shapes.pill)
                .background(LearnRunTheme.colors.glass),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .height(LearnRunTheme.sizes.progressBar)
                    .clip(LearnRunTheme.shapes.pill)
                    .background(LearnRunTheme.colors.primary.brush()),
            )
        }
    }
}
