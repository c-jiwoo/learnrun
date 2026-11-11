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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.learnrun.core.designsystem.R

/** DESIGN.md `타이포그래피` 절의 글자 스타일. 제목은 Jua, 본문은 Noto Sans KR, 숫자는 Manrope, 영문 서비스 이름은 Fredoka다. */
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
        variable(R.font.noto_sans_kr_variable, FontWeight.Bold),
    )

internal val ManropeFamily = FontFamily(variable(R.font.manrope_variable, FontWeight.ExtraBold))

internal val JuaFamily = FontFamily(Font(R.font.jua_regular, FontWeight.Normal))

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
) = TextStyle(
    fontFamily = NotoSansKrFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * lineHeight).sp,
    lineBreak = lineBreak,
)

// 달리는 중 숫자가 바뀌어도 폭이 흔들리지 않게 고정폭 숫자를 쓴다.
private fun number(
    size: Int,
    tracking: Double = -0.04,
) = TextStyle(
    fontFamily = ManropeFamily,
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
                fontFamily = JuaFamily,
                fontSize = 112.sp,
                lineHeight = 112.sp,
                letterSpacing = (-0.01).em,
                lineBreak = LineBreak.Heading,
            ),
        display =
            TextStyle(
                fontFamily = JuaFamily,
                fontSize = 32.sp,
                lineHeight = 38.sp,
                letterSpacing = (-0.01).em,
                lineBreak = LineBreak.Heading,
            ),
        headlineLarge =
            TextStyle(
                fontFamily = JuaFamily,
                fontSize = 27.sp,
                lineHeight = 32.sp,
                letterSpacing = (-0.01).em,
                lineBreak = LineBreak.Heading,
            ),
        headline =
            TextStyle(
                fontFamily = JuaFamily,
                fontSize = 23.sp,
                lineHeight = 27.sp,
                letterSpacing = (-0.01).em,
                lineBreak = LineBreak.Heading,
            ),
        headlineSmall =
            TextStyle(
                fontFamily = JuaFamily,
                fontSize = 19.sp,
                lineHeight = 22.sp,
                letterSpacing = (-0.01).em,
                lineBreak = LineBreak.Heading,
            ),
        title = noto(16, FontWeight.Bold, lineHeight = 1.35f, lineBreak = LineBreak.Heading),
        body = noto(15, FontWeight.Normal),
        bodySmall = noto(13, FontWeight.Normal),
        label = noto(14, FontWeight.Bold, lineHeight = 1.3f, lineBreak = LineBreak.Heading),
        labelSmall = noto(12, FontWeight.Bold, lineHeight = 1.3f, lineBreak = LineBreak.Heading),
        caption = noto(12, FontWeight.Normal),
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
