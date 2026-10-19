package com.learnrun.app.debug

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import java.util.UUID

/** 주입 전에 보여 주는 bundle 요약. */
data class SampleBundleSummary(
    val scenario: SampleScenario,
    val runCount: Int,
    val inProgressCount: Int,
    val measurementCount: Int,
    val stageNumber: Int?,
    val consentCount: Int,
    val totalDistanceKm: Double,
    // 검증 실패면 첫 오류 코드와 필드, 통과면 null.
    val validationError: String?,
) {
    fun lines(): List<String> =
        listOf(
            "시나리오: ${scenario.name}",
            "run ${runCount}개(진행 중 ${inProgressCount}개), 총 ${"%.2f".format(totalDistanceKm)}km",
            "측정 ${measurementCount}개, stage ${stageNumber?.let { "${it}단계" } ?: "없음"}",
            "동의 기록 ${consentCount}개",
            validationError?.let { "검증 실패: $it" } ?: "검증 통과",
        )
}

fun summarize(bundle: SampleBundle): SampleBundleSummary {
    val error =
        when (val result = bundle.validate()) {
            is DomainResult.Success -> {
                null
            }

            is DomainResult.Failure -> {
                (result.error as? DomainError.Validation)?.let { "${it.code} ${it.field}" }
                    ?: result.error.toString()
            }
        }
    return SampleBundleSummary(
        scenario = bundle.scenario,
        runCount = bundle.runs.size,
        inProgressCount = bundle.runs.count { it.inProgress },
        measurementCount = bundle.measurements.size,
        stageNumber = bundle.stageState?.currentStageNumber,
        consentCount = bundle.consents.size,
        totalDistanceKm = bundle.runs.sumOf { it.tracking.distanceMeters } / 1_000,
        validationError = error,
    )
}

object SampleInjectorTestTags {
    const val GENERATE = "sample_generate"
    const val SUMMARY = "sample_summary"

    fun scenario(scenario: SampleScenario) = "sample_scenario_${scenario.name}"
}

// 로그인 연결 전이라 고정 owner를 쓴다. AuthRepository가 생기면 observeSession()의 userId로 바꾼다.
private val DEBUG_OWNER: UserId = Id(UUID.fromString("00000000-0000-4000-8000-00000000d0e1"))

/**
 * debug 빌드 전용 샘플 주입 메뉴(T063). 시나리오를 고르면 bundle을 만들어 요약을 보여 준다.
 * 실제 저장은 Room repository 구현(T046~T052)이 생긴 뒤 아래 TODO 자리에서 Hilt로 받은 repository에 넣는다.
 */
@Composable
fun SampleInjectorScreen(
    modifier: Modifier = Modifier,
    clock: Clock = SystemClock,
    owner: UserId = DEBUG_OWNER,
) {
    var selected by remember { mutableStateOf(SampleScenario.FIRST_VALID) }
    var seedText by remember { mutableStateOf("42") }
    var summary by remember { mutableStateOf<SampleBundleSummary?>(null) }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "샘플 주입 (debug)", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = seedText,
            onValueChange = { seedText = it.filter(Char::isDigit) },
            label = { Text("seed") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(SampleScenario.entries) { scenario ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { selected = scenario }
                            .testTag(SampleInjectorTestTags.scenario(scenario)),
                ) {
                    RadioButton(selected = scenario == selected, onClick = { selected = scenario })
                    Column {
                        Text(text = scenario.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = scenario.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Button(
            onClick = {
                val bundle = SampleRunGenerator.generate(selected, seedText.toLongOrNull() ?: 42L, clock, owner)
                summary = summarize(bundle)
                // TODO(T046~T054): Hilt로 받은 Profile·Stage·Run·ConsentRepository로
                //  bundle.seedInto(SampleRepositories(...))를 부르고, 기반 상태는 Room용 FoundationSeedWriter로 넣는다.
                //  넣은 뒤 SyncCoordinator.requestSync(SyncReason.LOCAL_CHANGE)로 일반 sync에 태운다.
            },
            modifier = Modifier.fillMaxWidth().testTag(SampleInjectorTestTags.GENERATE),
        ) {
            Text("생성해서 요약 보기")
        }
        summary?.let { current ->
            Column(modifier = Modifier.testTag(SampleInjectorTestTags.SUMMARY)) {
                current.lines().forEach { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
