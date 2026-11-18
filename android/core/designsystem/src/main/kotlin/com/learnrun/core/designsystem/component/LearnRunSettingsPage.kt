package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.diorama.SettingsObject
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme

// 설정 하위 화면(AllDSt*.dc.html)이 같이 쓰는 틀과 작은 부품. 메인 설정 화면의 행·카드는 LearnRunSettingsRow.kt에 있다.

// 바탕 그라데이션 색이 바뀌는 높이. 원본은 화면 길이와 상관없이 위 280px까지 옅은 파랑, 그 아래로 흰색이다.
private val BACKDROP_MID = 280.dp

// 따뜻한 바탕(알림 켜짐)의 가운데 색. 주의 바탕과 흰 면의 중간이다.
private const val WARM_MID_MIX = 0.5f

/** 설정 화면 바탕. 위는 옅은 파랑(따뜻하면 옅은 주황)에서 아래로 흰색이 된다. */
@Composable
fun Modifier.settingsBackdrop(warm: Boolean = false): Modifier {
    val colors = LearnRunTheme.colors
    val top = if (warm) colors.warningBackground else colors.surfaceTint
    val mid = if (warm) lerp(colors.warningBackground, colors.surface, WARM_MID_MIX) else colors.screen
    val bottom = colors.surface
    return drawBehind {
        val stop = (BACKDROP_MID.toPx() / size.height).coerceIn(0f, 1f)
        drawRect(Brush.verticalGradient(0f to top, stop to mid, 1f to bottom))
    }
}

/**
 * 설정 하위 화면 틀. 맨 위에 뒤로 키와 제목, 그 아래 머리 소품([headerObject]), 내용 카드를 쌓는다.
 * [onBack]이 null이면 뒤로 키 없이 제목만 둔다. [bottomBar]는 페이지 맨 아래 주요 버튼 자리로, 내용과 함께 스크롤된다.
 * 내용이 짧으면 화면 아래 끝에 놓이고, 길면 내용 끝까지 스크롤해야 보인다.
 * [overlay]는 시트처럼 화면 전체를 덮는 맨 위 레이어다. [backButtonModifier]는 뒤로 키에 붙는다(test tag 등). 내용은 처음 그릴 때 아래에서 올라온다.
 */
@Composable
fun LearnRunSettingsPage(
    title: String,
    onBack: (() -> Unit)?,
    backContentDescription: String,
    modifier: Modifier = Modifier,
    headerObject: SettingsObjectKind? = null,
    warm: Boolean = false,
    bottomBar: (@Composable () -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    backButtonModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    BoxWithConstraints(modifier.fillMaxSize().settingsBackdrop(warm)) {
        val viewportHeight = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // 최소 높이를 화면 높이로 잡아, 내용이 짧을 때도 아래 버튼이 화면 끝에 놓이게 한다.
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        // 바탕은 상태 표시줄·내비게이션 바 뒤까지 칠하고 내용만 두 바를 피한다(S15P31E104-676).
                        .windowInsetsPadding(LearnRunTopBarDefaults.pageTopInsets)
                        .navigationBarsPadding()
                        .padding(bottom = spacing.xxl),
            ) {
                LearnRunSettingsTitle(
                    title = title,
                    onBack = onBack,
                    backContentDescription = backContentDescription,
                    backButtonModifier = backButtonModifier,
                )
                if (headerObject != null) {
                    LearnRunSettingsHeaderObject(headerObject, Modifier.padding(top = spacing.xxs).enterUp())
                }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.screenHorizontal)
                            .padding(top = if (headerObject != null) spacing.sm else spacing.xxl)
                            .enterUp(delayMillis = LearnRunTheme.motion.staggerMillis),
                    verticalArrangement = Arrangement.spacedBy(spacing.section),
                    content = content,
                )
                if (bottomBar != null) {
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.fillMaxWidth().padding(horizontal = spacing.xl).padding(top = spacing.section)) {
                        bottomBar()
                    }
                }
            }
        }
        overlay()
    }
}

/** 뒤로 키와 화면 제목. [onBack]이 없으면 제목만 둔다. */
@Composable
fun LearnRunSettingsTitle(
    title: String,
    onBack: (() -> Unit)?,
    backContentDescription: String,
    modifier: Modifier = Modifier,
    backButtonModifier: Modifier = Modifier,
) {
    if (onBack != null) {
        LearnRunTopBar(
            title = title,
            onBack = onBack,
            backContentDescription = backContentDescription,
            modifier = modifier,
            backButtonModifier = backButtonModifier,
        )
    } else {
        Text(
            text = title,
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier =
                modifier
                    .padding(horizontal = LearnRunTheme.spacing.xl)
                    .heightIn(min = LearnRunTheme.sizes.roundButton)
                    .semantics { heading() },
        )
    }
}

/** 머리 소품 칸. `settingsHeader` 높이 가운데에 `settingsObject` 크기 소품을 세우고 천천히 떠 있게 한다. */
@Composable
fun LearnRunSettingsHeaderObject(
    kind: SettingsObjectKind,
    modifier: Modifier = Modifier,
) {
    val sizes = LearnRunTheme.sizes
    Box(modifier.fillMaxWidth().height(sizes.settingsHeader), contentAlignment = Alignment.Center) {
        // 원본 소품은 칸 가운데보다 조금 아래(카드 쪽)에 놓이고, 가로로는 조금 오른쪽(권한 소품만 조금 왼쪽)으로 비켜 있다.
        val spacing = LearnRunTheme.spacing
        SettingsObject(
            kind = kind,
            size = sizes.settingsObject,
            modifier = Modifier.offset(x = if (kind is SettingsObjectKind.Perm) -spacing.xxs else spacing.xs, y = spacing.xs).floating(),
        )
    }
}

enum class LearnRunNoteTone {
    INFO,
    WARNING,
}

/**
 * 원본 `.note`. 아이콘과 짧은 안내를 옅은 면에 둔다. [extra]는 안내 아래 버튼 자리다.
 * [centerIcon]이 true면 아이콘을 글자 영역의 세로 가운데에 둔다(설정 목표·주간 빈도의 적용 시점 안내, 2026-11-16).
 * 기본은 아이콘을 첫 줄에 맞춘다.
 */
@Composable
fun LearnRunSettingsNote(
    text: AnnotatedString,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tone: LearnRunNoteTone = LearnRunNoteTone.INFO,
    title: String? = null,
    textModifier: Modifier = Modifier,
    centerIcon: Boolean = false,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val (background, content) =
        when (tone) {
            LearnRunNoteTone.INFO -> colors.surfaceTint to colors.infoText
            LearnRunNoteTone.WARNING -> colors.warningBackground to colors.warningText
        }
    val lip = if (tone == LearnRunNoteTone.INFO) colors.cardLip else colors.warningLip
    val shape = LearnRunTheme.shapes.inset
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                // 아래에 얇은 lip을 깐다.
                .clip(shape)
                .background(lip)
                .padding(bottom = LearnRunTheme.elevation.option.lip)
                .clip(shape)
                .background(background)
                // lip 높이만큼 아래 여백을 줄여 전체 높이는 원본 그대로 둔다.
                .padding(start = spacing.section, end = spacing.section, top = spacing.md, bottom = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = if (centerIcon) Alignment.CenterVertically else Alignment.Top,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = content,
            modifier =
                Modifier
                    .then(if (centerIcon) Modifier else Modifier.padding(top = spacing.xxs))
                    .size(LearnRunTheme.sizes.icon),
        )
        Column(Modifier.weight(1f)) {
            if (title != null) Text(text = title, style = LearnRunTheme.typography.label, color = content)
            Text(text = text, style = LearnRunTheme.typography.bodySmall, color = content, modifier = textModifier)
            extra?.invoke(this)
        }
    }
}

enum class LearnRunPillTone {
    // 검은 면에 흰 글자. 아바타 옆 지형·단계 표시.
    INVERSE,

    // 옅은 파랑 면에 파랑 글자. 입력 출처 같은 정보.
    INFO,

    // 옅은 회색 면에 회색 글자. 필수·선택 같은 작은 표시.
    MUTED,

    // 흰 면에 회색 테두리, 진한 글자. 기록 초기화 시트에서 지울 항목을 늘어놓는 태그.
    SURFACE,

    // 흰 면에 주의 색 테두리, 진한 글자. SURFACE와 같이 쓰되 되돌릴 수 없는 항목을 짚는다.
    SURFACE_CAUTION,
}

/**
 * 작은 알약 표시. 상태를 알리는 [LearnRunTag]와 달리 점·lip 없이 납작하다. [small]이면 이름 옆에 붙는 작은 크기다.
 * 흰 면 톤([LearnRunPillTone.SURFACE]·[LearnRunPillTone.SURFACE_CAUTION])은 얇은 테두리를 두르고 본문보다 작은 글자(`bodySmall`)를 쓴다.
 */
@Composable
fun LearnRunPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: LearnRunPillTone = LearnRunPillTone.MUTED,
    small: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val (background, content) =
        when (tone) {
            LearnRunPillTone.INVERSE -> colors.inverseSurface to colors.onAccent
            LearnRunPillTone.INFO -> colors.surfaceTint to colors.primaryText
            LearnRunPillTone.MUTED -> colors.surfaceSunken to colors.textSecondary
            LearnRunPillTone.SURFACE, LearnRunPillTone.SURFACE_CAUTION -> colors.surface to colors.textStrong
        }
    val border =
        when (tone) {
            LearnRunPillTone.SURFACE -> colors.cardLip
            LearnRunPillTone.SURFACE_CAUTION -> colors.cautionLip
            else -> null
        }
    val shape = LearnRunTheme.shapes.pill
    val style =
        when {
            small -> LearnRunTheme.typography.micro
            border != null -> LearnRunTheme.typography.bodySmall
            else -> LearnRunTheme.typography.labelSmall
        }
    Text(
        text = text,
        style = style,
        color = content,
        maxLines = 1,
        modifier =
            modifier
                .clip(shape)
                .background(background)
                .then(if (border != null) Modifier.border(LearnRunTheme.sizes.tagBorder, border, shape) else Modifier)
                .padding(horizontal = if (small) spacing.xs else spacing.md)
                // 작은 알약은 위아래 여백 없이 글자 높이만 쓴다. 흰 면 알약은 테두리 안이 답답하지 않게 조금 더 띄운다.
                .then(
                    when {
                        small -> Modifier
                        border != null -> Modifier.padding(vertical = spacing.xs)
                        else -> Modifier.padding(vertical = spacing.xxs)
                    },
                ),
    )
}

/**
 * 이니셜 아바타. 주요 그라데이션 원 키캡에 첫 글자를 쓴다. 장식이라 이름은 옆 글자로 따로 알린다.
 * [compact]면 목록 행에 넣는 작은 크기(`avatarSmall`)로, 퍼지는 그림자 없이 lip만 둔다.
 * [image]가 있으면(019 프로필 사진) 같은 원 키캡 안을 사진으로 채우고 첫 글자는 그리지 않는다.
 * [onClick]이 있으면 원 안을 누르는 버튼이 되고 [onClickLabel]을 읽어 준다.
 * [large]면 프로필 화면 머리의 큰 크기(`avatarLarge`)로 그리고 첫 글자도 그만큼 키운다. [compact]와 같이 주면 [compact]를 따른다.
 * 사진 바꾸기를 알리려면 쓰는 쪽에서 [LearnRunAvatarCameraBadge]를 오른쪽 아래에 겹쳐 둔다.
 */
@Composable
fun LearnRunAvatar(
    initial: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    image: ImageBitmap? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    large: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val shape = LearnRunTheme.shapes.circle
    val size =
        when {
            compact -> sizes.avatarSmall
            large -> sizes.avatarLarge
            else -> sizes.avatar
        }
    val initialStyle =
        when {
            compact -> LearnRunTheme.typography.headlineSmall
            large -> LearnRunTheme.typography.numberLarge
            else -> LearnRunTheme.typography.display
        }
    Box(
        modifier =
            modifier
                .size(size)
                .keycap(shape, colors.primaryLip, if (compact) LearnRunTheme.elevation.iconKey else LearnRunTheme.elevation.primary)
                .clip(shape)
                .then(
                    if (onClick !=
                        null
                    ) {
                        Modifier.clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).background(colors.primary.brush()),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                text = initial,
                style = initialStyle,
                color = colors.onAccent,
            )
        }
    }
}

/**
 * 프로필 사진을 바꿀 수 있다는 표시. 흰 원 키캡 가운데에 카메라 아이콘을 둔다.
 * 장식이라 읽어 주지 않는다. 쓰는 쪽이 [LearnRunAvatar] 오른쪽 아래에 겹쳐 두고, 누르는 동작은 아바타 쪽에 단다.
 */
@Composable
fun LearnRunAvatarCameraBadge(modifier: Modifier = Modifier) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.circle
    Box(
        modifier =
            modifier
                .size(LearnRunTheme.sizes.avatarBadge)
                .keycap(shape, colors.keyLip, LearnRunTheme.elevation.option)
                .clip(shape)
                .background(colors.surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lucide_camera),
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
    }
}

/**
 * 흰 키 하나로 고르는 선택(요일·주간 횟수·목표 종류). 고르면 주요 색 키가 눌린 채로 내려앉고, [error]면 주의 색 테두리를 두른다.
 * [content] 안 글자와 아이콘은 `LocalContentColor`를 따르면 고른 상태에 맞는 색이 된다.
 * [checkbox]면 여러 개를 고르는 칸(요일)이고, 아니면 하나만 고르는 칸이다.
 * [muted]는 선택을 유지한 채 쉬는 상태의 색이다. 다시 켜기 위해 누를 수 있어 [enabled]와 구분한다.
 */
@Composable
fun LearnRunToggleKey(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    error: Boolean = false,
    checkbox: Boolean = false,
    enabled: Boolean = true,
    muted: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = if (large) LearnRunTheme.shapes.key else LearnRunTheme.shapes.segmentOption
    val rest = if (large) elevation.choice else elevation.key
    val down = rest.copy(lip = rest.pressedLip, shadowColor = elevation.optionPrimary.shadowColor)
    val fraction by animateFloatAsState(if (selected) 1f else 0f, LearnRunTheme.motion.short.tween(), label = "toggleKey")
    val keycap = lerpKeycap(rest, down, fraction)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (pressed && enabled) LearnRunTheme.motion.pressScale else 1f,
        LearnRunTheme.motion.press.tween(),
        label = "toggleKeyPress",
    )
    val contentColor =
        if (muted) {
            colors.textDisabled
        } else if (selected) {
            colors.onAccent
        } else {
            colors.textStrong
        }
    val lipColor = if (muted) colors.keyDisabledLip else lerp(if (error) colors.warningLip else colors.keyLip, colors.primaryLip, fraction)
    val background =
        if (muted) {
            SolidColor(if (selected) colors.keyDisabled else colors.surfaceSunken)
        } else if (selected) {
            colors.primary.brush()
        } else {
            SolidColor(colors.surface)
        }
    Row(
        modifier =
            modifier
                .graphicsLayer {
                    translationY = (rest.lip - keycap.lip).toPx()
                    scaleX = press
                    scaleY = press
                }.keycap(shape, lipColor, keycap)
                .clip(shape)
                .background(background)
                .then(
                    if (error &&
                        !selected
                    ) {
                        Modifier.border(LearnRunTheme.sizes.selectionBorder, colors.danger.start, shape)
                    } else {
                        Modifier
                    },
                ).selectable(
                    selected = selected,
                    enabled = enabled,
                    role = if (checkbox) Role.Checkbox else Role.RadioButton,
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                ).heightIn(min = if (large) LearnRunTheme.sizes.choiceTile else LearnRunTheme.sizes.touchTarget)
                .padding(horizontal = LearnRunTheme.spacing.md),
        horizontalArrangement =
            Arrangement.spacedBy(
                LearnRunTheme.spacing.sm,
                if (large) Alignment.Start else Alignment.CenterHorizontally,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

/** 흰 보조 키에 주의 색 글자(삭제 계속하기·권한 허용하기). [compact]면 글자 길이만큼만 넓다. */
@Composable
fun LearnRunCautionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (pressed) LearnRunTheme.motion.pressScale else 1f,
        LearnRunTheme.motion.press.tween(),
        label = "cautionPress",
    )
    Box(
        modifier =
            modifier
                .then(if (compact) Modifier else Modifier.fillMaxWidth())
                .heightIn(min = if (compact) LearnRunTheme.sizes.touchTarget else LearnRunTheme.sizes.secondaryButtonHeight)
                .graphicsLayer {
                    scaleX = press
                    scaleY = press
                }.keycap(shape, colors.cautionLip, LearnRunTheme.elevation.key)
                .clip(shape)
                .background(colors.surface)
                .selectable(selected = false, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                .padding(horizontal = LearnRunTheme.spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = LearnRunTheme.typography.label, color = colors.cautionText)
    }
}

@Preview(name = "설정 하위 화면 틀", heightDp = 640)
@Composable
private fun LearnRunSettingsPagePreview() {
    LearnRunTheme {
        LearnRunSettingsPage(
            title = "동의 관리",
            onBack = {},
            backContentDescription = "설정으로 돌아가기",
            headerObject = SettingsObjectKind.Shield,
        ) {
            LearnRunSettingsNote(text = AnnotatedString("고른 요일 수는 주간 빈도와 달라도 돼요."), icon = R.drawable.ic_lucide_info)
            LearnRunSettingsNote(text = AnnotatedString("바꾸면 11월 23일(월)부터 적용돼요"), icon = R.drawable.ic_lucide_clock, centerIcon = true)
            LearnRunSettingsNote(
                text = AnnotatedString("켜 둔 요일이 와도 알림을 보낼 수 없어요."),
                icon = R.drawable.ic_lucide_bell_off,
                tone = LearnRunNoteTone.WARNING,
                title = "알림 권한이 꺼져 있어요",
            )
        }
    }
}

@Preview(name = "알약 · 아바타 · 주의 버튼")
@Composable
private fun LearnRunSettingsPartsPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            LearnRunAvatar("지")
            LearnRunAvatar("지", image = previewAvatarImage())
            LearnRunPill("강변 · 5단계", tone = LearnRunPillTone.INVERSE)
            LearnRunPill("직접 입력 · 10월 18일", tone = LearnRunPillTone.INFO)
            LearnRunPill("필수", small = true)
        }
        LearnRunCautionButton("삭제 계속하기", onClick = {})
        LearnRunCautionButton("휴대폰 설정에서 허용하기", onClick = {}, compact = true)
    }
}

// 미리보기용 사진. 두 색으로 칠한 작은 비트맵이다.
@Composable
private fun previewAvatarImage(): ImageBitmap {
    val colors = LearnRunTheme.colors
    return remember(colors) {
        ImageBitmap(PREVIEW_AVATAR_PX, PREVIEW_AVATAR_PX).also { bitmap ->
            val canvas = Canvas(bitmap)
            val size = PREVIEW_AVATAR_PX.toFloat()
            canvas.drawRect(0f, 0f, size, size, Paint().apply { color = colors.warningBackground })
            canvas.drawCircle(Offset(size / 2, size), size / 2, Paint().apply { color = colors.success })
        }
    }
}

private const val PREVIEW_AVATAR_PX = 64

@Preview(name = "큰 아바타 · 카메라 배지 · 이니셜/사진")
@Composable
private fun LearnRunAvatarLargePreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl), verticalAlignment = Alignment.CenterVertically) {
            Box {
                LearnRunAvatar("지", large = true, onClick = {})
                LearnRunAvatarCameraBadge(Modifier.align(Alignment.BottomEnd))
            }
            Box {
                LearnRunAvatar("지", large = true, image = previewAvatarImage(), onClick = {})
                LearnRunAvatarCameraBadge(Modifier.align(Alignment.BottomEnd))
            }
            LearnRunAvatar("지")
            LearnRunAvatar("지", compact = true)
        }
    }
}

@Preview(name = "흰 알약 · 기본/주의")
@Composable
private fun LearnRunPillSurfacePreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
            LearnRunPill("러닝 기록", tone = LearnRunPillTone.SURFACE)
            LearnRunPill("주간 리포트", tone = LearnRunPillTone.SURFACE)
            LearnRunPill("스테이지 진행", tone = LearnRunPillTone.SURFACE_CAUTION)
        }
    }
}

@Preview(name = "선택 키 · 고름/안 고름/오류")
@Composable
private fun LearnRunToggleKeyPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
            listOf(false, true).forEach { selected ->
                LearnRunToggleKey(selected = selected, onClick = {}, muted = true, checkbox = true) { Text("월") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
            listOf("월" to false, "화" to true, "수" to false).forEach { (day, on) ->
                LearnRunToggleKey(selected = on, onClick = {}, modifier = Modifier.weight(1f), checkbox = true) { Text(day) }
            }
            LearnRunToggleKey(selected = false, onClick = {}, modifier = Modifier.weight(1f), error = true, checkbox = true) { Text("목") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            LearnRunToggleKey(selected = true, onClick = {}, modifier = Modifier.weight(1f), large = true) {
                Icon(
                    painterResource(R.drawable.ic_lucide_timer),
                    contentDescription = null,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
                Text("시간", style = LearnRunTheme.typography.label)
            }
            LearnRunToggleKey(selected = false, onClick = {}, modifier = Modifier.weight(1f), large = true) {
                Icon(
                    painterResource(R.drawable.ic_lucide_route),
                    contentDescription = null,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
                Text("거리", style = LearnRunTheme.typography.label)
            }
        }
    }
}
