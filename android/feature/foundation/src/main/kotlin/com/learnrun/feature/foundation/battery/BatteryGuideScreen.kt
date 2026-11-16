package com.learnrun.feature.foundation.battery

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.R
import com.learnrun.feature.foundation.permission.readyTopBar
import com.learnrun.core.designsystem.R as DesignR

object BatteryGuideTestTags {
    const val OPEN_BATTERY_SETTINGS = "battery_open_settings"
    const val SAMSUNG = "battery_samsung"
    const val OPEN_APP_DETAILS = "battery_open_app_details"
    const val DONE = "battery_done"
    const val SKIP = "battery_skip"
    const val SETTINGS_UNAVAILABLE = "battery_settings_unavailable"
}

/**
 * app NavHost가 부르는 진입점. 권한 흐름 다음(FR-006)과 설정 "기록이 끊겨요"(FR-011)에서 같이 쓴다.
 * 확인이나 "나중에"를 누르면 [onFinished]로 다음 단계(005 시작 화면) 또는 이전 화면으로 보낸다.
 */
@Composable
fun BatteryGuideRoute(
    provider: PermissionStateProvider,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    manufacturer: String = Build.MANUFACTURER,
    onBack: (() -> Unit)? = null,
    fromSettings: Boolean = false,
) {
    BatteryGuideRoute(
        viewModel = viewModel { BatteryGuideViewModel(provider, manufacturer) },
        onFinished = onFinished,
        modifier = modifier,
        onBack = onBack,
        fromSettings = fromSettings,
    )
}

/** [fromSettings]면 설정에서 다시 연 것이라 아래 버튼을 "닫기"로 쓴다. 첫 실행 흐름은 "나중에"다. */
@Composable
fun BatteryGuideRoute(
    viewModel: BatteryGuideViewModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    launcherFactory: @Composable () -> BatterySettingsLauncher = { rememberBatterySettingsLauncher() },
    onBack: (() -> Unit)? = null,
    fromSettings: Boolean = false,
) {
    // 제목 "배터리 최적화가 꺼져 있어요"는 설정에서 다시 열었을 때만 쓴다. 첫 실행 흐름은 늘 같은 안내다.
    val optimizationOff = fromSettings && rememberBatteryOptimizationOff() == true
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val launcher by rememberUpdatedState(launcherFactory())
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(viewModel) {
        viewModel.launches.collect { if (!launcher.launch(it)) viewModel.onSettingsUnavailable() }
    }
    LaunchedEffect(viewModel) { viewModel.finished.collect { currentOnFinished() } }

    BatteryGuideScreen(
        samsung = state.samsung,
        finishing = state.finishing,
        settingsUnavailable = state.settingsUnavailable,
        onOpenBatterySettings = viewModel::onOpenBatterySettings,
        onOpenAppDetails = viewModel::onOpenAppDetails,
        onDone = viewModel::onDone,
        onSkip = viewModel::onSkip,
        modifier = modifier,
        onBack = onBack,
        fromSettings = fromSettings,
        optimizationOff = optimizationOff,
    )
}

/**
 * 배터리 안내 화면(Figma 212). 위에 설정 순서 3단계 카드, 삼성이면 절전 예외 앱 안내, 아래에 "설정으로 가기"와 "나중에"를 둔다.
 * "설정으로 가기"는 배터리 최적화 설정을 열고, 한 번 연 뒤에는 "설정했어요"로 바뀌어 [onDone]을 부른다.
 * 삼성 안내를 누르면 앱 정보(배터리 '제한 없음')를 연다.
 * [fromSettings]면 아래 버튼이 "닫기"이고, [optimizationOff]면(이미 최적화에서 빠짐) 제목이 "배터리 최적화가 꺼져 있어요"다.
 */
@Composable
fun BatteryGuideScreen(
    samsung: Boolean,
    finishing: Boolean,
    settingsUnavailable: Boolean,
    onOpenBatterySettings: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    fromSettings: Boolean = false,
    optimizationOff: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val stagger = LearnRunTheme.motion.staggerMillis
    var opened by rememberSaveable { mutableStateOf(false) }
    // 화면 안 뒤로 키와 시스템 뒤로가기는 같은 곳으로 간다(019 FR-010).
    if (onBack != null) BackHandler(onBack = onBack)
    FirstRunScaffold(
        scene = FirstRunScene.BATTERY,
        // NavHost가 하단 탭 없는 화면의 아래를 내비게이션 바만큼 이미 띄운다. 여기서 다시 띄우면 3버튼 내비게이션에서
        // "설정으로 가기"·"나중에" 아래가 48dp 더 빈다(2026-11-16 UI 검수).
        modifier = modifier.consumeWindowInsets(WindowInsets.navigationBars),
        topBar = onBack?.let { readyTopBar(onBack = it) },
        // 기본 아래 여백(xl + xs = 26)보다 조금 줄인다(2026-11-16 UI 검수).
        bottomBarBottomPadding = spacing.xl,
        bottomBar = {
            AnimatedContent(targetState = opened, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "batteryCta") { done ->
                if (done) {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.battery_guide_done),
                        onClick = onDone,
                        enabled = !finishing,
                        modifier = Modifier.testTag(BatteryGuideTestTags.DONE),
                    )
                } else {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.battery_guide_open_settings),
                        onClick = {
                            opened = true
                            onOpenBatterySettings()
                        },
                        enabled = !finishing,
                        leadingIcon = DesignR.drawable.ic_lucide_external_link,
                        modifier = Modifier.testTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS),
                    )
                }
            }
            // "나중에"는 글자 높이만 자리를 차지하게 하고, 48dp 터치 영역은 위아래로 겹쳐 둔다.
            val labelLineHeight = LearnRunTheme.typography.label.lineHeight
            val linkHeight = with(LocalDensity.current) { labelLineHeight.toDp() }
            Box(Modifier.padding(top = LearnRunTheme.spacing.sm).height(linkHeight), contentAlignment = Alignment.Center) {
                LearnRunTextLink(
                    text = stringResource(if (fromSettings) R.string.battery_guide_close else R.string.battery_guide_skip),
                    onClick = onSkip,
                    enabled = !finishing,
                    color = colors.textSecondary,
                    modifier = Modifier.wrapContentHeight(unbounded = true).testTag(BatteryGuideTestTags.SKIP),
                )
            }
        },
    ) {
        FirstRunHeading(
            title = stringResource(if (optimizationOff) R.string.battery_guide_title_done else R.string.battery_guide_title),
            modifier = Modifier.enterUp(),
            titleStyle = LearnRunTheme.typography.headlineLarge,
        )
        LearnRunCard(
            Modifier.fillMaxWidth().enterUp(delayMillis = stagger),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.xs),
        ) {
            BATTERY_STEPS.forEachIndexed { index, step ->
                if (index > 0) HorizontalDivider(color = colors.line)
                StepRow(number = index + 1, text = stringResource(step))
            }
        }
        if (settingsUnavailable) {
            Text(
                text = stringResource(R.string.battery_guide_settings_unavailable),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.cautionText,
                modifier = Modifier.padding(horizontal = spacing.sm).testTag(BatteryGuideTestTags.SETTINGS_UNAVAILABLE),
            )
        }
        if (samsung) {
            SamsungNote(onOpenAppDetails, Modifier.enterUp(delayMillis = stagger * 2))
        }
    }
}

private val BATTERY_STEPS = listOf(R.string.battery_guide_step_1, R.string.battery_guide_step_2, R.string.battery_guide_step_3)

/** 설정 순서 한 줄: 번호 원과 할 일. */
@Composable
private fun StepRow(
    number: Int,
    text: String,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = LearnRunTheme.sizes.secondaryButtonHeight),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(LearnRunTheme.sizes.radio)
                    .clip(LearnRunTheme.shapes.circle)
                    .background(colors.primary.brush()),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = number.toString(), style = LearnRunTheme.typography.numberSmall, color = colors.onAccent)
        }
        Text(text = text, style = LearnRunTheme.typography.body, color = colors.textPrimary)
    }
}

/** 삼성 휴대폰 안내. 누르면 앱 정보를 열어 배터리 '제한 없음'을 고르게 한다. */
@Composable
private fun SamsungNote(
    onOpenAppDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val lead = stringResource(R.string.battery_guide_samsung_lead)
    val target = stringResource(R.string.battery_guide_samsung_target)
    val note = stringResource(R.string.battery_guide_samsung_note, lead, target)
    val bold = SpanStyle(fontWeight = FontWeight.Bold, color = colors.textPrimary)
    val text =
        buildAnnotatedString {
            append(note)
            note.indexOf(lead).takeIf { it >= 0 }?.let { addStyle(bold, it, it + lead.length) }
            note.indexOf(target).takeIf { it >= 0 }?.let { addStyle(bold, it, it + target.length) }
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(BatteryGuideTestTags.SAMSUNG)
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.surfaceTint)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.battery_guide_open_app_details),
                    onClick = onOpenAppDetails,
                ).testTag(BatteryGuideTestTags.OPEN_APP_DETAILS)
                .padding(horizontal = spacing.section, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        // 아이콘을 안내 글자의 세로 가운데에 맞춘다(2026-11-16 UI 검수).
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_smartphone),
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
        Text(text = text, style = LearnRunTheme.typography.caption, color = colors.textStrong, modifier = Modifier.weight(1f))
    }
}

@Preview(name = "삼성 · 첫 실행", widthDp = 390, heightDp = 844)
@Composable
private fun BatteryGuideScreenPreview() {
    LearnRunTheme {
        BatteryGuideScreen(
            samsung = true,
            finishing = false,
            settingsUnavailable = false,
            onOpenBatterySettings = {},
            onOpenAppDetails = {},
            onDone = {},
            onSkip = {},
            onBack = {},
        )
    }
}

@Preview(name = "설정 못 엶", widthDp = 390, heightDp = 1000)
@Composable
private fun BatteryGuideUnavailablePreview() {
    LearnRunTheme {
        BatteryGuideScreen(
            samsung = false,
            finishing = false,
            settingsUnavailable = true,
            onOpenBatterySettings = {},
            onOpenAppDetails = {},
            onDone = {},
            onSkip = {},
        )
    }
}
