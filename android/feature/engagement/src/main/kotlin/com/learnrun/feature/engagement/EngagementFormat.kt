package com.learnrun.feature.engagement

import java.util.Locale

/** 누적 XP처럼 큰 수는 세 자리마다 쉼표를 넣는다(시안 "1,240"). */
internal fun formatCount(value: Int): String = String.format(Locale.KOREA, "%,d", value)
