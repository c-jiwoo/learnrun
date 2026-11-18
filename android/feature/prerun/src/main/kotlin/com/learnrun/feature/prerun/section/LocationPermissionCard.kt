package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.feature.prerun.R

/** 위치 문제는 달리기 시작만 막는다. 뒤로 가기·다른 기능은 막지 않는다(FR-021). */
@Composable
fun LocationPermissionCard(
    kind: PermissionCardKind,
    onResolve: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val permission = kind == PermissionCardKind.PERMISSION
    LearnRunCard(modifier.fillMaxWidth()) {
        // "위치가 꺼져 있어요 · [켜기]"(019 FR-025). 권한이 없으면 권한을 다시 묻고, 기기 위치가 꺼졌으면 위치 설정으로 보낸다.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(if (permission) R.string.prerun_permission_required else R.string.prerun_location_off),
                Modifier.weight(1f),
                style = LearnRunTheme.typography.label,
                color = LearnRunTheme.colors.textPrimary,
            )
            LearnRunTextLink(
                stringResource(if (permission) R.string.prerun_allow_location else R.string.prerun_open_location_settings),
                onResolve,
            )
        }
    }
}

@Preview(name = "위치 권한 없음", showBackground = true)
@Composable
private fun LocationPermissionPreview() {
    LearnRunTheme { LocationPermissionCard(PermissionCardKind.PERMISSION, {}) }
}

@Preview(name = "위치 서비스 꺼짐", showBackground = true)
@Composable
private fun LocationServiceOffPreview() {
    LearnRunTheme { LocationPermissionCard(PermissionCardKind.LOCATION_OFF, {}) }
}
