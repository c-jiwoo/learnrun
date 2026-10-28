package com.learnrun.prototype

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.prototype.prerun.PreRunCountdownPrototype
import com.learnrun.prototype.prerun.PreRunCountdownUiState
import com.learnrun.prototype.prerun.PreRunSamples
import com.learnrun.prototype.prerun.PreRunStartPrototype
import com.learnrun.prototype.prerun.PreRunStartUiState

/**
 * spec 하나에 속한 화면 묶음. 화면을 feature로 옮기면 이 목록에서도 지운다.
 * app debug가 실제 화면 묶음을 [PrototypeGallery]의 extraGroups로 더 넘길 수 있게 public으로 둔다.
 */
class PrototypeGroup(
    @param:StringRes val title: Int,
    val screens: List<PrototypeScreen>,
)

/** [figmaNodes]가 비어 있으면 목록에 Figma 줄을 그리지 않는다. */
class PrototypeScreen(
    @param:StringRes val title: Int,
    val figmaNodes: List<String>,
    val states: List<PrototypeState>,
)

class PrototypeState(
    val name: String,
    val content: @Composable (onExit: () -> Unit) -> Unit,
)

private fun start(
    name: String,
    initial: PreRunStartUiState,
) = PrototypeState(name) { onExit -> PreRunStartPrototype(initial, onExit) }

private val countdownSample = PreRunCountdownUiState.from(PreRunSamples.challengeSearching.copy(gps = GpsStatus.READY))

internal val prototypeCatalog =
    listOf(
        PrototypeGroup(
            title = R.string.prototype_gallery_spec_005,
            screens =
                listOf(
                    PrototypeScreen(
                        title = R.string.prerun_start_screen,
                        figmaNodes = listOf("218:2", "219:2"),
                        states =
                            listOf(
                                start("기록 도전 · GPS 찾는 중 (218:2)", PreRunSamples.challengeSearching),
                                start("인터벌 · GPS 잡힘 (219:2)", PreRunSamples.intervalReady),
                                start("방식 접힘 · 통증 있음 · GPS 지연 · 날씨 없음", PreRunSamples.collapsedWithPain),
                                start("처음 달리기 · 체크인 전 · 휴대폰 위치 없음", PreRunSamples.firstTime),
                                start("워치만", PreRunSamples.watchOnly),
                            ),
                    ),
                    PrototypeScreen(
                        title = R.string.prerun_countdown_screen,
                        figmaNodes = listOf("220:2"),
                        states =
                            listOf(
                                PrototypeState("자동 진행 3·2·1") { onExit ->
                                    PreRunCountdownPrototype(countdownSample, onExit, autoAdvance = true)
                                },
                                PrototypeState("3 (220:2)") { onExit ->
                                    PreRunCountdownPrototype(countdownSample, onExit, autoAdvance = false)
                                },
                                PrototypeState("1") { onExit ->
                                    PreRunCountdownPrototype(countdownSample.copy(count = 1), onExit, autoAdvance = false)
                                },
                            ),
                    ),
                ),
        ),
    )
