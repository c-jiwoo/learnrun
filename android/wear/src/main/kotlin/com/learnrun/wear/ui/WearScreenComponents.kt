package com.learnrun.wear.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text

/** PNG 워치 시안의 공용 토큰. 휴대폰용 디오라마 UI와 측정 로직은 담당하지 않는다. */
internal object WearScreenTokens {
    val backgroundTop = Color(0xFF242A40)
    val backgroundBottom = Color(0xFF080B16)
    val text = Color.White
    val secondary = Color(0xFFB8C0DC)
    val disabled = Color(0xFF858997)
    val surface = Color(0xFF292D3D)
    val primaryStart = Color(0xFF484FFF)
    val primaryEnd = Color(0xFF704BFF)
    val pace = Color(0xFF8097FF)
    val heart = Color(0xFFFF609C)
    val success = Color(0xFF30D99A)
    val warning = Color(0xFFFFAD45)
    val ring = Color(0xFF343A50)
    val gap = 8.dp
    val smallGap = 4.dp
    val horizontal = 24.dp
    val vertical = 28.dp

    // 스크롤 내용 아래 여백. 원형 화면은 아래쪽 폭이 좁아 마지막 버튼이 끝까지 올라와도 양끝이 잘렸다(S15P31E104-600).
    val bottom = 48.dp

    // 어절 단위 줄바꿈(WordBreak.Phrase)은 API 33부터 동작한다. 그보다 낮은 기기에서는 Balanced만 걸리면 낱말 중간에서 더 끊길 수 있어 원래 줄바꿈을 그대로 쓴다.
    // Phrase는 글의 locale이 한국어일 때만 동작해서, 앱 문구가 한국어뿐인 점에 맞춰 기기 언어와 상관없이 ko로 둔다.
    val lineBreak: TextStyle? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            TextStyle(
                lineBreak = LineBreak(LineBreak.Strategy.Balanced, LineBreak.Strictness.Strict, LineBreak.WordBreak.Phrase),
                localeList = LocaleList("ko"),
            )
        } else {
            null
        }
    val ringInset = 8.dp
    val ringStroke = 5.dp
    val buttonHeight = 48.dp
    val buttonWidthFraction = 0.8f
    val largeIcon = 24.dp
    val title = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val body = TextStyle(fontSize = 11.sp)
    val number = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val goal = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val timer = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val heartNumber = TextStyle(fontSize = 46.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
}

/** 원형 화면의 테두리와 콘텐츠를 분리해 스크롤해도 링은 화면에 고정한다. */
@Composable
internal fun WearScreenFrame(
    progress: Float? = null,
    accent: Color = WearScreenTokens.primaryStart,
    controls: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(WearScreenTokens.backgroundTop, WearScreenTokens.backgroundBottom)),
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (progress != null) {
            Canvas(Modifier.fillMaxSize().padding(WearScreenTokens.ringInset)) {
                val stroke = WearScreenTokens.ringStroke.toPx()
                val diameter = size.minDimension - stroke
                val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
                val arcSize = Size(diameter, diameter)
                drawArc(WearScreenTokens.ring, -90f, 360f, false, origin, arcSize, style = Stroke(stroke))
                if (progress > 0f) {
                    drawArc(
                        accent,
                        -90f,
                        progress.coerceIn(0f, 1f) * 360f,
                        false,
                        origin,
                        arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
        }
        if (controls != null) {
            // 정보가 길어져도 조작부 높이를 먼저 확보해 스크롤 없이 누를 수 있게 한다.
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = WearScreenTokens.horizontal, vertical = WearScreenTokens.vertical),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(WearScreenTokens.smallGap, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = content,
                )
                Spacer(Modifier.height(WearScreenTokens.gap))
                controls()
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = WearScreenTokens.horizontal,
                            end = WearScreenTokens.horizontal,
                            top = WearScreenTokens.vertical,
                            bottom = WearScreenTokens.bottom,
                        ),
                verticalArrangement = Arrangement.spacedBy(WearScreenTokens.smallGap, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
}

@Composable
internal fun WearLabel(
    text: String,
    style: TextStyle = WearScreenTokens.body,
    color: Color = WearScreenTokens.secondary,
    modifier: Modifier = Modifier,
) {
    // 원형 화면에서 "보내 / 요"처럼 한두 글자만 다음 줄로 넘어가거나 낱말 중간에서 끊기지 않게, 어절 단위로 줄을 바꾸고 줄 길이를 고르게 한다(S15P31E104-600).
    Text(
        text,
        modifier = modifier,
        color = color,
        style = WearScreenTokens.lineBreak?.let(style::merge) ?: style,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun WearActionButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = true,
) {
    val background =
        if (primary && enabled) {
            Brush.linearGradient(listOf(WearScreenTokens.primaryStart, WearScreenTokens.primaryEnd))
        } else {
            Brush.linearGradient(listOf(WearScreenTokens.surface, WearScreenTokens.surface))
        }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier
                .fillMaxWidth(WearScreenTokens.buttonWidthFraction)
                .heightIn(min = WearScreenTokens.buttonHeight)
                .background(background, CircleShape),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
    ) {
        // 버튼 안 줄은 글자 폭만큼만 잡혀 왼쪽에 붙었다. 줄을 버튼 폭만큼 채워 글자를 가운데에 둔다(S15P31E104-592).
        WearLabel(
            label,
            WearScreenTokens.title,
            if (enabled) WearScreenTokens.text else WearScreenTokens.disabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun WearSymbol(
    icon: Int,
    tint: Color,
) {
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(WearScreenTokens.largeIcon))
}

@Composable
internal fun WearControlButton(
    icon: Int,
    label: String,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(WearScreenTokens.buttonHeight),
        colors = ButtonDefaults.buttonColors(containerColor = if (primary) WearScreenTokens.primaryStart else WearScreenTokens.surface),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            tint = WearScreenTokens.text,
            modifier = Modifier.size(WearScreenTokens.largeIcon),
        )
    }
}
