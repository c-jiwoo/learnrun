package com.learnrun.feature.records.distance

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.ShapedPressIndication
import com.learnrun.core.designsystem.component.animatorDurationScale
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.ComparisonCategory
import com.learnrun.core.domain.records.ComparisonPhraseFormatter
import com.learnrun.core.domain.records.ComparisonTarget
import com.learnrun.core.domain.records.ComparisonTargetCatalog
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.distance.scene.DistanceScene
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout
import com.learnrun.feature.records.distance.scene.DistanceScenePlaceholder
import com.learnrun.feature.records.distance.scene.DistanceSceneState
import com.learnrun.feature.records.distance.scene.GoalKind
import com.learnrun.feature.records.distance.scene.SceneTargets
import com.learnrun.feature.records.distance.scene.SceneTexts
import com.learnrun.feature.records.distance.scene.totalKmText
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.withSmallUnit
import kotlinx.coroutines.awaitCancellation
import com.learnrun.core.domain.records.CumulativeDistanceCard as DistanceCard

@Composable
fun CumulativeDistanceLifecycle(viewModel: CumulativeDistanceViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lastShown = rememberLastShownDistanceStore()
    LaunchedEffect(viewModel, lifecycle) {
        viewModel.attachLastShownStore(lastShown)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.onEnter()
            try {
                awaitCancellation()
            } finally {
                viewModel.onExit()
            }
        }
    }
}

/**
 * 누적 거리 카드. 큰 총 거리와 비교 문구 한 줄, 비교 대상 18개를 섬 다섯 개와 우주에 놓은 가로 장면을 둔다.
 * 마스코트가 누적 거리만큼 길 위를 달리고, 문구와 장면은 늘 같은 대상을 가리킨다. 문구 영역을 누르면 내 위치로 돌아오거나
 * 내 위치 근처 대상 문구로 바뀐다(FR-018, [onRotate]로도 알린다). 누적이 0이면 비교 대신 첫 러닝 안내를 둔다.
 */
@Composable
fun CumulativeDistanceCard(
    state: CumulativeDistanceState,
    onRotate: () -> Unit,
    onRetry: () -> Unit,
) {
    val card = state.card
    LearnRunCard(
        Modifier.fillMaxWidth().testTag("records_cumulative_distance"),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        when {
            state.failed -> {
                RecordsCardTitle(stringResource(R.string.distance_title))
                RecordsMessage(stringResource(R.string.distance_failed))
                LearnRunTextButton(stringResource(R.string.distance_retry), onRetry)
            }

            card == null -> {
                RecordsCardTitle(stringResource(R.string.distance_title))
                RecordsMessage(stringResource(R.string.distance_loading))
                DistanceScenePlaceholder(Modifier.padding(top = LearnRunTheme.spacing.sm))
            }

            else -> {
                DistanceContent(
                    card.totalMeters,
                    state.runFromMeters,
                    card.emptyGuide,
                    entered = state.entryPlayed,
                    canEnter = !state.stale,
                    onRotate = onRotate,
                    onShown = state.onShown,
                    onEntryStart = state.onEntryStart,
                )
            }
        }
    }
}

private val SceneLayout by lazy { DistanceSceneLayout() }

@Composable
private fun DistanceContent(
    total: Double,
    runFrom: Double?,
    empty: Boolean,
    entered: Boolean,
    canEnter: Boolean,
    onRotate: () -> Unit,
    onShown: () -> Unit,
    onEntryStart: () -> Unit,
) {
    // 움직임 줄이기(애니메이션 끄기)와 미리보기는 연출 없이 끝 상태를 바로 보여 준다.
    val reduced = LocalInspectionMode.current || animatorDurationScale() <= 0f
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    // 장면을 옆으로 옮겨 둔 위치. 목록 항목의 rememberSaveable이라 카드가 스크롤로 나갔다 돌아와도 남는다.
    var keptScroll by rememberSaveable(total) { mutableStateOf<Float?>(null) }
    val scene =
        // 목록(LazyColumn)에서 스크롤로 나갔다 돌아오면 다시 만들어진다. 이번 방문에 이미 등장했으면 끝난 모습으로,
        // 옮겨 둔 위치에서 시작한다. 탭을 떠났다 오면(새 방문) 등장 연출과 함께 내 위치에서 시작한다.
        remember(total) {
            DistanceSceneState(
                SceneLayout,
                total,
                runFrom,
                reduced,
                scope,
                density,
                ::phraseText,
                entered = entered,
                restoredScroll = keptScroll,
            )
        }
    LaunchedEffect(scene) {
        // 새 방문이면 지난 방문에 옮겨 둔 위치는 버린다. 되살리기는 이번 방문에 이미 등장한 장면만 쓴다.
        if (!entered) keptScroll = null
        // 등장 연출 중 위치(달려오기·달려 들어오기 중간)는 사용자가 옮긴 곳이 아니라서 연출이 끝난 뒤부터 남긴다.
        snapshotFlow { (scene.viewportPx > 0 && scene.entryDone) to scene.sceneScroll }.collect { (settled, position) ->
            if (settled) keptScroll = position
        }
    }
    // 탭에 다시 들어온 첫 프레임에는 ViewModel이 아직 이번 방문 콜백을 붙이기 전일 수 있어, 콜백이 바뀌면 다시 알린다(중복은 ViewModel이 거른다).
    // 이번 방문 조회가 오기 전(남겨 둔 카드)에는 연출을 시작하지 않으므로 알리지도 않는다.
    LaunchedEffect(scene, onEntryStart, canEnter) { if (canEnter) onEntryStart() }
    val spacing = LearnRunTheme.spacing
    // 눌림 물결은 문구 영역 네모가 아니라 둥근 칸 안에만 그린다. 제목 글자가 모서리에 붙어 있어 겹 칸만 자른다(S15P31E104-670).
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .testTag("records_cumulative_distance_tap")
            .clickable(interaction, indication = null, enabled = !empty, onClickLabel = stringResource(R.string.distance_tap_label)) {
                scene.onCardTap()
                onRotate()
            },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            RecordsCardTitle(stringResource(R.string.distance_title))
            if (empty) {
                RecordsMessage(stringResource(R.string.distance_empty_guide))
            } else {
                Text(
                    withSmallUnit(
                        stringResource(R.string.distance_total_unit, totalKmText(scene.displayMeters)),
                        LearnRunTheme.typography.title,
                    ),
                    style = LearnRunTheme.typography.numberLarge,
                    color = LearnRunTheme.colors.textPrimary,
                )
                PhraseReel(scene)
            }
        }
        if (!empty) ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
    }
    DistanceScene(scene, sceneTexts(), reduced, Modifier.padding(top = spacing.sm), onShown, canEnter)
}

/** 카탈로그 이름으로 비교 문구를 만든다. 카탈로그에 아직 없는 키면 장면 표의 이름과 단위를 쓴다. */
private fun phraseText(
    meters: Double,
    key: String,
): String {
    val target =
        ComparisonTargetCatalog.find(key)
            ?: SceneTargets.first { it.key == key }.let {
                ComparisonTarget(
                    it.key,
                    it.fallbackName,
                    it.meters,
                    it.unit,
                    ComparisonCategory.ROUTE,
                )
            }
    return ComparisonPhraseFormatter.format(meters, target).displayValue
}

/** 문구 슬롯 한 줄 높이 칸. 굴러가는 동안 지나가는 줄은 흐리게, 멈춘 줄은 살짝 커졌다 돌아온다. */
@Composable
private fun PhraseReel(scene: DistanceSceneState) {
    val style = LearnRunTheme.typography.title
    val colors = LearnRunTheme.colors
    val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
    val lines = scene.reelLines
    Box(
        Modifier
            .fillMaxWidth()
            .height(lineHeight)
            .clipToBounds(),
    ) {
        // 줄 묶음은 한 줄 칸보다 길다. 칸 높이에 눌리지 않게 위에 붙여 펼치고 칸 밖은 잘라 낸다.
        Column(
            Modifier
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .graphicsLayer { translationY = -scene.reelOffset.value * lineHeight.toPx() },
        ) {
            lines.forEachIndexed { i, line ->
                val last = i == lines.lastIndex
                val dim = scene.reelSpinning && !last
                Text(
                    highlightNumber(line, dim),
                    style = style,
                    color = if (dim) colors.textDisabled else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .height(lineHeight)
                            .graphicsLayer {
                                if (last && !scene.reelSpinning) {
                                    scaleX = scene.reelLand.value
                                    scaleY = scene.reelLand.value
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                            },
                )
            }
        }
    }
}

/** 비교 문구 안 숫자를 강조 색으로 칠한다. 굴러가며 지나가는 줄은 칠하지 않는다. 글자는 바꾸지 않는다. */
@Composable
private fun highlightNumber(
    text: String,
    dim: Boolean,
): AnnotatedString {
    val accent = LearnRunTheme.colors.primaryText
    return buildAnnotatedString {
        append(text)
        if (!dim) {
            Regex("""[0-9][0-9.,]*[^ ]*""").find(text)?.let { addStyle(SpanStyle(color = accent), it.range.first, it.range.last + 1) }
        }
    }
}

@Composable
private fun sceneTexts(): SceneTexts {
    val labels = SceneTargets.associate { it.key to stringResource(targetLabel(it.key)) }
    val km = stringResource(R.string.distance_label_km)
    val next = stringResource(R.string.distance_label_next)
    val move = stringResource(R.string.distance_label_move)
    val goalNext = stringResource(R.string.distance_goal_next)
    val goalLeft = stringResource(R.string.distance_goal_left)
    val goalOver = stringResource(R.string.distance_goal_over)
    val allPassed = stringResource(R.string.distance_goal_all_passed)
    val home = stringResource(R.string.distance_goal_home)
    return remember(labels, km, next, move, goalNext, goalLeft, goalOver, allPassed, home) {
        SceneTexts(
            labelOf = { labels[it] ?: it },
            labelKm = { km.format(it) },
            labelNext = { next.format(it) },
            labelMove = { move.format(it) },
            goalText = { goal ->
                when (goal?.kind) {
                    null -> allPassed
                    GoalKind.NEXT -> goalNext.format(goal.km)
                    GoalKind.LEFT -> goalLeft.format(goal.km)
                    GoalKind.OVER -> goalOver.format(goal.km)
                }
            },
            goalHome = home,
        )
    }
}

@StringRes
private fun targetLabel(key: String): Int =
    when (key) {
        "EIFFEL_TOWER" -> R.string.distance_target_eiffel_tower
        "HALLASAN" -> R.string.distance_target_hallasan
        "EVEREST" -> R.string.distance_target_everest
        "MARIANA_TRENCH" -> R.string.distance_target_mariana_trench
        "PANAMA_CANAL" -> R.string.distance_target_panama_canal
        "LONGEST_BRIDGE" -> R.string.distance_target_longest_bridge
        "JEJU_OLLE" -> R.string.distance_target_jeju_olle
        "CAMINO_DE_SANTIAGO" -> R.string.distance_target_camino_de_santiago
        "SAHARA_CROSSING" -> R.string.distance_target_sahara_crossing
        "USA_CROSSING" -> R.string.distance_target_usa_crossing
        "KOREA_COASTLINE" -> R.string.distance_target_korea_coastline
        "EARTH_CORE" -> R.string.distance_target_earth_core
        "GREAT_WALL" -> R.string.distance_target_great_wall
        "TRANS_SIBERIAN" -> R.string.distance_target_trans_siberian
        "POLE_TO_POLE" -> R.string.distance_target_pole_to_pole
        "GEO_SATELLITE" -> R.string.distance_target_geo_satellite
        "EARTH_LAP" -> R.string.distance_target_earth_lap
        else -> R.string.distance_target_moon
    }

@Composable
private fun DistanceCardPreview(meters: Double) {
    LearnRunTheme {
        Box(Modifier.background(LearnRunTheme.colors.screen).padding(LearnRunTheme.spacing.screenHorizontal)) {
            CumulativeDistanceCard(CumulativeDistanceState(DistanceCard(meters, emptyList(), meters == 0.0)), {}, {})
        }
    }
}

@Preview(name = "누적 거리 · 0km", widthDp = 390)
@Composable
private fun ZeroDistancePreview() = DistanceCardPreview(0.0)

@Preview(name = "누적 거리 · 37.42km(마리아나 해구 지남)", widthDp = 390)
@Composable
private fun ShortDistancePreview() = DistanceCardPreview(37_420.0)

@Preview(name = "누적 거리 · 9,800km(시베리아 횡단 열차 지남)", widthDp = 390)
@Composable
private fun LongDistancePreview() = DistanceCardPreview(9_800_000.0)

@Preview(name = "누적 거리 · 38,000km(우주 비행)", widthDp = 390)
@Composable
private fun SpaceDistancePreview() = DistanceCardPreview(38_000_000.0)

@Preview(name = "누적 거리 · 불러오는 중", widthDp = 390)
@Composable
private fun LoadingDistancePreview() {
    LearnRunTheme { CumulativeDistanceCard(CumulativeDistanceState(), {}, {}) }
}
