package com.learnrun.app.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme

object PrivacyPolicyTestTags {
    const val SCREEN = "privacy_policy_screen"
    const val BACK = "privacy_policy_back"
}

// 처리방침 절. 제목과 본문 문자열을 짝지어 순서대로 그린다.
private val SECTIONS =
    listOf(
        R.string.privacy_policy_collect_title to R.string.privacy_policy_collect_body,
        R.string.privacy_policy_purpose_title to R.string.privacy_policy_purpose_body,
        R.string.privacy_policy_ai_title to R.string.privacy_policy_ai_body,
        R.string.privacy_policy_keep_title to R.string.privacy_policy_keep_body,
        R.string.privacy_policy_third_title to R.string.privacy_policy_third_body,
        R.string.privacy_policy_rights_title to R.string.privacy_policy_rights_body,
        R.string.privacy_policy_contact_title to R.string.privacy_policy_contact_body,
    )

/**
 * 설정 > 개인정보 처리방침(019 FR-012, research R18). 앱 안에서 본문을 보여 준다. 법무 검토한 본문을 받기 전까지는 초안이고,
 * 본문을 받으면 strings.xml의 `privacy_policy_*` 문자열만 바꾼다. 화면 안 뒤로 키와 시스템 뒤로가기는 [onBack]으로 설정에 돌아간다.
 */
@Composable
fun PrivacyPolicyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunSettingsPage(
        title = stringResource(R.string.settings_item_privacy_policy),
        onBack = onBack,
        backContentDescription = stringResource(R.string.privacy_policy_back),
        modifier = modifier.testTag(PrivacyPolicyTestTags.SCREEN),
        headerObject = SettingsObjectKind.Shield,
        backButtonModifier = Modifier.testTag(PrivacyPolicyTestTags.BACK),
    ) {
        LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text(
                text = stringResource(R.string.privacy_policy_effective),
                style = LearnRunTheme.typography.label,
                color = colors.cautionText,
            )
            Text(
                text = stringResource(R.string.privacy_policy_intro),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textStrong,
            )
        }
        SECTIONS.forEach { (title, body) -> PolicySection(title, body) }
    }
}

@Composable
private fun PolicySection(
    @StringRes title: Int,
    @StringRes body: Int,
) {
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            text = stringResource(title),
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(body),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.textStrong,
        )
    }
}
