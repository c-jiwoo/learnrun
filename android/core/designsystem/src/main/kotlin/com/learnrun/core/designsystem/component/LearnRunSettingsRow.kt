package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 설정 행을 묶는 toy 카드. 안쪽 행은 [LearnRunSettingsRow]로 채우고 두 번째 행부터 `divider = true`를 준다. */
@Composable
fun LearnRunSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    LearnRunCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = LearnRunTheme.spacing.lg, vertical = LearnRunTheme.spacing.xxs),
        content = content,
    )
}

/** 탭 화면(설정·친구) 맨 위 머리말. 작은 설명 줄([eyebrow], 없으면 생략) 아래에 큰 제목을 둔다. */
@Composable
fun LearnRunPageHeading(
    eyebrow: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = LearnRunTheme.spacing.sm)) {
        if (eyebrow != null) Text(text = eyebrow, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong)
        Text(
            text = title,
            style = LearnRunTheme.typography.display,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs).semantics { heading() },
        )
    }
}

/** 설정 그룹 머리. 색 아이콘 키와 그룹 이름을 나란히 두고, [trailing]은 오른쪽 끝(개수·태그) 자리다. */
@Composable
fun LearnRunSettingsGroupHeader(
    title: String,
    @DrawableRes icon: Int,
    tone: SettingsKeyTone,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = LearnRunTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsKey(icon = icon, tone = tone)
        Text(
            text = title,
            // 묶음 제목이 아래 행 이름(body 15sp)보다 작지 않게 title(16sp)을 쓴다.
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.textStrong,
            modifier = textModifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** 설정 행을 누르고 있는 동안 행 뒤에 까는 면의 색. [LearnRunSettingsRow]의 `pressedFill`을 켠 행에서만 쓴다. */
enum class LearnRunSettingsRowTone {
    // 옅은 파랑(`surfaceTint`). 보통 이동 행.
    DEFAULT,

    // 옅은 주의 색(`cautionSurface`). 로그아웃·기록 초기화처럼 조심해서 누를 행.
    CAUTION,
}

/**
 * 설정 카드 안 한 줄. 제목 아래 [description]을, 오른쪽에 [value]와 [trailing](스위치 등)을 둔다.
 * [onClick]이 있으면 줄 전체를 누를 수 있고 오른쪽 끝에 꺾쇠를 보인다([chevron]으로 끌 수 있다). [leading]은 제목 앞 아이콘 키 자리다.
 * 눌림 물결은 행 둘레를 `inset` 모양으로 둥글게 감싼다.
 * [pressedFill]이면 물결 대신 누르는 동안만 [pressedTone] 색의 둥근 면을 행 뒤에 깔고 위 구분선을 숨긴다(프로필 목록).
 * 이 면은 애니메이션 없이 바로 바뀌고, 손을 올려 두기만 해서는(hover) 바뀌지 않는다.
 */
@Composable
fun LearnRunSettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    value: String? = null,
    valueColor: Color = LearnRunTheme.colors.textSecondary,
    titleColor: Color = LearnRunTheme.colors.textPrimary,
    titleBold: Boolean = false,
    descriptionColor: Color = LearnRunTheme.colors.textSecondary,
    divider: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    pressedFill: Boolean = false,
    pressedTone: LearnRunSettingsRowTone = LearnRunSettingsRowTone.DEFAULT,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    chevron: Boolean = onClick != null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    SettingsRowLayout(
        title = title,
        modifier = modifier,
        description = description,
        value = value,
        valueColor = valueColor,
        titleColor = titleColor,
        titleBold = titleBold,
        descriptionColor = descriptionColor,
        divider = divider,
        enabled = enabled,
        onClick = onClick,
        pressedTone = pressedTone,
        chevron = chevron,
        pressed = pressed && onClick != null && pressedFill,
        pressedFill = pressedFill,
        interaction = interaction,
        leading = leading,
        trailing = trailing,
    )
}

// 눌림 상태를 밖에서 받는 행 본체. 미리보기는 [pressed]를 직접 넘겨 눌린 모습을 그린다.
@Composable
private fun SettingsRowLayout(
    title: String,
    modifier: Modifier,
    description: String?,
    value: String?,
    valueColor: Color,
    titleColor: Color,
    titleBold: Boolean,
    descriptionColor: Color,
    divider: Boolean,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    pressedTone: LearnRunSettingsRowTone,
    chevron: Boolean,
    pressed: Boolean,
    pressedFill: Boolean,
    interaction: MutableInteractionSource,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val pressedColor =
        when (pressedTone) {
            LearnRunSettingsRowTone.DEFAULT -> colors.surfaceTint
            LearnRunSettingsRowTone.CAUTION -> colors.cautionSurface
        }
    val pressedShape = LearnRunTheme.shapes.iconTile
    // 눌린 면은 글자 들여쓰기보다 넓게 펼쳐 카드 안쪽 끝 가까이까지 닿게 한다. 카드 안쪽 여백(lg)보다 xxs만큼 덜 나간다.
    val pressedOutset = spacing.lg - spacing.xxs
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (pressed) {
                    Modifier.drawBehind {
                        val outset = pressedOutset.toPx()
                        val outline = pressedShape.createOutline(Size(size.width + outset * 2, size.height), layoutDirection, this)
                        translate(left = -outset) { drawOutline(outline, pressedColor) }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        // 눌림 면을 그리는 동안에는 위 구분선을 숨긴다. 자리는 그대로 둬 행 높이가 흔들리지 않게 한다.
        if (divider) HorizontalDivider(color = if (pressed) Color.Transparent else colors.line)
        // 눌림 물결은 둥근 칸 안에만 그린다. 앞 아이콘 키의 lip·그림자는 자르지 않도록 겹 칸만 자른다(S15P31E104-670).
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = LearnRunTheme.sizes.settingsRow)
                        .padding(horizontal = spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading?.invoke()
                // 원본 `.sr`의 위아래 10px. 글자 상자가 원본 줄 높이보다 커서 여백을 줄여 두 줄 행을 원본 높이(약 60)에 맞춘다.
                // 여백은 글자 쪽에만 두어 스위치 터치 영역(48)이 줄 높이를 키우지 않게 한다.
                Column(Modifier.weight(1f).padding(vertical = spacing.sm)) {
                    Text(
                        text = title,
                        style = LearnRunTheme.typography.body.let { if (titleBold) it.copy(fontWeight = FontWeight.Bold) else it },
                        color = if (enabled) titleColor else colors.textDisabled,
                    )
                    if (description != null) {
                        Text(text = description, style = LearnRunTheme.typography.caption, color = descriptionColor)
                    }
                }
                if (value != null) {
                    Text(text = value, style = LearnRunTheme.typography.labelSmall, color = valueColor)
                }
                trailing?.invoke()
                if (chevron) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_chevron_right),
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                }
            }
            // 눌림 면을 쓰는 행은 물결을 그리지 않는다.
            if (onClick != null && !pressedFill) ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
        }
    }
}

@Preview(name = "그룹 · 이동 행과 스위치 행")
@Composable
private fun LearnRunSettingsGroupPreview() {
    PreviewScreen {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunSettingsGroupHeader("목표·달리기", R.drawable.ic_lucide_target, SettingsKeyTone.PRIMARY)
            LearnRunSettingsCard {
                LearnRunSettingsRow("목표·주간 빈도", value = "주 3회", onClick = {})
                LearnRunSettingsRow("실력 측정", description = "온보딩 때와 같은 방식으로 다시 재요", divider = true, onClick = {})
                LearnRunSettingsRow(
                    "음성 안내",
                    description = "1km마다 구간 페이스와 상태를 알려 줘요",
                    divider = true,
                    trailing = { LearnRunSwitch(checked = true, onCheckedChange = {}) },
                )
            }
        }
    }
}

@Preview(name = "동작 행 · 꺾쇠 없음")
@Composable
private fun LearnRunSettingsRowActionPreview() {
    PreviewScreen {
        LearnRunSettingsCard {
            LearnRunSettingsRow("내 정보", onClick = {})
            LearnRunSettingsRow(
                "로그아웃",
                titleColor = LearnRunTheme.colors.cautionText,
                divider = true,
                onClick = {},
                chevron = false,
                leading = { SettingsKey(R.drawable.ic_lucide_bell, SettingsKeyTone.ORANGE) },
            )
        }
    }
}

@Preview(name = "눌림 면 · 누르는 중 · 기본/주의")
@Composable
private fun LearnRunSettingsRowPressedPreview() {
    PreviewScreen {
        LearnRunSettingsCard {
            LearnRunSettingsRow("닉네임", value = "지윤", onClick = {}, pressedFill = true)
            PreviewPressedRow("키·몸무게", value = "165cm · 55kg", tone = LearnRunSettingsRowTone.DEFAULT)
            LearnRunSettingsRow("생년월일", value = "2000년 1월 1일", divider = true, onClick = {}, pressedFill = true)
        }
        LearnRunSettingsCard {
            LearnRunSettingsRow("로그아웃", onClick = {}, pressedFill = true, chevron = false)
            PreviewPressedRow("기록 초기화", value = null, tone = LearnRunSettingsRowTone.CAUTION)
        }
    }
}

// 미리보기에서 손가락을 올린 모습을 그리려고 눌림 상태를 고정한 행.
@Composable
private fun PreviewPressedRow(
    title: String,
    value: String?,
    tone: LearnRunSettingsRowTone,
) {
    val caution = tone == LearnRunSettingsRowTone.CAUTION
    SettingsRowLayout(
        title = title,
        modifier = Modifier,
        description = null,
        value = value,
        valueColor = LearnRunTheme.colors.textSecondary,
        titleColor = if (caution) LearnRunTheme.colors.cautionText else LearnRunTheme.colors.textPrimary,
        titleBold = false,
        descriptionColor = LearnRunTheme.colors.textSecondary,
        divider = true,
        enabled = true,
        onClick = {},
        pressedTone = tone,
        chevron = !caution,
        pressed = true,
        pressedFill = true,
        interaction = remember { MutableInteractionSource() },
        leading = null,
        trailing = null,
    )
}

@Preview(name = "앞 아이콘 키 · 상태 값")
@Composable
private fun LearnRunSettingsRowLeadingPreview() {
    PreviewScreen {
        LearnRunSettingsCard {
            LearnRunSettingsRow(
                "위치",
                titleBold = true,
                description = "항상 허용",
                value = "허용",
                valueColor = LearnRunTheme.colors.successText,
                leading = { SettingsKey(R.drawable.ic_lucide_map_pin, SettingsKeyTone.GREEN) },
            )
            LearnRunSettingsRow(
                "알림",
                titleBold = true,
                description = "달리기 알림을 받을 수 없어요.",
                value = "허용 안 함",
                valueColor = LearnRunTheme.colors.cautionText,
                divider = true,
                leading = { SettingsKey(R.drawable.ic_lucide_bell, SettingsKeyTone.ORANGE) },
            )
        }
    }
}

@Preview(name = "탭 화면 머리말")
@Composable
private fun LearnRunPageHeadingPreview() {
    PreviewScreen { LearnRunPageHeading(eyebrow = "같이 달리는 사람들", title = "친구") }
}

@Preview(name = "탭 화면 머리말 · 설명 줄 없음")
@Composable
private fun LearnRunPageHeadingNoEyebrowPreview() {
    PreviewScreen { LearnRunPageHeading(eyebrow = null, title = "설정") }
}

@Preview(name = "그룹 머리 · 오른쪽 개수 · 작은 아바타 행")
@Composable
private fun LearnRunSettingsGroupTrailingPreview() {
    PreviewScreen {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunSettingsGroupHeader(
                "친구 목록",
                R.drawable.ic_lucide_users,
                SettingsKeyTone.GREEN,
                trailing = { Text("3/50명", style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textSecondary) },
            )
            LearnRunSettingsCard {
                LearnRunSettingsRow("숲길산책", titleBold = true, leading = { LearnRunAvatar("숲", compact = true) })
                LearnRunSettingsRow("바다보러가자", titleBold = true, divider = true, leading = { LearnRunAvatar("바", compact = true) })
            }
        }
    }
}
