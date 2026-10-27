package com.learnrun.core.designsystem.component.diorama

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 설정 색 아이콘 키의 면 색. 그룹마다 하나씩 정해 쓴다. */
enum class SettingsKeyTone {
    // 계정
    SLATE,

    // 목표·달리기
    PRIMARY,

    // 알림
    ORANGE,

    // 연결
    CYAN,

    // 권한·기록 안정성
    GREEN,

    // 개인정보·동의
    PURPLE,
}

// 원본 AllDSt*.dc.html의 그룹 머리 키 색. 설정 소품(SettingsObject)과 같은 그림 색이라 토큰으로 올리지 않는다.
private val slate = listOf(Color(0xFF7E89A6), Color(0xFF56607A))
private val slateLip = Color(0xFF3A4258)
private val orange = listOf(Color(0xFFFFB547), Color(0xFFF08A24))
private val orangeLip = Color(0xFFB5600E)
private val cyan = listOf(Color(0xFF4CC3E0), Color(0xFF1E9BD7))
private val cyanLip = Color(0xFF13719F)
private val green = listOf(Color(0xFF5FCB8E), Color(0xFF2F9E5B))
private val greenLip = Color(0xFF1D6E3D)
private val purple = listOf(Color(0xFF9C7BFF), Color(0xFF6A3CF0))
private val purpleLip = Color(0xFF4421B0)

// 키 한 변 대비 아이콘 크기(원본 32px 키에 17px 아이콘).
private const val ICON_RATIO = 17f / 32f

/**
 * 색 면 위에 흰 lucide 아이콘을 올린 작은 키캡. 설정 그룹 머리와 권한 행 앞에 둔다.
 * 퍼지는 그림자 없이 lip만 깔고, 모서리는 크기에 비례해 둥글린다. 장식이라 접근성 문구는 없다.
 */
@Composable
fun SettingsKey(
    @DrawableRes icon: Int,
    tone: SettingsKeyTone,
    modifier: Modifier = Modifier,
    size: Dp = LearnRunTheme.sizes.iconKey,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.iconKey
    val (face, lip) =
        when (tone) {
            SettingsKeyTone.SLATE -> Brush.linearGradient(slate) to slateLip
            SettingsKeyTone.PRIMARY -> colors.primary.brush() to colors.primaryLip
            SettingsKeyTone.ORANGE -> Brush.linearGradient(orange) to orangeLip
            SettingsKeyTone.CYAN -> Brush.linearGradient(cyan) to cyanLip
            SettingsKeyTone.GREEN -> Brush.linearGradient(green) to greenLip
            SettingsKeyTone.PURPLE -> Brush.linearGradient(purple) to purpleLip
        }
    Box(
        modifier =
            modifier
                .size(size)
                .keycap(shape, lip, LearnRunTheme.elevation.iconKey)
                .clip(shape)
                .background(face),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = colors.onAccent,
            modifier = Modifier.size(size * ICON_RATIO),
        )
    }
}

@Preview(name = "그룹 머리 여섯 색")
@Composable
private fun SettingsKeyTonesPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            SettingsKey(R.drawable.ic_lucide_user, SettingsKeyTone.SLATE)
            SettingsKey(R.drawable.ic_lucide_target, SettingsKeyTone.PRIMARY)
            SettingsKey(R.drawable.ic_lucide_bell, SettingsKeyTone.ORANGE)
            SettingsKey(R.drawable.ic_lucide_watch, SettingsKeyTone.CYAN)
            SettingsKey(R.drawable.ic_lucide_smartphone, SettingsKeyTone.GREEN)
            SettingsKey(R.drawable.ic_lucide_shield_check, SettingsKeyTone.PURPLE)
        }
    }
}

@Preview(name = "큰 키")
@Composable
private fun SettingsKeyLargePreview() {
    PreviewScreen {
        SettingsKey(R.drawable.ic_lucide_log_out, SettingsKeyTone.SLATE, size = LearnRunTheme.sizes.controlButton)
    }
}
