package com.learnrun.core.designsystem.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

// 안드로이드 스튜디오 프리뷰에서 토큰을 한눈에 보는 카탈로그. 화면 코드에서는 쓰지 않는다.

@Composable
private fun Swatch(
    name: String,
    color: Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).background(color, LearnRunTheme.shapes.key))
        Text(name, style = LearnRunTheme.typography.micro, color = LearnRunTheme.colors.textSecondary)
    }
}

@Preview(name = "토큰 · 색", widthDp = 390, showBackground = true, backgroundColor = 0xFFF7F8FF)
@Composable
private fun ColorTokensPreview() {
    LearnRunTheme(darkTheme = false) {
        val c = LearnRunTheme.colors
        Column(Modifier.padding(LearnRunTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                Swatch("primary", c.primary.mid)
                Swatch("primaryText", c.primaryText)
                Swatch("danger", c.danger.mid)
                Swatch("success", c.success)
                Swatch("warning", c.warning)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                Swatch("slow", c.paceSlow.line)
                Swatch("inRange", c.paceInRange.line)
                Swatch("fast", c.paceFast.line)
                Swatch("cardLip", c.cardLip)
                Swatch("keyLip", c.keyLip)
            }
        }
    }
}

@Preview(name = "토큰 · 지형 10종", widthDp = 390, showBackground = true)
@Composable
private fun ZoneTokensPreview() {
    LearnRunTheme(darkTheme = false) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LearnRunTheme.zones.all.forEach { zone ->
                Row(
                    Modifier.background(zone.skyBrush()).padding(LearnRunTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(zone.name, style = LearnRunTheme.typography.headline, color = zone.onSky, modifier = Modifier.width(80.dp))
                    listOf(zone.islandTop, zone.islandLip, zone.islandSoil, zone.islandRock, zone.accent).forEach {
                        Box(Modifier.padding(end = 4.dp).size(28.dp).background(it, LearnRunTheme.shapes.circle))
                    }
                }
            }
        }
    }
}

@Preview(name = "토큰 · 글자", widthDp = 390, showBackground = true, backgroundColor = 0xFFF7F8FF)
@Composable
private fun TypographyTokensPreview() {
    LearnRunTheme(darkTheme = false) {
        val t = LearnRunTheme.typography
        Column(Modifier.padding(LearnRunTheme.spacing.lg)) {
            Text("설정", style = t.display)
            Text("6단계 · 22분 이어 달리기", style = t.headline)
            Spacer(Modifier.height(LearnRunTheme.spacing.sm))
            Text("오늘 몸 상태", style = t.title)
            Text("멈추면 기록도 잠깐 멈춰요", style = t.body, color = LearnRunTheme.colors.textSecondary)
            Text("남은 시간", style = t.label, color = LearnRunTheme.colors.textSecondary)
            Text("09:54", style = t.numberHero)
            Text("7'48\"", style = t.numberLarge, color = LearnRunTheme.colors.paceInRange.line)
        }
    }
}
