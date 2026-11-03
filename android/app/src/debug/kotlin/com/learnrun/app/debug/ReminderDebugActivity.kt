package com.learnrun.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.learnrun.core.data.engagement.reminder.AlarmReminderScheduler
import com.learnrun.core.data.engagement.reminder.ReminderAlarmHandler
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.fixtures.stage.StageDebugClockActions
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.Optional
import javax.inject.Inject

/**
 * 012 알림 확인 메뉴(T087). quickstart 24~39를 AlarmManager 없이 확인한다. debug 매니페스트에만 등록한다.
 * 시계는 앱 전체 debug 시계라 본 앱 화면(설정 화면 "다음 알림" 등)도 같이 움직인다.
 */
@AndroidEntryPoint
class ReminderDebugActivity : ComponentActivity() {
    @Inject
    lateinit var clock: StageDebugClockActions

    @Inject
    lateinit var handler: ReminderAlarmHandler

    @Inject
    lateinit var scheduler: AlarmReminderScheduler

    @Inject
    lateinit var settings: NotificationSettingsRepository

    @Inject
    lateinit var otherDevice: Optional<OtherDeviceSettingsSave>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions =
            ReminderDebugActions(
                clock = clock,
                // 설정 화면과 같은 값(이 기기 예약의 다음 알림·막힌 이유)을 읽는다. app server 빌드에는 Room이 없어 DB를 직접 열지 않는다.
                schedule = {
                    settings.observe().first().let {
                        ReminderDebugActions.NextReminder(it.nextAt?.toInstant(), it.exactAlarmAllowed, it.blockedReason)
                    }
                },
                exact = scheduler::canScheduleExact,
                fire = handler::handle,
                reschedule = scheduler::reschedule,
            )
        setContent {
            LearnRunTheme {
                Surface {
                    ReminderDebugScreen(actions, clock, otherDevice.orElse(null))
                }
            }
        }
    }
}

@Composable
private fun ReminderDebugScreen(
    actions: ReminderDebugActions,
    clock: StageDebugClockActions,
    otherDevice: OtherDeviceSettingsSave?,
) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var now by remember { mutableStateOf(clock.now()) }
    var next by remember { mutableStateOf<ReminderDebugActions.NextReminder?>(null) }
    var result by remember { mutableStateOf("") }
    var input by remember { mutableStateOf(LocalDateTime.ofInstant(clock.now(), clock.zoneId()).format(INPUT)) }
    LaunchedEffect(refresh) {
        now = clock.now()
        next = actions.next()
    }

    fun run(block: suspend () -> String) {
        scope.launch {
            result = block()
            refresh++
        }
    }
    Column(
        modifier = Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("012 알림 확인", style = MaterialTheme.typography.titleLarge)
        Text(
            "앱 시각: ${now.format(clock.zoneId())} · ${if (clock.isFixed) "고정" else "실제"}",
            Modifier.testTag(ReminderDebugTags.NOW),
        )
        Text(
            "다음 알람: " +
                when {
                    next == null -> "예약 정보 없음(로그인·알림 설정 확인)"
                    next?.scheduledFor == null -> "없음(${next?.blockedReason ?: "알림이 꺼져 있거나 설정 전"})"
                    else -> "${next!!.scheduledFor!!.format(clock.zoneId())} · ${if (next!!.exact) "정확한 알람" else "부정확한 알람"}"
                },
            Modifier.testTag(ReminderDebugTags.NEXT),
        )
        Button(
            { run { actions.fireNext().describe(clock.zoneId()) } },
            Modifier.fillMaxWidth().testTag(ReminderDebugTags.FIRE),
        ) { Text("다음 알람 즉시 실행") }
        OutlinedButton(
            { run { actions.fireNext(ReminderDebugActions.LATE).describe(clock.zoneId()) } },
            Modifier.fillMaxWidth().testTag(ReminderDebugTags.FIRE_LATE),
        ) { Text("61분 늦게 실행(MISSED_LATE)") }
        if (result.isNotEmpty()) Text(result, Modifier.testTag(ReminderDebugTags.RESULT))

        Text("시각 지정", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("yyyy-MM-dd HH:mm (${clock.zoneId()})") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag(ReminderDebugTags.INPUT),
        )
        Button(
            {
                run {
                    try {
                        actions.fixAt(LocalDateTime.parse(input.trim(), INPUT))
                        "시계를 ${input.trim()}로 옮겼어요"
                    } catch (_: DateTimeParseException) {
                        "형식이 맞지 않아요: yyyy-MM-dd HH:mm"
                    }
                }
            },
            Modifier.fillMaxWidth().testTag(ReminderDebugTags.FIX),
        ) { Text("이 시각으로 고정") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ run { actions.advance(Duration.ofHours(1)).let { "1시간 뒤로 옮겼어요" } } }) { Text("+1시간") }
            OutlinedButton({ run { actions.advance(Duration.ofDays(1)).let { "하루 뒤로 옮겼어요" } } }) { Text("+1일") }
            OutlinedButton({ run { actions.resetClock().let { "실제 시각으로 돌아왔어요" } } }) { Text("실제 시각") }
        }
        Text(
            "고정 시각이 실제 시각보다 과거면 다시 건 알람이 바로 울릴 수 있어요. 끝나면 \"실제 시각\"을 누르세요.",
            style = MaterialTheme.typography.bodySmall,
        )

        if (otherDevice != null) {
            Text("다른 기기", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                { run { otherDevice().let { "서버 알림 기기를 다른 기기로 바꿨어요. 본 앱을 앞으로 가져오면 설정을 받아요" } } },
                Modifier.fillMaxWidth().testTag(ReminderDebugTags.OTHER_DEVICE),
            ) { Text("다른 기기에서 저장") }
        }
    }
}

private fun ReminderDebugActions.FireResult.describe(zone: ZoneId): String =
    when (this) {
        is ReminderDebugActions.FireResult.Fired -> {
            "$outcome · 예정 ${scheduledFor.format(zone)} · 울림 ${firedAt.format(zone)} · ${if (exact) "exact" else "inexact"}"
        }

        is ReminderDebugActions.FireResult.NotScheduled -> {
            "예약된 알람이 없어요(${blockedReason ?: "알림이 꺼져 있거나 설정 전"})"
        }
    }

private fun Instant.format(zone: ZoneId): String = atZone(zone).format(DISPLAY)

private val INPUT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd (E) HH:mm", Locale.KOREAN)

object ReminderDebugTags {
    const val NOW = "reminder_debug_now"
    const val NEXT = "reminder_debug_next"
    const val FIRE = "reminder_debug_fire"
    const val FIRE_LATE = "reminder_debug_fire_late"
    const val RESULT = "reminder_debug_result"
    const val INPUT = "reminder_debug_input"
    const val FIX = "reminder_debug_fix"
    const val OTHER_DEVICE = "reminder_debug_other_device"
}
