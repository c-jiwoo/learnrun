package com.learnrun.app.debug

import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.prototype.PrototypeGroup

/**
 * 디오라마 디자인을 입힌 feature 화면을 상태별로 여는 갤러리 묶음. 화면 프로토타입 갤러리의 extraGroups로 넘긴다.
 * 각 화면은 상태를 받는 composable에 가짜 상태(core:fixtures 샘플 우선)를 넣어 띄우고, Hilt·ViewModel이 필요한 Route는 쓰지 않는다.
 * 앱 내비게이션(main)과는 연결하지 않는다.
 */
fun realScreenGroups(voiceGuidance: VoiceGuidanceSettings): List<PrototypeGroup> =
    listOf(
        firstRunGroup(),
        assessmentGroup(),
        homeGroup(),
        preRunGroup(),
        runGroup(),
        reportGroup(),
        settingsGroup(voiceGuidance),
        recordsGroup(),
    )
