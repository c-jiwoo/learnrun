package com.learnrun.app.health

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * Health Connect 권한을 왜 읽는지 보여 주는 화면(013 T050, contracts/health-connect.md 1절).
 * Health Connect는 이 화면이 선언되지 않은 앱의 권한 요청을 띄우지 않는다. manifest에서 Android 13 이하의
 * `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`과 Android 14 이상의 `VIEW_PERMISSION_USAGE` alias가 모두 이 화면을 연다.
 */
class HealthPermissionRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // 앱은 라이트로 고정이라(S15P31E104-578) 기기 다크 모드에서도 시스템 바 아이콘을 어둡게 그린다.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            LearnRunTheme {
                HealthPermissionRationale(onBack = ::finish)
            }
        }
    }
}

private val SECTIONS =
    listOf(
        R.string.health_rationale_heart_rate_title to R.string.health_rationale_heart_rate_body,
        R.string.health_rationale_weight_title to R.string.health_rationale_weight_body,
        R.string.health_rationale_delete_title to R.string.health_rationale_delete_body,
    )

@Composable
private fun HealthPermissionRationale(onBack: () -> Unit) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.screen)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        LearnRunTopBar(title = stringResource(R.string.health_rationale_title), onBack = onBack, horizontalPadding = 0.dp)
        Text(text = stringResource(R.string.health_rationale_intro), style = LearnRunTheme.typography.body, color = colors.textStrong)
        SECTIONS.forEach { (title, body) -> RationaleCard(title = title, body = body) }
    }
}

@Composable
private fun RationaleCard(
    @StringRes title: Int,
    @StringRes body: Int,
) {
    LearnRunCard {
        Text(text = stringResource(title), style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        Text(text = stringResource(body), style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textSecondary)
    }
}
