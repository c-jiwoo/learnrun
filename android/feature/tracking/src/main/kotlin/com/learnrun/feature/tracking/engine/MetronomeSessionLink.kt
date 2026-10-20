package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.feature.tracking.audio.MetronomeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * 달리기 하나와 싱글톤 [MetronomeController]를 잇는다(FR-027·FR-028, data-model 4절).
 * 시작·이어 가기 때 세션 행의 메트로놈 설정(켜짐·목표·이번 달리기에서 직접 끔)으로 맞추고, 바뀐 설정을 엔진에 순서대로 저장하고,
 * 달리기가 끝나면 소리를 끈다. 저장은 최신 값 하나만 남기는 흐름으로 한 코루틴이 차례로 처리해, 켜기·끄기를 빠르게 눌러도 마지막 설정이 남는다.
 */
class MetronomeSessionLink(
    private val metronome: MetronomeController,
) {
    private var current: RunEngineRunner? = null

    /** [runner]를 [scope]에서 돌리고 메트로놈을 잇는다. 돌아온 Job이 끝나면 [onDone]을 부른다. */
    suspend fun launch(
        runner: RunEngineRunner,
        scope: CoroutineScope,
        onDone: () -> Unit = {},
    ): Job {
        val pending = MutableStateFlow<MetronomeSetting?>(null)
        synchronized(this) {
            current = runner
            metronome.onChange = { pending.value = it }
        }
        metronome.configure(runner.onEngine { metronomeSetting })
        val saver = scope.launch { pending.filterNotNull().collect { setting -> runner.onEngine { setMetronome(setting) } } }
        return runner.launch(scope).also { job ->
            job.invokeOnCompletion {
                saver.cancel()
                // 끝난 달리기의 정리가 다음 달리기의 메트로놈을 끄지 않게 한다.
                synchronized(this) {
                    if (current === runner) {
                        current = null
                        metronome.onChange = {}
                        metronome.stop()
                    }
                }
                onDone()
            }
        }
    }
}
