package com.learnrun.core.designsystem.component

import androidx.compose.runtime.compositionLocalOf

/**
 * 이 화면 위를 다른 화면(재동의 화면, 확인 중 화면 등)이 같은 composition 안에서 덮고 있으면 true다.
 * 덮인 화면도 composition은 되므로 "사용자가 봤다"를 기록하는 컴포넌트는 이 값이 false일 때만 기록한다(012 FR-025).
 * 덮는 쪽이 `CompositionLocalProvider(LocalScreenCovered provides true)`로 아래 화면을 감싼다.
 */
val LocalScreenCovered = compositionLocalOf { false }
