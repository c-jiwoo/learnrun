package com.learnrun.feature.stage.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.diorama.StageIslandAnchor
import com.learnrun.core.designsystem.component.diorama.StageIslandPick
import com.learnrun.core.designsystem.component.diorama.StageIslandRole
import com.learnrun.core.designsystem.component.diorama.StageIslandSpec
import com.learnrun.core.designsystem.component.diorama.StageIslands
import com.learnrun.core.designsystem.component.diorama.StageIslandsDefaults
import com.learnrun.core.designsystem.component.diorama.StageIslandsLayout
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.component.diorama.ZoneSky
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.stageAxisText
import com.learnrun.feature.stage.stageGoalText
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import com.learnrun.core.designsystem.R as DesignR

@Composable
fun StageHomeRoute(
    viewModel: StageHomeViewModel,
    lockedContent: @Composable () -> Unit,
    onStartRun: () -> Unit,
    modifier: Modifier = Modifier,
    reselectionContent: @Composable (() -> Unit)? = null,
    isHomeVisible: Boolean = true,
    topBarContent: @Composable (() -> Unit)? = null,
    bottomCardContent: @Composable (() -> Unit)? = null,
) {
    val plan by viewModel.plan.collectAsStateWithLifecycle()
    val current = plan
    if (current == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val description = stringResource(R.string.stage_loading)
            CircularProgressIndicator(
                modifier = Modifier.testTag("stage_loading").semantics { contentDescription = description },
                color = LearnRunTheme.colors.primaryText,
            )
        }
    } else {
        StageHomeScreen(
            current,
            lockedContent,
            onStartRun,
            modifier,
            reselectionContent,
            isHomeVisible = isHomeVisible,
            onLowerStageSuggestionShown = { viewModel.onLowerStageSuggestionShown(it) },
            topBarContent = topBarContent,
            bottomCardContent = bottomCardContent,
        )
    }
}

/**
 * 디오라마 홈. 하늘 전체에 지금 단계 섬과 이웃 섬을 띄우고, 위에 XP·연속 줄과 요약 카드, 아래에 상황별 안내 카드를 둔다.
 * 섬 노드를 누르면 단계 시트가 올라오고 시트 안 버튼으로 출발한다([onStartRun]). 잠긴 단계는 승급 안내를 띄운다.
 * 요약 카드를 누르면 1~30단계 전체 여정 지도가 열린다. 시트·지도가 떠 있는 동안 [StageHomeChrome]으로 하단 메뉴를 숨긴다.
 * [progress]·[weekFlags]가 null이면 [HomeDemo]의 테스트용 값을 쓴다. [offlinePendingUploads]가 있으면 오프라인 배너를 띄운다.
 */
@Composable
fun StageHomeScreen(
    plan: TodayRunPlan,
    lockedContent: @Composable () -> Unit,
    onStartRun: () -> Unit,
    modifier: Modifier = Modifier,
    reselectionContent: @Composable (() -> Unit)? = null,
    isHomeVisible: Boolean = true,
    onLowerStageSuggestionShown: suspend (TodayRunPlan) -> Unit = {},
    progress: HomeProgress? = null,
    weekFlags: Map<Int, Int>? = null,
    offlinePendingUploads: Int? = null,
    // 012 홈 상단 누적 XP·연속 표시(contracts/stage-interfaces.md 7절). null이면 그리지 않는다.
    topBarContent: @Composable (() -> Unit)? = null,
    // 012 이번 주 목표 달성 카드(contracts/stage-interfaces.md 7절). 카드가 없을 때는 012가 아무것도 그리지 않는다.
    bottomCardContent: @Composable (() -> Unit)? = null,
) {
    if (plan.readiness != StageReadiness.READY) {
        lockedContent()
        return
    }
    val current = plan.current()
    val flags = weekFlags ?: HomeDemo.weekFlags
    val shownProgress = progress ?: HomeDemo.progress
    var sheetStage by rememberSaveable(current) { mutableStateOf<Int?>(null) }
    var lockedStage by rememberSaveable(current) { mutableStateOf<Int?>(null) }
    var mapOpen by rememberSaveable { mutableStateOf(false) }
    var offlineDismissed by rememberSaveable { mutableStateOf(false) }
    val cardKind = homeCardKind(plan)
    var cardDismissed by rememberSaveable(cardKind, current, plan.weekStart) { mutableStateOf(false) }
    val card = cardKind?.takeUnless { cardDismissed }

    val openStage: (Int) -> Unit = { stage ->
        if (plan.nodeState(stage) == StageNodeState.LOCKED) {
            sheetStage = null
            lockedStage = stage
        } else {
            lockedStage = null
            sheetStage = stage
        }
    }
    val covering = sheetStage != null || lockedStage != null || mapOpen
    DisposableEffect(covering) {
        StageHomeChrome.coversBottomBar = covering
        onDispose { StageHomeChrome.coversBottomBar = false }
    }
    HomeBackHandler(enabled = sheetStage != null) { sheetStage = null }
    HomeBackHandler(enabled = lockedStage != null && sheetStage == null) { lockedStage = null }

    Box(modifier.fillMaxSize()) {
        HomeScene(
            plan = plan,
            flags = flags,
            progress = shownProgress,
            card = card,
            sheetStage = sheetStage,
            lockedStage = lockedStage,
            offlinePendingUploads = offlinePendingUploads?.takeUnless { offlineDismissed },
            isHomeVisible = isHomeVisible,
            onStageTap = openStage,
            onOpenMap = { mapOpen = true },
            onCloseSheet = { sheetStage = null },
            onCloseLocked = { lockedStage = null },
            onDismissCard = { cardDismissed = true },
            onDismissOffline = { offlineDismissed = true },
            onStartRun = onStartRun,
            reselectionContent = reselectionContent,
            onLowerStageSuggestionShown = onLowerStageSuggestionShown,
            topBarContent = topBarContent,
            bottomCardContent = bottomCardContent,
        )
        AnimatedVisibility(
            visible = mapOpen,
            enter = fadeIn(LearnRunTheme.motion.enter.tween()) + slideInVertically(LearnRunTheme.motion.enter.tween()) { it / 8 },
            exit = fadeOut(LearnRunTheme.motion.exit.tween()),
        ) {
            HomeBackHandler(enabled = true) { mapOpen = false }
            StageJourneyScreen(
                plan = plan,
                onBack = { mapOpen = false },
                onStageTap = { stage ->
                    mapOpen = false
                    openStage(stage)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun HomeScene(
    plan: TodayRunPlan,
    flags: Map<Int, Int>,
    progress: HomeProgress,
    card: HomeCardKind?,
    sheetStage: Int?,
    lockedStage: Int?,
    offlinePendingUploads: Int?,
    isHomeVisible: Boolean,
    onStageTap: (Int) -> Unit,
    onOpenMap: () -> Unit,
    onCloseSheet: () -> Unit,
    onCloseLocked: () -> Unit,
    onDismissCard: () -> Unit,
    onDismissOffline: () -> Unit,
    onStartRun: () -> Unit,
    reselectionContent: @Composable (() -> Unit)?,
    onLowerStageSuggestionShown: suspend (TodayRunPlan) -> Unit,
    topBarContent: @Composable (() -> Unit)?,
    bottomCardContent: @Composable (() -> Unit)?,
) {
    val current = plan.current()
    val spacing = LearnRunTheme.spacing
    val density = LocalDensity.current
    var topHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    var lockedHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    var anchor by remember { mutableStateOf<StageIslandAnchor?>(null) }
    // 시트가 닫히는 동안에도 내용을 그리도록 마지막 단계를 남긴다.
    var lastSheet by remember { mutableIntStateOf(current) }
    if (sheetStage != null) lastSheet = sheetStage
    // 지금 단계 주변이 아닌 단계(지도에서 고른 먼 지난 단계, 잠긴 단계)는 그 단계를 가운데 두고 본다.
    val motion = LearnRunTheme.motion
    val bannerAlpha by animateFloatAsState(
        targetValue = if (sheetStage != null) 0f else 1f,
        animationSpec = if (sheetStage != null) motion.exit.tween() else motion.enter.tween(),
        label = "homeBanner",
    )
    val focus = lockedStage ?: sheetStage?.takeIf { it < current - 1 || it > current + 1 }
    val center = focus ?: current
    val zones = LearnRunTheme.zones
    val dark = zones.forStage(current) == zones.all.last()
    // 상태 표시줄이 낮아도 시안처럼 화면 위 48dp(터치 높이)를 비우고 그 아래에 위 줄을 둔다.
    val statusTop = with(density) { WindowInsets.safeDrawing.getTop(this).toDp() }
    val topPadding = max(statusTop, LearnRunTheme.sizes.touchTarget) + spacing.xxs
    // 하늘은 하단 메뉴 아일랜드 아래까지 칠하고, 섬 띠와 아래 안내만 아일랜드 위에서 끝낸다.
    // 시트가 덮어 아일랜드가 내려가도 값이 그대로라 섬과 안내가 움직이지 않는다.
    val navInset = LocalNavIslandInset.current
    // 아래 안내가 있을 때만 안내 칸을 아일랜드 아래까지 늘려 카드 그림자가 잘리지 않게 한다.
    // 안내가 없으면 칸이 아일랜드 위 섬 노드를 덮어 탭을 가로채지 않도록 늘리지 않는다.
    var bottomHasContent by remember { mutableStateOf(false) }
    val bottomPadding = spacing.sm + if (bottomHasContent) navInset else 0.dp

    // 지도에서 고른 먼 단계·잠긴 단계를 가운데 둘 때는 하늘도 그 지형으로 바꾼다.
    ZoneSky(stage = center, bleedBottom = true, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val fullHeight = maxHeight
            // 오프라인 배너가 있으면 시안처럼 섬 띠를 배너 바로 아래에 붙인다.
            val bandTop = with(density) { topHeight.toDp() } + if (offlinePendingUploads != null) -spacing.xxs else spacing.xl
            val bottomBlock =
                when {
                    lockedStage != null -> with(density) { lockedHeight.toDp() } + LearnRunTheme.sizes.touchTarget + spacing.xs

                    // 아래 여백만 있고 안내가 없으면 섬을 띠 전체에 펼친다.
                    bottomHasContent -> with(density) { bottomHeight.toDp() }

                    else -> 0.dp
                }
            val fit = bottomBlock > 0.dp
            val selectedRole =
                sheetStage?.let { stage ->
                    when (stage) {
                        center -> StageIslandRole.CURRENT
                        center - 1 -> StageIslandRole.PREVIOUS
                        center + 1 -> StageIslandRole.NEXT
                        else -> null
                    }
                }
            // 섬 띠 최소 높이를 남긴 나머지를 안내에 준다. 아주 작은 화면에서도 안내가 읽히게 화면의 일정 비율은 남긴다.
            val bottomMax =
                (fullHeight - navInset - bandTop - StageIslandsDefaults.MinHeight - spacing.section)
                    .coerceIn((fullHeight - navInset) * BOTTOM_MIN_FRACTION, (fullHeight - navInset) * BOTTOM_MAX_FRACTION)
            val pick = if (focus == null) pickFor(plan, card) else null
            StageIslands(
                center = islandSpec(plan, center, flags),
                previous = (center - 1).takeIf { it >= 1 }?.let { islandSpec(plan, it, flags) },
                next =
                    (center + 1)
                        .takeIf {
                            if (center ==
                                current
                            ) {
                                plan.challenge is ChallengeAvailability.Available
                            } else {
                                it <= max(LAST_STAGE, current + 1)
                            }
                        }?.let { islandSpec(plan, it, flags) },
                currentStage = current,
                layout =
                    when {
                        lockedStage != null -> StageIslandsLayout.FOCUS
                        fit -> StageIslandsLayout.FIT
                        else -> StageIslandsLayout.OPEN
                    },
                bandTop = bandTop,
                bandBottom =
                    when {
                        fit -> fullHeight - bottomBlock - spacing.section
                        navInset > 0.dp -> fullHeight - navInset
                        else -> Dp.Unspecified
                    },
                pick = pick,
                selected = selectedRole,
                // 고른 섬은 XP·연속 헤더 바로 아래로 올린다. 헤더를 아직 못 쟀으면 제자리에 둔다.
                selectedTop = if (headerHeight > 0) topPadding + with(density) { headerHeight.toDp() } + spacing.md else Dp.Unspecified,
                ring = if (lockedStage != null) StageIslandRole.CURRENT else null,
                contentDescription = stringResource(R.string.stage_home_islands_description, zones.forStage(center).name, center),
                onNodeClick = { role -> onStageTap(center + roleOffset(role)) },
                nodeModifier = { role -> Modifier.testTag(nodeTag(center + roleOffset(role), current)) },
                onAnchor = { anchor = it },
                modifier = Modifier.fillMaxSize(),
            ) { role -> IslandLabelText(plan, center + roleOffset(role), center) }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = topPadding)
                        .onSizeChanged { topHeight = it.height + with(density) { topPadding.roundToPx() } },
            ) {
                // 012가 누적 XP·연속 주를 주면 그것을 쓰고, 없으면(테스트·debug 갤러리) 데모 값을 그린다.
                // 시안 위 줄은 28dp 높이다. 아이콘(22dp) 위아래로 여백을 둬 요약 카드 위치를 맞춘다.
                val header = Modifier.onSizeChanged { headerHeight = it.height }.padding(horizontal = spacing.xxl, vertical = spacing.xxs)
                if (topBarContent != null) {
                    Box(header) { topBarContent() }
                } else {
                    HomeHeader(progress, dark, header)
                }
                // 단계 시트가 열리면 고른 섬이 이 자리로 올라오므로 요약 카드·오프라인 배너를 흐려 숨긴다.
                // 자리는 그대로 둬 섬 띠가 다시 배치되지 않게 한다.
                SummaryBanner(
                    plan = plan,
                    onClick = onOpenMap,
                    modifier =
                        Modifier
                            .padding(horizontal = spacing.screenHorizontal)
                            .padding(top = spacing.section)
                            .graphicsLayer { alpha = bannerAlpha }
                            .enterUp(),
                )
                if (offlinePendingUploads != null) {
                    OfflineBanner(
                        pending = offlinePendingUploads,
                        onDismiss = onDismissOffline,
                        modifier =
                            Modifier
                                .padding(horizontal = spacing.screenHorizontal)
                                .padding(top = spacing.md)
                                .graphicsLayer { alpha = bannerAlpha }
                                .enterUp(),
                    )
                }
            }

            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged {
                            bottomHeight = it.height
                            // 여백보다 크면 안내가 있다. 안내가 없을 때 여백이 줄어도 다시 여백과 같아져 값이 오가지 않는다.
                            bottomHasContent = it.height > with(density) { bottomPadding.roundToPx() }
                        }
                        // 작은 화면에서 안내가 여러 장이면 섬 띠(가장 낮은 높이)를 남기고 안내만 스크롤한다. 섬 노드가 안내에 가리지 않는다.
                        .heightIn(max = bottomMax + bottomPadding - spacing.sm)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.screenHorizontal)
                        .padding(bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                if (lockedStage == null) {
                    if (isHomeVisible) LowerStageSuggestion(plan, onLowerStageSuggestionShown)
                    if (plan.reselectionRequired) reselectionContent?.invoke()
                    // 이번 주 목표 달성은 012 카드가 있으면 그쪽이 그린다.
                    if (card != null && !(card == HomeCardKind.WEEK_DONE && bottomCardContent != null)) {
                        HomeStatusCard(
                            kind = card,
                            plan = plan,
                            progress = progress,
                            onDismiss = onDismissCard,
                            onPickStage = onStageTap,
                            onStartRun = onStartRun,
                            modifier = Modifier.enterUp(),
                        )
                    }
                    bottomCardContent?.invoke()
                }
            }

            if (lockedStage != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .spotlight(anchor, LearnRunTheme.colors.scrimSpotlight)
                        .clickable(interactionSource = null, indication = null, onClick = onCloseLocked),
                )
                LockedStageGuide(
                    plan = plan,
                    stage = lockedStage,
                    onClose = onCloseLocked,
                    onOpenChallenge = { onStageTap(current + 1) },
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = spacing.screenHorizontal)
                            .padding(bottom = LearnRunTheme.sizes.touchTarget + spacing.xs)
                            .onSizeChanged { lockedHeight = it.height }
                            .enterUp(),
                )
            }

            StageSheet(
                visible = sheetStage != null,
                plan = plan,
                stage = lastSheet,
                onClose = onCloseSheet,
                onStartRun = onStartRun,
                onOpenStage = onStageTap,
                // 시안은 지금 단계 시트에서만 끌어올린 섬 아래를 밝힌다. 다른 시트는 고르게 어둡게 한다.
                // 홈은 어둠막 없이 고른 섬만 남겨 보여 준다. 시트 바깥을 누르면 닫히는 동작은 그대로다.
                scrim = {},
            )
        }
    }
}

// 아래 안내가 차지할 수 있는 화면 높이 비율(최대, 섬 띠를 남기려고 줄일 때의 최소)
private const val BOTTOM_MAX_FRACTION = 0.6f
private const val BOTTOM_MIN_FRACTION = 0.3f

private fun roleOffset(role: StageIslandRole) =
    when (role) {
        StageIslandRole.PREVIOUS -> -1
        StageIslandRole.CURRENT -> 0
        StageIslandRole.NEXT -> 1
    }

/** 섬 노드 testTag. 지금 단계 주변은 자리 이름, 그 밖은 단계 번호로 붙인다. */
internal fun nodeTag(
    stage: Int,
    current: Int,
): String =
    when (stage) {
        current - 1 -> "stage_node_previous"
        current -> "stage_node_current"
        current + 1 -> "stage_node_next"
        else -> "stage_node_$stage"
    }

private fun islandSpec(
    plan: TodayRunPlan,
    stage: Int,
    flags: Map<Int, Int>,
) = StageIslandSpec(stage, plan.nodeState(stage), flags[stage] ?: 0)

/** 고른 섬 둘레만 밝히는 어둠막. 섬 위치를 아직 모르면 고르게 어둡게 한다. 원본 잠긴 지형 안내의 radial-gradient. */
private fun Modifier.spotlight(
    anchor: StageIslandAnchor?,
    color: Color,
): Modifier = drawBehind { drawSpotlight(anchor, color, LockedSpot) }

/** [anchor] 섬 윗면 가운데에서 [spot] 만큼 내려간 곳을 중심으로 타원 안쪽만 밝게 두고 나머지를 [color]로 덮는다. */
private fun DrawScope.drawSpotlight(
    anchor: StageIslandAnchor?,
    color: Color,
    spot: Spot,
) {
    if (anchor == null) {
        drawRect(color)
        return
    }
    val center = Offset(anchor.island.x.toPx(), (anchor.island.y + spot.drop.dp).toPx())
    val rx = spot.rx.dp.toPx()
    val sy = spot.ry / spot.rx
    val brush =
        Brush.radialGradient(
            0f to Color.Transparent,
            spot.clear to Color.Transparent,
            spot.full to color,
            center = center,
            radius = rx,
        )
    // 원형 그라데이션을 세로로 눌러 타원으로 만든다. 눌린 뒤에도 화면 전체를 덮도록 사각형을 늘려 그린다.
    withTransform({ scale(1f, sy, pivot = center) }) {
        val top = center.y - center.y / sy
        drawRect(brush, topLeft = Offset(0f, top), size = Size(size.width, size.height / sy))
    }
}

/** 밝힐 타원: 섬 윗면 가운데에서 [drop] 아래가 중심, 반지름 [rx]×[ry], 반지름의 [clear]까지 투명하고 [full]에서 어둠막 색이 된다. */
private class Spot(
    val drop: Int,
    val rx: Float,
    val ry: Float,
    val clear: Float,
    val full: Float,
)

// 잠긴 지형 안내: 섬 아래 빛까지 넓게 밝힌다.
private val LockedSpot = Spot(drop = 110, rx = 140f, ry = 170f, clear = 0.75f, full = 1f)

/** 섬 이름표 글. 지금 단계는 "현재 N단계", 지형이 다른 이웃은 지형 이름을, 설산 꼭대기는 "정상"을 붙인다. */
@Composable
private fun IslandLabelText(
    plan: TodayRunPlan,
    stage: Int,
    center: Int,
) {
    val current = plan.current()
    val zones = LearnRunTheme.zones
    val state = plan.nodeState(stage)
    val goal = stageGoalText(plan.goalFor(stage))
    val title =
        when {
            stage == current -> stringResource(R.string.stage_current_stage, stage)
            isSummit(stage) -> stringResource(R.string.stage_home_island_summit, stage)
            zoneOf(stage) != zoneOf(center) -> stringResource(R.string.stage_home_island_zone_stage, zones.forStage(stage).name, stage)
            else -> stringResource(R.string.stage_home_stage_number, stage)
        }
    val detail = if (state == StageNodeState.NEXT) stringResource(R.string.stage_home_island_challenge, goal) else goal
    Text(
        text = title,
        style = LearnRunTheme.typography.labelSmall,
        maxLines = 1,
        modifier = if (stage == current) Modifier.testTag("stage_current_stage").semantics { heading() } else Modifier,
    )
    Text(text = detail, style = LearnRunTheme.typography.micro, maxLines = 1)
}

/** 추천 알약. 안내 카드가 있으면 카드 상황에 맞는 글을 지금 섬 위에, 없으면 오늘 추천 회차 섬에 "오늘 추천"을 단다. */
@Composable
private fun pickFor(
    plan: TodayRunPlan,
    card: HomeCardKind?,
): StageIslandPick? {
    val current = plan.current()
    val challengeNext = nextRunKind(plan) == RunSlotKind.CHALLENGE && plan.challenge is ChallengeAvailability.Available
    return when (card) {
        HomeCardKind.FIRST -> {
            StageIslandPick(StageIslandRole.CURRENT, stringResource(R.string.stage_home_pick_start))
        }

        HomeCardKind.WEEK_DONE -> {
            StageIslandPick(StageIslandRole.CURRENT, stringResource(R.string.stage_home_pick_more))
        }

        HomeCardKind.TOP -> {
            StageIslandPick(StageIslandRole.CURRENT, stringResource(R.string.stage_home_pick_top))
        }

        HomeCardKind.NEW_ZONE -> {
            StageIslandPick(
                StageIslandRole.CURRENT,
                stringResource(R.string.stage_home_pick_new_zone, LearnRunTheme.zones.forStage(current).name),
            )
        }

        HomeCardKind.SUMMIT -> {
            // 다음 단계가 정상이면 오늘 회차와 상관없이 정상 도전을 가리킨다.
            if (plan.challenge is ChallengeAvailability.Available && isSummit(current + 1)) {
                StageIslandPick(StageIslandRole.NEXT, stringResource(R.string.stage_home_pick_summit))
            } else {
                StageIslandPick(
                    if (challengeNext) StageIslandRole.NEXT else StageIslandRole.CURRENT,
                    stringResource(R.string.stage_home_pick_today),
                )
            }
        }

        null -> {
            StageIslandPick(
                if (challengeNext) StageIslandRole.NEXT else StageIslandRole.CURRENT,
                stringResource(R.string.stage_home_pick_today),
            )
        }
    }
}

/** 위 줄: 누적 XP와 연속 주. 우주 지형에서는 글자를 밝게 바꾼다. */
@Composable
private fun HomeHeader(
    progress: HomeProgress,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val ink = if (dark) colors.onAccent else colors.textPrimary
    val sub = if (dark) colors.onAccent else colors.textStrong
    val xp = NumberFormat.getNumberInstance(Locale.KOREA).format(progress.xp)
    val xpDescription = stringResource(R.string.stage_home_xp_description, xp)
    val streakDescription = stringResource(R.string.stage_home_streak_description, progress.streakWeeks)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderStat(
            icon = DesignR.drawable.ic_lucide_zap,
            iconTint = colors.warning,
            value = xp,
            unit = stringResource(R.string.stage_home_xp_unit),
            ink = ink,
            sub = sub,
            modifier = Modifier.clearAndSetSemantics { contentDescription = xpDescription },
        )
        HeaderStat(
            icon = DesignR.drawable.ic_lucide_flame,
            iconTint = colors.danger.end,
            value = stringResource(R.string.stage_home_streak_weeks, progress.streakWeeks),
            unit = stringResource(R.string.stage_home_streak_unit),
            ink = ink,
            sub = sub,
            modifier = Modifier.clearAndSetSemantics { contentDescription = streakDescription },
        )
    }
}

@Composable
private fun HeaderStat(
    icon: Int,
    iconTint: Color,
    value: String,
    unit: String,
    ink: Color,
    sub: Color,
    modifier: Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = iconTint, modifier = Modifier.size(LearnRunTheme.sizes.controlIcon))
        Text(
            value,
            color = ink,
            style = LearnRunTheme.typography.numberMedium,
            modifier = Modifier.numberLine(LearnRunTheme.typography.numberMedium),
        )
        Text(unit, color = sub, style = LearnRunTheme.typography.labelSmall)
    }
}

/** 요약 카드: 현재 단계 · 거리 · 시간 · 페이스. 목표 축 값은 그대로, 나머지는 가운데 페이스로 환산한다. 누르면 전체 여정을 연다. */
@Composable
private fun SummaryBanner(
    plan: TodayRunPlan,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val target = requireNotNull(plan.maintenance)
    val axis = requireNotNull(plan.axis)
    val summary = summaryOf(target.goal, target.paceRange)
    val pace = LocalTimeFormatter.current.pace(target.paceRange.middle())
    val stage = plan.current()
    val distance = if (axis == Axis.DISTANCE) stageGoalText(target.goal) else kilometersText(summary.distanceKm)
    val time =
        if (axis == Axis.DURATION) {
            stageGoalText(target.goal)
        } else {
            minutesText(summary.minutes)
        }
    val description = stringResource(R.string.stage_home_banner_description, stage, distance, time, pace)
    LearnRunCard(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("stage_home_banner")
                .clickable(onClick = onClick)
                .semantics {
                    role = Role.Button
                    contentDescription = description
                },
        contentPadding = PaddingValues(start = spacing.xl, end = spacing.xl, top = spacing.section, bottom = spacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            BannerStat(stringResource(R.string.stage_home_banner_stage), stringResource(R.string.stage_home_stage_number, stage))
            BannerStat(
                label = stringResource(R.string.stage_home_banner_distance),
                value = distance,
                labelModifier = if (axis == Axis.DISTANCE) Modifier.testTag("stage_axis") else Modifier,
                valueModifier = if (axis == Axis.DISTANCE) Modifier.testTag("stage_current_goal") else Modifier,
            )
            BannerStat(
                label = stringResource(R.string.stage_home_banner_time),
                value = time,
                labelModifier = if (axis != Axis.DISTANCE) Modifier.testTag("stage_axis") else Modifier,
                valueModifier = if (axis != Axis.DISTANCE) Modifier.testTag("stage_current_goal") else Modifier,
            )
            BannerStat(stringResource(R.string.stage_home_banner_pace), pace, valueColor = LearnRunTheme.colors.primaryText)
        }
    }
}

@Composable
private fun BannerStat(
    label: String,
    value: String,
    labelModifier: Modifier = Modifier,
    valueModifier: Modifier = Modifier,
    valueColor: Color = LearnRunTheme.colors.textPrimary,
) {
    Column {
        Text(text = label, color = LearnRunTheme.colors.textSecondary, style = LearnRunTheme.typography.micro, modifier = labelModifier)
        val style = LearnRunTheme.typography.numberMedium
        Text(text = numberText(value), color = valueColor, style = style, maxLines = 1, modifier = valueModifier.numberLine(style))
    }
}

// ---- 미리보기 ----

private val previewLadder = Id(UUID.fromString("00400000-0000-4000-8000-000000000001"))

private fun previewPlan(
    stage: Int,
    completedRuns: Int,
    maxStage: Boolean = false,
): TodayRunPlan {
    val kind = if (completedRuns == 2 && !maxStage) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
    val pace = PaceRange(fastSecPerKm = 455.0, slowSecPerKm = 485.0)
    val goal = { minutes: Long -> Goal(axis = Axis.DURATION, durationMs = minutes * 60_000) }
    val target = { number: Int ->
        ResolvedRunTarget(
            kind = RunSlotKind.MAINTENANCE,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = previewLadder,
            currentStageNumber = stage,
            selectedStageNumber = number,
            challengeStageNumber = null,
            challengeGoal = null,
            goal = goal(10L + 2 * number),
            paceRange = pace,
            intervalStyle = null,
        )
    }
    return TodayRunPlan(
        version = 1L,
        readiness = StageReadiness.READY,
        axis = Axis.DURATION,
        currentStageNumber = stage,
        ladderId = previewLadder,
        weekStart = LocalDate.of(2026, 10, 19),
        weeklyFrequency = 3,
        completedRuns = completedRuns,
        nextSlotIndex = completedRuns + 1,
        defaultKind = kind,
        defaultSelection = RunSelection(kind = kind),
        selectableStages = 1..stage,
        maintenance = target(stage),
        lowerStageTargets = (1 until stage).associateWith(target),
        challenge =
            if (maxStage) {
                ChallengeAvailability.MaxStageReached
            } else {
                ChallengeAvailability.Available(targetStage = stage + 1, goal = goal(12L + 2 * stage), paceRange = pace)
            },
    )
}

@Preview(name = "강변 5단계 · 첫 화면", widthDp = 390, heightDp = 760)
@Composable
private fun StageHomeOpenPreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 5, completedRuns = 2), lockedContent = {}, onStartRun = {})
    }
}

@Preview(name = "숲 7단계 · 새 지형 카드", widthDp = 390, heightDp = 760)
@Composable
private fun StageHomeNewZonePreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 7, completedRuns = 1), lockedContent = {}, onStartRun = {}, weekFlags = mapOf(6 to 1, 7 to 1))
    }
}

@Preview(name = "우주 30단계 · 최고 단계", widthDp = 390, heightDp = 760)
@Composable
private fun StageHomeMaxStagePreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 30, completedRuns = 1, maxStage = true), lockedContent = {}, onStartRun = {})
    }
}

@Preview(name = "오프라인 배너", widthDp = 390, heightDp = 760)
@Composable
private fun StageHomeOfflinePreview() {
    LearnRunTheme(darkTheme = false) {
        StageHomeScreen(previewPlan(stage = 5, completedRuns = 2), lockedContent = {}, onStartRun = {}, offlinePendingUploads = 1)
    }
}
