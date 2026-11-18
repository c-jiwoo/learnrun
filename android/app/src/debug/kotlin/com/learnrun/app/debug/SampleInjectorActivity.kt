package com.learnrun.app.debug

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.learnrun.app.MainActivity
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.designsystem.theme.LearnRunTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

// debug 매니페스트에만 등록한 별도 런처 항목. main의 LearnRunNavHost는 건드리지 않는다.
@AndroidEntryPoint
class SampleInjectorActivity : ComponentActivity() {
    @Inject lateinit var session: StageDebugSession

    @Inject lateinit var databases: UserDatabaseProvider

    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                Surface {
                    val ready by session.ready.collectAsStateWithLifecycle()
                    val account by databases.current.collectAsStateWithLifecycle()
                    SampleInjectorScreen(
                        modifier = Modifier.safeDrawingPadding(),
                        clock = session.clock,
                        owner = account?.userId ?: SampleInjectorSummaryOwner,
                        sessionMessage = message ?: if (account == null) "로그인이 필요합니다. 요약 생성은 계속 사용할 수 있습니다" else "샘플은 별도 테스트 공간에 저장됩니다",
                        busy = busy,
                        sessionReady = ready,
                        canSeed = account != null,
                        onSeed = { scenario, seed -> operate { session.seed(scenario, seed) } },
                        onBaseline = { operate { session.baseline() } },
                        onNextMonday = { operate { session.nextMonday() } },
                        onChangeZone = { operate { session.changeZone(ZoneId.of(it)) } },
                        onResetClock = { operate { session.resetClock() } },
                        onEndSession = { operate { session.end() } },
                        onOpenApp = {
                            // 테스트 공간 전환 전 내비게이션과 ViewModel을 남기지 않도록 태스크를 새로 연다.
                            startActivity(
                                Intent(this, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                            )
                        },
                    )
                }
            }
        }
    }

    private fun operate(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                action()
                message =
                    if (session.ready.value) {
                        "테스트 공간 · ${session.clock.now().atZone(
                            session.clock.zoneId(),
                        )}"
                    } else {
                        "테스트 세션 종료 · 기존 계정과 시계로 복원했습니다"
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = failure.message ?: "샘플 준비 실패"
            } finally {
                busy = false
            }
        }
    }
}
