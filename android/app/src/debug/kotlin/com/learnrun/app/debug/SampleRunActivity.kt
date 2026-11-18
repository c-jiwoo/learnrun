package com.learnrun.app.debug

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.learnrun.app.MainActivity
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.fixtures.tracking.SampleRunGoal
import com.learnrun.core.fixtures.tracking.SampleRunStarter
import com.learnrun.feature.tracking.service.RunNotification
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * debug "샘플 목표로 시작"(006 T048). 005 시작 화면 없이 006 엔진·서비스·달리기 화면을 확인한다.
 * 위치 권한은 앱 권한 흐름에서 먼저 허용해 둔다. 측정은 003 정책이 등록돼 있어야 시작된다.
 */
@AndroidEntryPoint
class SampleRunActivity : ComponentActivity() {
    @Inject lateinit var controller: RunSessionController

    @Inject lateinit var clock: Clock

    @Inject lateinit var ids: IdGenerator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                Surface {
                    var message by remember { mutableStateOf<String?>(null) }
                    Column(
                        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(text = "샘플 목표로 시작", style = MaterialTheme.typography.headlineSmall)
                        SampleRunGoal.entries.forEach { goal ->
                            LearnRunPrimaryButton(text = goal.label, onClick = { start(goal) { message = it } })
                        }
                        message?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    private fun start(
        goal: SampleRunGoal,
        onError: (String) -> Unit,
    ) {
        lifecycleScope.launch {
            when (val result = controller.start(SampleRunStarter.request(goal, clock, ids))) {
                is DomainResult.Success -> {
                    startActivity(
                        Intent(this@SampleRunActivity, MainActivity::class.java)
                            .putExtra(RunNotification.EXTRA_OPEN_RUN, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    )
                    finish()
                }

                is DomainResult.Failure -> {
                    onError("시작하지 못했어요: ${result.error}")
                }
            }
        }
    }
}
