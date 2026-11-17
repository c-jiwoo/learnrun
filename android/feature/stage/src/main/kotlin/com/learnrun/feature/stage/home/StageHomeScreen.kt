package com.learnrun.feature.stage.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.StatusBarIcons
import com.learnrun.core.designsystem.component.diorama.StageIslandAnchor
import com.learnrun.core.designsystem.component.diorama.StageIslandPick
import com.learnrun.core.designsystem.component.diorama.StageIslandRole
import com.learnrun.core.designsystem.component.diorama.StageIslandSpec
import com.learnrun.core.designsystem.component.diorama.StageIslands
import com.learnrun.core.designsystem.component.diorama.StageIslandsDefaults
import com.learnrun.core.designsystem.component.diorama.StageIslandsLayout
import com.learnrun.core.designsystem.component.diorama.StageIslandsShift
import com.learnrun.core.designsystem.component.diorama.StageMascotMotion
import com.learnrun.core.designsystem.component.diorama.ZoneSky
import com.learnrun.core.designsystem.component.rememberStaggeredEntrance
import com.learnrun.core.designsystem.component.staggeredEnter
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LocalSkyContentColor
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
import com.learnrun.feature.stage.distanceText
import com.learnrun.feature.stage.durationText
import com.learnrun.feature.stage.stageAxisText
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
    onStartRun: (lowerStage: Int?) -> Unit,
    onStartChallenge: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isHomeVisible: Boolean = true,
    topBarContent: @Composable (() -> Unit)? = null,
    stageSheetContent: @Composable ((stage: Int) -> Unit)? = null,
    bottomCardContent: @Composable (() -> Unit)? = null,
    onSetNextGoal: () -> Unit = {},
) {
    val state by viewModel.loadState.collectAsStateWithLifecycle()
    val current = (state as? StageHomeLoadState.Ready)?.plan
    if (current == null) {
        StageHomeLoadStatus(state as? StageHomeLoadState.Error, viewModel::retry, modifier)
    } else {
        StageHomeScreen(
            current,
            lockedContent,
            onStartRun,
            modifier,
            isHomeVisible = isHomeVisible,
            onLowerStageSuggestionShown = { viewModel.onLowerStageSuggestionShown(it) },
            topBarContent = topBarContent,
            stageSheetContent = stageSheetContent,
            bottomCardContent = bottomCardContent,
            onStartChallenge = onStartChallenge,
            onSetNextGoal = onSetNextGoal,
        )
    }
}

/**
 * 디오라마 홈. 하늘 전체에 지금 단계 섬과 이웃 섬을 띄우고, 위에 XP·연속 줄과 요약 카드, 아래에 상황별 안내 카드를 둔다.
 * 섬 노드를 누르면 단계 시트가 올라오고 시트 안 버튼으로 출발한다([onStartRun], 지난 단계면 그 번호를 넘긴다). 지금보다 높은 단계(잠긴 단계 포함)는
 * 그 단계 기록 도전 시트를 띄우고, 출발 버튼은 [onStartChallenge]에 도전 단계를 넘긴다(FR-019).
 * 여정 마지막 단계를 깨 다음 목표를 기다리면 안내 카드와 지금 단계 시트에서 [onSetNextGoal]로 다음 목표 정하기를 연다(FR-039).
 * 요약 카드를 누르면 1~30단계 전체 여정 지도가 열린다. 시트·지도가 떠 있는 동안 [StageHomeChrome]으로 하단 메뉴를 숨긴다.
 * [progress]·[weekFlags]가 null이면 [HomeDemo]의 테스트용 값을 쓴다. [offlinePendingUploads]가 있으면 오프라인 배너를 띄운다.
 */
@Composable
fun StageHomeScreen(
    plan: TodayRunPlan,
    lockedContent: @Composable () -> Unit,
    onStartRun: (lowerStage: Int?) -> Unit,
    modifier: Modifier = Modifier,
    isHomeVisible: Boolean = true,
    onLowerStageSuggestionShown: suspend (TodayRunPlan) -> Unit = {},
    progress: HomeProgress? = null,
    weekFlags: Map<Int, Int>? = null,
    offlinePendingUploads: Int? = null,
    // 012 홈 상단 누적 XP·연속 표시(contracts/stage-interfaces.md 7절). null이면 그리지 않는다.
    topBarContent: @Composable (() -> Unit)? = null,
    // 단계 시트 설명 아래, 출발 버튼 위에 붙일 내용(contracts/stage-interfaces.md 7절). 018 첫 측정 배치 요약이 1단계에 쓴다. 없으면 아무것도 그리지 않는다.
    stageSheetContent: @Composable ((stage: Int) -> Unit)? = null,
    // 012 이번 주 목표 달성 카드(contracts/stage-interfaces.md 7절). 카드가 없을 때는 012가 아무것도 그리지 않는다.
    bottomCardContent: @Composable (() -> Unit)? = null,
    onStartChallenge: (Int) -> Unit = {},
    onSetNextGoal: () -> Unit = {},
) {
    if (plan.readiness != StageReadiness.READY) {
        lockedContent()
        return
    }
    val current = plan.current()
    val flags = weekFlags ?: HomeDemo.weekFlags
    val shownProgress = progress ?: HomeDemo.progress
    // 준비 화면에서 뒤로 돌아오면 고른 단계 시트를 그대로 보인다. 러닝을 마쳐 계획이 바뀌면(version 증가) 지난 시트를 다시 열지 않는다(S15P31E104-573).
    var sheetStage by rememberSaveable(current, plan.version) { mutableStateOf<Int?>(null) }
    var mapOpen by rememberSaveable { mutableStateOf(false) }
    var offlineDismissed by rememberSaveable { mutableStateOf(false) }
    val card = homeCardKind(plan)
    // 접은 안내는 오른쪽 아래 토글 버튼으로 남겨 다시 펼칠 수 있다.
    var cardMinimized by rememberSaveable(card, current, plan.weekStart) { mutableStateOf(false) }
    // 끌어서 볼 수 있는 마지막 단계. 여정이 있으면 그 여정의 단계 수까지다(FR-004).
    // stage-1.x 사다리는 30단계를 넘을 수 있어 다음 단계까지는 늘 포함한다. 마지막 단계를 깨 다음 목표를 기다리면 지금 단계까지다.
    val upper =
        when {
            plan.challenge !is ChallengeAvailability.Available -> current
            plan.journey != null -> max(plan.stageCount(), current + 1)
            else -> max(LAST_STAGE, current + 1)
        }
    val browser = rememberStageBrowser(current, upper)
    val browsing by remember(browser) { derivedStateOf { browser.position != current.toFloat() } }

    // 단계를 고르면 그 단계를 가운데로 옮긴 뒤 시트를 연다. 이미 가운데 멈춰 있으면 바로 연다. 잠긴 단계도 같은 시트를 쓴다.
    val selectStage: (Int) -> Unit = { stage ->
        val target = stage.coerceIn(1, upper)
        if (browser.position == target.toFloat()) {
            sheetStage = target
        } else {
            sheetStage = null
            browser.goTo(target) { sheetStage = target }
        }
    }
    val covering = sheetStage != null || mapOpen
    DisposableEffect(covering) {
        StageHomeChrome.coversBottomBar = covering
        onDispose { StageHomeChrome.coversBottomBar = false }
    }
    HomeBackHandler(enabled = sheetStage != null) { sheetStage = null }
    // 다른 단계를 보는 중이면 뒤로 키로 지금 단계에 돌아온다.
    HomeBackHandler(enabled = browsing && sheetStage == null && !mapOpen) { browser.goTo(current) }

    Box(modifier.fillMaxSize()) {
        HomeScene(
            plan = plan,
            flags = flags,
            progress = shownProgress,
            card = card,
            cardMinimized = cardMinimized,
            sheetStage = sheetStage,
            browser = browser,
            offlinePendingUploads = offlinePendingUploads?.takeUnless { offlineDismissed },
            isHomeVisible = isHomeVisible,
            onStageTap = selectStage,
            // 위 요약 카드: 다른 단계를 보는 중이면 지금 단계로 돌아가고, 지금 단계에 있으면 전체 여정을 연다.
            // 끄는 중인지는 누를 때 읽는다. 끌기 시작·멈춤마다 이 람다가 바뀌어 홈 장면을 다시 구성하지 않게 한다(S15P31E104-680).
            onSummaryClick = { if (browser.position != current.toFloat()) browser.goTo(current) else mapOpen = true },
            onCloseSheet = { sheetStage = null },
            onCardMinimizedChange = { cardMinimized = it },
            onDismissOffline = { offlineDismissed = true },
            onStartRun = onStartRun,
            onStartChallenge = onStartChallenge,
            onSetNextGoal = onSetNextGoal,
            onLowerStageSuggestionShown = onLowerStageSuggestionShown,
            topBarContent = topBarContent,
            stageSheetContent = stageSheetContent,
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
                    // 지도가 덮고 있는 동안 고른 단계로 바로 옮겨 두고 그 단계를 연다.
                    browser.snapTo(stage)
                    selectStage(stage)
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
    cardMinimized: Boolean,
    sheetStage: Int?,
    browser: StageBrowser,
    offlinePendingUploads: Int?,
    isHomeVisible: Boolean,
    onStageTap: (Int) -> Unit,
    onSummaryClick: () -> Unit,
    onCloseSheet: () -> Unit,
    onCardMinimizedChange: (Boolean) -> Unit,
    onDismissOffline: () -> Unit,
    onStartRun: (lowerStage: Int?) -> Unit,
    onStartChallenge: (Int) -> Unit,
    onSetNextGoal: () -> Unit,
    onLowerStageSuggestionShown: suspend (TodayRunPlan) -> Unit,
    topBarContent: @Composable (() -> Unit)?,
    stageSheetContent: @Composable ((stage: Int) -> Unit)?,
    bottomCardContent: @Composable (() -> Unit)?,
) {
    val current = plan.current()
    val spacing = LearnRunTheme.spacing
    val density = LocalDensity.current
    // 이번 주 목표 달성은 012 카드가 있으면 그쪽이 그린다.
    val statusCard = card?.takeUnless { it == HomeCardKind.WEEK_DONE && bottomCardContent != null }
    var topHeight by remember { mutableIntStateOf(0) }
    // 아래 안내 칸을 하나씩 잰 높이. 섬 띠는 접기·펴기 애니메이션 중인 높이가 아니라 끝났을 때 높이로 정한다(S15P31E104-663).
    var lowerHeight by remember { mutableIntStateOf(0) }
    var cardHeight by remember { mutableIntStateOf(0) }
    var extraHeight by remember { mutableIntStateOf(0) }
    // 내 목표 카드의 접었을 때·폈을 때 도착 높이. 섬 띠는 애니메이션 중 높이가 아니라 이 값으로 정한다.
    var goalCollapsedHeight by remember { mutableIntStateOf(0) }
    var goalExpandedHeight by remember { mutableIntStateOf(0) }
    var goalExpanded by rememberSaveable { mutableStateOf(true) }
    // 내 목표 카드(FR-004, 2026-11-17). 여정이 없거나 다음 목표를 기다리면 null이다.
    val goalProgress = remember(plan) { plan.journeyGoalProgress() }
    var headerHeight by remember { mutableIntStateOf(0) }
    // 시트가 닫히는 동안에도 내용을 그리도록 마지막 단계를 남긴다.
    var lastSheet by remember { mutableIntStateOf(current) }
    if (sheetStage != null) lastSheet = sheetStage
    val motion = LearnRunTheme.motion
    // 홈을 열면 기록 탭 카드처럼 위 XP·연속 줄·요약 카드·오프라인 배너·섬 장면·아래 안내 카드가 위에서부터 차례로 올라온다
    // (S15P31E104-644, 667). 위 줄도 기록·설정 탭 제목처럼 첫 순서로 올라온다(S15P31E104-671). 하위 화면에서 돌아오면 끝난 모습이다.
    val entrance = rememberStaggeredEntrance()
    // 안내를 접는 동안에도 카드를 그리도록 마지막 안내를 남긴다.
    var shownCard by remember { mutableStateOf(statusCard) }
    if (statusCard != null) shownCard = statusCard
    val cardShown = statusCard != null && !cardMinimized
    val bannerAlpha by animateFloatAsState(
        targetValue = if (sheetStage != null) 0f else 1f,
        animationSpec = if (sheetStage != null) motion.exit.tween() else motion.enter.tween(),
        label = "homeBanner",
    )
    // 끌어서 보는 단계: 지금 가운데 둔 단계(base)와 다음 단계 쪽으로 옮겨 간 정도. 단계를 넘을 때만 다시 그린다.
    val upper = browser.upper
    // 1단계 앞·마지막 단계 뒤로 넘친 위치는 끝 단계에 멈춰 있는 것으로 본다(고무줄로 장면만 민다).
    val base by remember(browser) { derivedStateOf { browseBase(browser.position, upper) } }
    val moving by remember(browser) { derivedStateOf { browseMoving(browser.position, upper) } }
    val center = base
    val spec = { stage: Int -> islandSpec(plan, stage, flags) }
    // 다음 단계 쪽으로 옮겨 가는 중이면 한 단계 위를 가운데 둔 장면이 도착점이다. 1단계 앞·마지막 단계 뒤는 고무줄로만 움직인다.
    val shift =
        remember(browser, base, upper, plan, flags) {
            if (base < upper) {
                StageIslandsShift(
                    center = spec(base + 1),
                    previous = spec(base),
                    next = (base + 2).takeIf { it <= upper }?.let(spec),
                    progress = { browser.position - base },
                )
            } else {
                null
            }
        }.takeIf { moving }
    val zones = LearnRunTheme.zones
    // 위 줄 글자는 하늘 위에 바로 놓이므로 지금 보이는 하늘의 지형 글자색을 쓴다. 1단계 사용자가 우주까지 끌어 봐도 읽힌다(S15P31E104-673).
    // 끄는 동안 하늘이 바뀌면 위 줄만 다시 구성되도록 State로 넘겨 위 줄 안에서만 읽는다(S15P31E104-680).
    val headerInk = remember(browser, zones) { derivedStateOf { zones.forStage(browseSkyStage(browser.position, upper)).onSky } }
    // 상태 표시줄도 같은 하늘 위에 있으므로 위 줄 글자가 밝으면(우주처럼 어두운 하늘) 상태 표시줄 아이콘도 밝게 쓴다(S15P31E104-676).
    // 밝기 경계를 넘을 때만 바뀌는 값으로 읽어 끄는 동안 이 화면 전체가 다시 구성되지 않게 한다(S15P31E104-680).
    val lightStatusIcons by remember(headerInk) { derivedStateOf { headerInk.value.luminance() > SKY_INK_LIGHT_LUMINANCE } }
    StatusBarIcons(lightIcons = lightStatusIcons)
    // 하늘은 투명한 상태 표시줄 뒤까지 칠하고, 위 줄은 다른 화면 첫 줄과 같은 높이(상태 표시줄 + pageTopPadding)에 둔다(S15P31E104-676).
    val statusTop = with(density) { WindowInsets.safeDrawing.getTop(this).toDp() }
    val topPadding = statusTop + LearnRunTopBarDefaults.pageTopPadding
    // 하늘은 하단 메뉴 아일랜드 아래까지 칠하고, 섬 띠와 아래 안내만 아일랜드 위에서 끝낸다.
    // 시트가 덮어 아일랜드가 내려가도 값이 그대로라 섬과 안내가 움직이지 않는다.
    val navInset = LocalNavIslandInset.current
    // 아래 안내가 있을 때만 안내 칸을 아일랜드 아래까지 늘려 카드 그림자가 잘리지 않게 한다.
    // 안내가 없으면 칸이 아일랜드 위 섬 노드를 덮어 탭을 가로채지 않도록 늘리지 않는다.
    var bottomHasContent by remember { mutableStateOf(false) }
    val bottomPadding = spacing.sm + if (bottomHasContent) navInset else 0.dp

    // 가운데 둔 단계의 지형 하늘을 깔고, 지형 경계를 넘어 옮겨 가는 동안에는 다음 지형 하늘을 섞는다.
    ZoneSky(
        stage = center,
        bleedBottom = true,
        blendStage = shift?.center?.stage,
        blend = { browser.position - base },
        modifier = Modifier.fillMaxSize(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val fullHeight = maxHeight
            // 오프라인 배너가 있으면 시안처럼 섬 띠를 배너 바로 아래에 붙인다.
            val bandTop = with(density) { topHeight.toDp() } + if (offlinePendingUploads != null) -spacing.xxs else spacing.xl
            // 섬 띠 최소 높이를 남긴 나머지를 안내에 준다. 아주 작은 화면에서도 안내가 읽히게 화면의 일정 비율은 남긴다.
            val bottomMax =
                (fullHeight - navInset - bandTop - StageIslandsDefaults.MinHeight - spacing.section)
                    .coerceIn((fullHeight - navInset) * BOTTOM_MIN_FRACTION, (fullHeight - navInset) * BOTTOM_MAX_FRACTION)
            // 안내 칸이 다 펼쳐지거나 접힌 뒤의 높이. 접기·펴기를 누른 순간 도착 높이로 섬 띠를 정해 섬이 카드와 함께 움직인다.
            val guideHeight =
                with(density) {
                    guideStackHeight(
                        listOf(
                            lowerHeight,
                            if (cardShown) cardHeight else 0,
                            extraHeight,
                            when {
                                goalProgress == null -> 0
                                goalExpanded -> goalExpandedHeight
                                else -> goalCollapsedHeight
                            },
                        ),
                        spacing.md.roundToPx(),
                    ).toDp()
                }
            val bottomBlock =
                when {
                    // 아래 여백만 있고 안내가 없으면 섬을 띠 전체에 펼친다.
                    guideHeight > 0.dp -> minOf(guideHeight + spacing.sm + navInset, bottomMax + navInset)

                    else -> 0.dp
                }
            val fit = bottomBlock > 0.dp
            // 안내를 접으면 토글 버튼이 아래 안내(없으면 하단 메뉴) 바로 위 오른쪽에 선다. 섬 띠를 그만큼 줄여 섬이 버튼에 가리지 않게 한다.
            val toggleShown = statusCard != null && cardMinimized
            val toggleBottom = (if (fit) bottomBlock else navInset) + spacing.sm
            val toggleReserve = if (toggleShown) LearnRunTheme.sizes.roundButton + spacing.sm else 0.dp
            val selectedRole =
                sheetStage?.let { stage ->
                    when (stage) {
                        center -> StageIslandRole.CURRENT
                        center - 1 -> StageIslandRole.PREVIOUS
                        center + 1 -> StageIslandRole.NEXT
                        else -> null
                    }
                }
            // 추천 알약은 지금 단계를 보고 있고 멈춰 있을 때만 단다.
            val pick = if (base == current && !moving) pickFor(plan, card.takeUnless { statusCard != null && cardMinimized }) else null
            val stepPx = with(density) { motion.stageSwipeDistance.toPx() }
            val browseNext = stringResource(R.string.stage_home_browse_next)
            val browsePrevious = stringResource(R.string.stage_home_browse_previous)
            StageIslands(
                center = spec(center),
                previous = (center - 1).takeIf { it >= 1 }?.let(spec),
                next = (center + 1).takeIf { it <= upper }?.let(spec),
                currentStage = current,
                layout = if (fit) StageIslandsLayout.FIT else StageIslandsLayout.OPEN,
                bandTop = bandTop,
                bandBottom =
                    when {
                        fit -> fullHeight - bottomBlock - spacing.section - toggleReserve
                        navInset > 0.dp -> fullHeight - navInset - toggleReserve
                        else -> Dp.Unspecified
                    },
                pick = pick,
                mascot = StageMascotMotion.forStage(center, recommendedStage(plan)),
                selected = selectedRole,
                // 고른 섬은 XP·연속 헤더 바로 아래로 올린다. 헤더를 아직 못 쟀으면 제자리에 둔다.
                selectedTop = if (headerHeight > 0) topPadding + with(density) { headerHeight.toDp() } + spacing.md else Dp.Unspecified,
                shift = shift,
                // 안내 카드나 내 목표 카드를 접으면 섬이 아래로 내려가며 커지고, 펴면 작아지며 올라간다(S15P31E104-663).
                morphKey = cardMinimized to goalExpanded,
                // 앞뒤 두 단계 섬을 넘겨 끌어서 옮길 장면을 미리 만들게 한다(S15P31E104-680).
                prefetch = listOfNotNull((center - 2).takeIf { it >= 1 }?.let(spec), (center + 2).takeIf { it <= upper }?.let(spec)),
                contentDescription = stringResource(R.string.stage_home_islands_description, zones.forStage(center).name, center),
                onNodeClick = { role -> onStageTap(center + roleOffset(role)) },
                nodeModifier = { role -> Modifier.testTag(nodeTag(center + roleOffset(role), current)) },
                modifier =
                    Modifier
                        .fillMaxSize()
                        // 탭으로 홈을 열면 섬 장면도 요약 카드 다음 순서로 올라온다. 기록·설정 탭 카드와 같은 등장이다(S15P31E104-667).
                        // 섬 path가 수백 개 겹쳐 있어 그리는 동작마다 투명도를 곱하면 뒤 그림이 비치므로 한 장으로 흐린다.
                        .staggeredEnter(entrance, ENTER_ISLANDS, CompositingStrategy.Auto)
                        // 1단계 앞·마지막 단계 뒤로 넘친 만큼 장면 전체를 하늘길 방향(다음 단계는 오른쪽 위)으로 조금 민다.
                        .graphicsLayer {
                            val over = browser.position - browser.position.coerceIn(1f, upper.toFloat())
                            translationX = -over * stepPx * PATH_X
                            translationY = over * stepPx * PATH_Y
                        }.stageSwipe(enabled = sheetStage == null, stepPx = stepPx, browser = browser)
                        .semantics {
                            customActions =
                                listOfNotNull(
                                    CustomAccessibilityAction(browseNext) {
                                        browser.goTo(base + 1)
                                        true
                                    }.takeIf { base < upper },
                                    CustomAccessibilityAction(browsePrevious) {
                                        browser.goTo(base - 1)
                                        true
                                    }.takeIf { base > 1 },
                                )
                        },
                // 이름표는 가운데 둔 단계에만 단다. 이웃 섬은 노드 숫자로 충분하다.
                labeled = { it == StageIslandRole.CURRENT },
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
                // 올라오는 동안 그리기만 옮기므로 잰 높이(고른 섬 자리)는 그대로다.
                val header =
                    Modifier
                        .onSizeChanged { headerHeight = it.height }
                        .staggeredEnter(entrance, ENTER_HEADER)
                        .padding(horizontal = spacing.xxl, vertical = spacing.xxs)
                SkyTopBar(headerInk, progress, topBarContent, header)
                // 단계 시트가 열리면 고른 섬이 이 자리로 올라오므로 요약 카드·오프라인 배너를 흐려 숨긴다.
                // 자리는 그대로 둬 섬 띠가 다시 배치되지 않게 한다.
                SummaryBanner(
                    plan = plan,
                    onClick = onSummaryClick,
                    modifier =
                        Modifier
                            .padding(horizontal = spacing.screenHorizontal)
                            .padding(top = spacing.section)
                            .graphicsLayer { alpha = bannerAlpha }
                            .staggeredEnter(entrance, ENTER_SUMMARY),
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
                                .staggeredEnter(entrance, ENTER_OFFLINE),
                    )
                }
            }

            GuideStack(
                gap = spacing.md,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged {
                            // 여백보다 크면 안내가 있다. 안내가 없을 때 여백이 줄어도 다시 여백과 같아져 값이 오가지 않는다.
                            bottomHasContent = it.height > with(density) { bottomPadding.roundToPx() }
                        }
                        // 작은 화면에서 안내가 여러 장이면 섬 띠(가장 낮은 높이)를 남기고 안내만 스크롤한다. 섬 노드가 안내에 가리지 않는다.
                        .heightIn(max = bottomMax + bottomPadding - spacing.sm)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.screenHorizontal)
                        .padding(bottom = bottomPadding),
            ) {
                Box(Modifier.onSizeChanged { lowerHeight = it.height }) {
                    if (isHomeVisible) LowerStageSuggestion(plan, onLowerStageSuggestionShown)
                }
                // 접으면 카드가 내려가며 흐려지고 칸이 줄어든다. 펴면 반대로 칸이 늘며 올라온다.
                AnimatedVisibility(
                    visible = cardShown,
                    enter = expandVertically(motion.enter.tween(), expandFrom = Alignment.Top, clip = false),
                    exit = shrinkVertically(motion.exit.tween(), shrinkTowards = Alignment.Top, clip = false),
                ) {
                    val shown =
                        transition.animateFloat(
                            transitionSpec = { if (targetState == EnterExitState.Visible) motion.enter.tween() else motion.exit.tween() },
                            label = "homeCardFold",
                        ) { if (it == EnterExitState.Visible) 1f else 0f }
                    HomeStatusCard(
                        kind = requireNotNull(shownCard),
                        plan = plan,
                        progress = progress,
                        onMinimize = { onCardMinimizedChange(true) },
                        onPickStage = onStageTap,
                        onSetNextGoal = onSetNextGoal,
                        modifier =
                            Modifier
                                .testTag("stage_home_card")
                                .onSizeChanged { cardHeight = it.height }
                                .graphicsLayer {
                                    alpha = shown.value
                                    translationY = (1f - shown.value) * motion.enterOffset.toPx()
                                    // 카드 그림자가 투명해지는 동안 잘리지 않게 그리기마다 투명도를 곱한다(Modifier.enterUp과 같다).
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                }.staggeredEnter(entrance, ENTER_CARD),
                    )
                }
                // 012 카드는 없을 때 아무것도 그리지 않는다. 높이가 0인 칸은 GuideStack이 간격 없이 건너뛴다.
                Box(Modifier.onSizeChanged { extraHeight = it.height }.staggeredEnter(entrance, ENTER_EXTRA)) {
                    bottomCardContent?.invoke()
                }
                // 내 목표 카드는 다른 안내 아래, 하단 메뉴 바로 위에 늘 둔다.
                Box {
                    goalProgress?.let { progress ->
                        JourneyGoalCard(
                            progress = progress,
                            expanded = goalExpanded,
                            onToggle = { goalExpanded = !goalExpanded },
                            onArrivalHeights = { collapsed, expanded ->
                                goalCollapsedHeight = collapsed
                                goalExpandedHeight = expanded
                            },
                            modifier = Modifier.testTag("stage_home_goal_card").staggeredEnter(entrance, ENTER_GOAL),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = toggleShown,
                enter = fadeIn(motion.enter.tween()) + scaleIn(motion.enter.tween()),
                exit = fadeOut(motion.exit.tween()) + scaleOut(motion.exit.tween()),
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = spacing.screenHorizontal, bottom = toggleBottom)
                        .graphicsLayer { alpha = bannerAlpha },
            ) {
                LearnRunRoundIconButton(
                    icon = DesignR.drawable.ic_lucide_info,
                    contentDescription = stringResource(R.string.stage_home_card_expand),
                    onClick = { onCardMinimizedChange(false) },
                    // 안내를 접어 둔 홈을 열면 카드 대신 이 버튼이 카드 순서로 올라온다.
                    modifier = Modifier.testTag("stage_home_card_toggle").staggeredEnter(entrance, ENTER_CARD),
                )
            }

            StageSheet(
                visible = sheetStage != null,
                plan = plan,
                stage = lastSheet,
                onClose = onCloseSheet,
                onStartRun = onStartRun,
                onStartChallenge = onStartChallenge,
                onOpenStage = onStageTap,
                onSetNextGoal = onSetNextGoal,
                stageContent = stageSheetContent,
                // 홈은 어둠막 없이 고른 섬만 남겨 보여 준다. 시트 바깥을 누르면 닫히는 동작은 그대로다.
                scrim = {},
            )
        }
    }
}

/** 안내 칸을 위에서부터 [gap] 간격으로 쌓는다. 높이가 0인 칸(그릴 것이 없는 안내)은 간격 없이 건너뛴다. */
@Composable
private fun GuideStack(
    gap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val gapPx = gap.roundToPx()
        val tops = IntArray(placeables.size)
        var y = 0
        var stacked = false
        placeables.forEachIndexed { index, placeable ->
            if (placeable.height > 0 && stacked) y += gapPx
            tops[index] = y
            if (placeable.height > 0) {
                y += placeable.height
                stacked = true
            }
        }
        val width = constraints.constrainWidth(placeables.maxOfOrNull { it.width } ?: 0)
        layout(width, constraints.constrainHeight(y)) {
            placeables.forEachIndexed { index, placeable -> placeable.place(0, tops[index]) }
        }
    }
}

/** [GuideStack]에 [heights] 칸을 쌓았을 때 높이. 0인 칸은 간격 없이 건너뛴다. */
internal fun guideStackHeight(
    heights: List<Int>,
    gap: Int,
): Int {
    val shown = heights.filter { it > 0 }
    return shown.sum() + gap * (shown.size - 1).coerceAtLeast(0)
}

// 홈을 열 때 올라오는 순서. 위에서부터 XP·연속 줄, 요약 카드, 오프라인 배너, 섬 장면, 아래 안내 카드(접었으면 펴기 버튼), 012 카드, 내 목표 카드 순이다.
private const val ENTER_HEADER = 0
private const val ENTER_SUMMARY = 1
private const val ENTER_OFFLINE = 2
private const val ENTER_ISLANDS = 3
private const val ENTER_CARD = 4
private const val ENTER_EXTRA = 5
private const val ENTER_GOAL = 6

// 하늘길 방향(다음 단계 쪽, 오른쪽 위)의 단위 벡터. 끝에서 넘쳐 끌 때 장면을 이 반대 방향으로 민다.
private const val PATH_X = 0.8f
private const val PATH_Y = 0.6f

// 아래 안내가 차지할 수 있는 화면 높이 비율(최대, 섬 띠를 남기려고 줄일 때의 최소)
private const val BOTTOM_MAX_FRACTION = 0.6f
private const val BOTTOM_MIN_FRACTION = 0.3f

// 하늘 글자색(onSky)이 이보다 밝으면 어두운 하늘로 보고 상태 표시줄 아이콘을 흰색으로 쓴다.
private const val SKY_INK_LIGHT_LUMINANCE = 0.5f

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

/**
 * 섬 이름표는 상태 문구 없이 단계를 보인다. 지형이 다른 이웃과 설산 꼭대기는 기존 지형·정상 이름을 유지한다.
 * 지금 단계 목표는 위 요약 카드와 같아 둘째 줄을 두지 않고, 다른 단계를 둘러볼 때만 그 단계 목표를 둔다(2026-11-16).
 */
@Composable
private fun IslandLabelText(
    plan: TodayRunPlan,
    stage: Int,
    center: Int,
) {
    val current = plan.current()
    val zones = LearnRunTheme.zones
    val goal = plan.goalText(plan.goalFor(stage))
    val title =
        when {
            stage == current -> stringResource(R.string.stage_home_stage_number, stage)
            isSummit(stage) -> stringResource(R.string.stage_home_island_summit, stage)
            zoneOf(stage) != zoneOf(center) -> stringResource(R.string.stage_home_island_zone_stage, zones.forStage(stage).name, stage)
            else -> stringResource(R.string.stage_home_stage_number, stage)
        }
    Text(
        text = title,
        style = LearnRunTheme.typography.labelSmall,
        maxLines = 1,
        modifier = if (stage == current) Modifier.testTag("stage_current_stage").semantics { heading() } else Modifier,
    )
    if (stage != current) Text(text = goal, style = LearnRunTheme.typography.micro, maxLines = 1)
}

/** 오늘 남은 회차가 기록 도전이고 도전할 수 있는지. 그러면 오늘 추천은 한 단계 위다. */
private fun challengeNext(plan: TodayRunPlan) =
    nextRunKind(plan) == RunSlotKind.CHALLENGE && plan.challenge is ChallengeAvailability.Available

/** 오늘 추천 스테이지. 추천 알약의 "오늘 추천"이 가리키는 스테이지와 같다. 마스코트 동작과 전체 여정 지도의 추천 알약이 이 값을 쓴다. */
internal fun recommendedStage(plan: TodayRunPlan) = plan.current() + if (challengeNext(plan)) 1 else 0

/** 추천 알약. 안내 카드가 있으면 카드 상황에 맞는 글을 지금 섬 위에, 없으면 오늘 추천 회차 섬에 "오늘 추천"을 단다. */
@Composable
private fun pickFor(
    plan: TodayRunPlan,
    card: HomeCardKind?,
): StageIslandPick? {
    val current = plan.current()
    val challengeNext = challengeNext(plan)
    return when (card) {
        HomeCardKind.WEEK_DONE -> {
            StageIslandPick(StageIslandRole.CURRENT, stringResource(R.string.stage_home_pick_more))
        }

        HomeCardKind.NEXT_GOAL -> {
            StageIslandPick(StageIslandRole.CURRENT, stringResource(R.string.stage_home_pick_top))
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

        // 새 지형에 들어온 날도 다른 날처럼 오늘 추천을 단다. 지형 이름은 아래 카드가 알린다(2026-11-16).
        HomeCardKind.NEW_ZONE, null -> {
            StageIslandPick(
                if (challengeNext) StageIslandRole.NEXT else StageIslandRole.CURRENT,
                stringResource(R.string.stage_home_pick_today),
            )
        }
    }
}

/**
 * 하늘 위에 바로 놓이는 위 줄. 012 위 줄이 있으면 그것을, 없으면 [HomeHeader]를 그린다.
 * 012 위 줄에도 보이는 하늘의 지형 글자색을 넘긴다(S15P31E104-673). [ink]를 여기서만 읽어, 섬을 끌어 하늘이 바뀌어도
 * 홈 장면 전체가 아니라 위 줄만 다시 구성된다(S15P31E104-680).
 */
@Composable
private fun SkyTopBar(
    ink: State<Color>,
    progress: HomeProgress,
    topBarContent: @Composable (() -> Unit)?,
    modifier: Modifier,
) {
    if (topBarContent != null) {
        Box(modifier) { CompositionLocalProvider(LocalSkyContentColor provides ink.value) { topBarContent() } }
    } else {
        HomeHeader(progress, ink.value, modifier)
    }
}

/** 위 줄: 누적 XP와 연속 주. 글자는 [ink](뒤 하늘 지형의 `onSky`)로 쓴다. */
@Composable
private fun HomeHeader(
    progress: HomeProgress,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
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
            modifier = Modifier.clearAndSetSemantics { contentDescription = xpDescription },
        )
        HeaderStat(
            icon = DesignR.drawable.ic_lucide_flame,
            iconTint = colors.danger.end,
            value = stringResource(R.string.stage_home_streak_weeks, progress.streakWeeks),
            unit = stringResource(R.string.stage_home_streak_unit),
            ink = ink,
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
        Text(unit, color = ink, style = LearnRunTheme.typography.labelSmall)
    }
}

/** 요약 카드: 적정 스테이지 · 거리 · 시간 · 페이스. 목표 축 값은 그대로, 나머지는 가운데 페이스로 환산한다. 누르면 전체 여정을 연다. */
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
    // 목표에 담긴 값(늘리기의 거리, 줄이기의 목표 기록 등)은 그대로 쓰고 비어 있는 쪽만 가운데 페이스로 환산한다.
    val goal = target.goal
    val distance = goal.distanceMeters?.let { distanceText(it) } ?: kilometersText(summary.distanceKm)
    val time = (goal.durationMs ?: goal.targetTimeMs)?.let { durationText(it) } ?: minutesText(summary.minutes)
    val description = stringResource(R.string.stage_home_banner_description, stage, distance, time, pace)
    LearnRunCard(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("stage_home_banner")
                .semantics { contentDescription = description },
        // 눌림 표시가 카드 모양 밖으로 네모나게 번지지 않도록 카드의 onClick을 쓴다(S15P31E104-662).
        onClick = onClick,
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
        Text(text = value, color = valueColor, style = style, maxLines = 1, modifier = valueModifier.numberLine(style))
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
                ChallengeAvailability.AwaitingNextGoal(longBreak = false)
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
