package com.learnrun.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.learnrun.core.designsystem.R

/** DESIGN.md `타이포그래피` 절의 글자 스타일. 모든 글자는 Noto Sans KR이고, 로그인 화면 로고 글자 "Learn Run"만 Fredoka다. */
@Immutable
data class LearnRunTypography(
    val brand: TextStyle,
    val countdown: TextStyle,
    val display: TextStyle,
    val headlineLarge: TextStyle,
    val headline: TextStyle,
    val headlineSmall: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val label: TextStyle,
    val labelSmall: TextStyle,
    val caption: TextStyle,
    val micro: TextStyle,
    val numberHero: TextStyle,
    val numberBig: TextStyle,
    val numberLarge: TextStyle,
    val numberTitle: TextStyle,
    val numberCard: TextStyle,
    val numberMedium: TextStyle,
    val numberStat: TextStyle,
    val numberSmall: TextStyle,
)

@OptIn(ExperimentalTextApi::class)
private fun variable(
    resId: Int,
    weight: FontWeight,
) = Font(resId = resId, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

internal val NotoSansKrFamily =
    FontFamily(
        variable(R.font.noto_sans_kr_variable, FontWeight.Normal),
        variable(R.font.noto_sans_kr_variable, FontWeight.Medium),
        variable(R.font.noto_sans_kr_variable, FontWeight.SemiBold),
        variable(R.font.noto_sans_kr_variable, FontWeight.Bold),
        variable(R.font.noto_sans_kr_variable, FontWeight.ExtraBold),
    )

/**
 * Compose 테마를 읽을 수 없는 그리기 코드(DrawScope 안의 [androidx.compose.ui.text.TextMeasurer] 등)에서 글자를 잴 때 쓰는 앱 글꼴.
 * 화면 코드는 [LearnRunTheme.typography]를 쓴다.
 */
val LearnRunFontFamily: FontFamily get() = NotoSansKrFamily

internal val FredokaFamily = FontFamily(variable(R.font.fredoka_variable, FontWeight.Bold))

/**
 * 한국어는 기본 줄바꿈이 글자마다 끊을 수 있어 폰 너비에 따라 "달리/기"처럼 단어 가운데서 넘어간다. 모든 글자 스타일이
 * 띄어쓰기(어절) 단위로 줄을 바꾸게 한다(`WordBreak.Phrase`, Android 13+. 그 아래 버전은 기존 줄바꿈). 본문은 [BodyLineBreak],
 * 제목·라벨처럼 짧은 글은 줄 길이도 고르게 나누는 [LineBreak.Heading]을 쓴다. DESIGN.md `타이포그래피` 절의 줄바꿈 규칙이다.
 */
internal val BodyLineBreak = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Phrase)

private fun noto(
    size: Int,
    weight: FontWeight,
    lineHeight: Float = 1.45f,
    lineBreak: LineBreak = BodyLineBreak,
    tracking: Double? = null,
) = TextStyle(
    fontFamily = NotoSansKrFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * lineHeight).sp,
    letterSpacing = tracking?.em ?: TextUnit.Unspecified,
    lineBreak = lineBreak,
)

// 제목은 굵게(Bold) 쓰고, 한글 윗부분이 잘리지 않게 줄 높이를 글자 크기의 1.3배로 둔다.
private fun heading(size: Int) = noto(size, FontWeight.Bold, lineHeight = 1.3f, lineBreak = LineBreak.Heading, tracking = -0.02)

/**
 * 시간·거리·페이스 숫자. Noto Sans KR 숫자는 굵기와 관계없이 모든 숫자 폭이 같아(고정폭) 달리는 중 숫자가 바뀌어도 줄 폭이
 * 흔들리지 않는다. 이 글꼴에는 `tnum` 기능이 없어 지금은 효과가 없지만, 나중에 글꼴을 바꿔도 고정폭 숫자를 쓰도록 남겨 둔다. 숫자 사이에 섞인 한글(단계·분)도
 * 같은 글꼴·굵기로 그려진다.
 */
private fun number(
    size: Int,
    tracking: Double = -0.04,
) = TextStyle(
    fontFamily = NotoSansKrFamily,
    fontWeight = FontWeight.ExtraBold,
    fontSize = size.sp,
    lineHeight = size.sp,
    letterSpacing = tracking.em,
    fontFeatureSettings = "tnum",
    lineBreak = LineBreak.Heading,
)

internal val DioramaTypography =
    LearnRunTypography(
        // 로그인 화면의 "Learn Run". 로고 글자처럼 둥글고 굵은 Fredoka를 앞으로 7°쯤 기울인다.
        brand =
            TextStyle(
                fontFamily = FredokaFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 46.sp,
                lineHeight = 46.sp,
                letterSpacing = (-0.02).em,
                textGeometricTransform = TextGeometricTransform(skewX = -0.12f),
            ),
        countdown =
            TextStyle(
                fontFamily = NotoSansKrFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 112.sp,
                lineHeight = 112.sp,
                letterSpacing = (-0.02).em,
                fontFeatureSettings = "tnum",
                lineBreak = LineBreak.Heading,
            ),
        display = heading(32),
        headlineLarge = heading(27),
        headline = heading(23),
        headlineSmall = heading(19),
        title = noto(16, FontWeight.Bold, lineHeight = 1.35f, lineBreak = LineBreak.Heading),
        body = noto(15, FontWeight.Medium),
        bodySmall = noto(13, FontWeight.Medium),
        label = noto(14, FontWeight.Bold, lineHeight = 1.3f, lineBreak = LineBreak.Heading),
        labelSmall = noto(12, FontWeight.Bold, lineHeight = 1.3f, lineBreak = LineBreak.Heading),
        caption = noto(12, FontWeight.Medium),
        micro = noto(11, FontWeight.Bold, lineHeight = 1.3f, lineBreak = LineBreak.Heading),
        numberHero = number(64, tracking = -0.05),
        numberBig = number(48, tracking = -0.05),
        numberLarge = number(40, tracking = -0.05),
        numberTitle = number(30),
        numberCard = number(24),
        numberMedium = number(20),
        numberStat = number(18),
        numberSmall = number(14),
    )

internal val LocalLearnRunTypography = staticCompositionLocalOf { DioramaTypography }
