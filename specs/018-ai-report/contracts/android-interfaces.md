# Android 계약 (018)

010 [android-interfaces.md](../../010-ai-feedback/contracts/android-interfaces.md)에 더하는 부분이다. 푸시는 아래 공용 기반과 주간 리포트 계약을 따른다. 아래 시그니처는 공개 계약이고 구현이 아니다.

## 러닝 리포트 표시

```kotlin
// core/domain/.../port/FeedbackRepository.kt
data class ReportSections(val good: String, val shortfall: String, val next: String)

sealed interface FeedbackView {
    data class Ready(
        val sentences: List<String>,        // SENTENCES_V1일 때만 채움
        val sections: ReportSections?,      // SECTIONS_V1일 때만 채움
        val displayOnResult: Boolean,
        val generatedAt: Instant,
        val helpful: Boolean,               // 2026-11-17 버튼 삭제로 화면에서 쓰지 않음
        val shownOnResultAt: Instant?,
    ) : FeedbackView
    // Waiting, ConsentOff, Empty는 010 그대로
}

// core/domain/.../report/slot/ResultSlots.kt
data class AiFeedbackSlot(
    val state: AiFeedbackState,
    val sentences: List<String>,
    val sections: ReportSections?,          // 새 필드. 기본 null
    val feedbackId: Id?,
    val helpful: Boolean,                   // 2026-11-17 버튼 삭제로 화면에서 쓰지 않음
)
```

- 칸 이름 문구는 "잘한 점", "아쉬운 점", "다음엔"이고 이 순서로만 그린다(FR-006·FR-007). `sections`가 있으면 칸형, 없고 `sentences`만 있으면 010 문장형으로 그린다(FR-008).
- 009 `AiFeedbackSlotSection`의 고정 높이는 세 칸 기준이다(research R3). 011 `FeedbackContent`는 높이를 고정하지 않는다.

## 추천 이유 (US7, 2026-11-09)

```kotlin
// core/domain/.../port/FeedbackRepository.kt
data class RecommendationReasonText(
    val text: String,
    val basisKind: RecommendationKind,       // MAINTENANCE | CHALLENGE
    val basisReasons: Set<String>,           // RecommendationReason 코드
)
// FeedbackView.Ready에 val recommendationReason: RecommendationReasonText? = null 을 더한다.

// core/domain/.../report/coaching/RecommendationReasonMatcher.kt
object RecommendationReasonMatcher {
    /** 이유를 만들 때 본 추천과 지금 추천(kind, reason 쉼표 목록)이 같을 때만 true. */
    fun matches(reason: RecommendationReasonText, current: Recommendation?): Boolean
}

// feature/report ResultUiState.kt
data class RecommendationLine(
    val kind: RecommendationKind,
    val phraseKey: String,
    val acknowledged: Boolean,
    val aiReason: String? = null,            // 새 필드. 15초 안에 왔고 matches일 때만
)
```

- `RecommendationBlock`은 추천 문구 아래에 `aiReason`을 한 줄 그린다. 로딩·고정 높이는 없다(research R21).
- 011 상세·`AiFeedbackDetailSection`은 바꾸지 않는다(FR-041).

## 주간 리포트

```kotlin
// core/domain/.../weeklyreport/WeeklyReportRepository.kt
interface WeeklyReportRepository {
    fun observeList(): Flow<List<WeeklyReportListItem>>      // 최신 주부터
    fun observe(weekStart: LocalDate): Flow<WeeklyReport?>
    suspend fun refresh(weekStart: LocalDate)                // 푸시로 열었는데 Room에 없을 때 단건 조회
    suspend fun markRead(weekStart: LocalDate)               // 처음 한 번만 read_at, outbox 전송
    suspend fun syncChanges()                                // SyncCoordinator lastSucceededAt 변경 뒤
}

data class WeeklyReportListItem(val weekStart: LocalDate, val runCount: Int, val distanceMeters: Double, val isNew: Boolean)

data class WeeklyReport(
    val weekStart: LocalDate,
    val summary: WeeklySummaryValues,
    val picks: List<WeeklyPick>,          // role BEST·WORST·ONLY, runId로 011 상세 열기
    val ai: WeeklyAi,                     // Shown(sections) | Hidden  — 실패·탈락·미동의·중지·감춤은 모두 Hidden
    val aggregatedAt: Instant,
    val hasLaterRuns: Boolean,
)
```

- 목록 위 동의 안내는 기존 010 `AiFeedbackConsentNotice`를 쓴다(FR-029). 동의 상태는 로컬 동의 저장소에서 읽는다.
- route: `records/weekly`(목록), `records/weekly/{weekStart}`(상세). 카드 누름 → 기존 `RecordsDestinations.detail(runId)`.

## 공용 푸시 기반

2026-11-13(S15P31E104-550)에 014를 제거하면서 서버 `com.learnrun.push`와 앱 `core/data/push`로 기기 등록·발송 기반을 옮겼다. `push_devices`, `FcmSender`, `PUT/DELETE /me/push-devices/{deviceId}`는 유지한다. 앱 `LearnRunMessagingService`·`PushTokenRegistrar`도 주간 리포트용으로 남긴다. 친구 메시지·친구 알림 채널·친구 탭 이동은 제공하지 않는다.

- Firebase Admin SDK HTTP v1으로 계정의 `push_devices`마다 data-only 메시지를 보낸다.
- `UNREGISTERED`·token 형식의 `INVALID_ARGUMENT`이면 해당 기기를 삭제한다. `UNAVAILABLE`·`INTERNAL`은 지수 backoff로 최대 3회 재시도한다. 그 밖의 실패는 재시도 없이 로그에 남긴다. 발송 실패가 리포트 생성을 실패시키지는 않는다.
- token·닉네임·accountHint 원문은 로그에 남기지 않는다.
- `onNewToken`은 `PushTokenRegistrar`로 기기 등록을 시도하고, 실패하면 다음 앱 시작 때 다시 보낸다. 로그아웃 시 기기 등록을 해제한다.

## 푸시 `WEEKLY_REPORT_READY`

| key | 값 |
| --- | --- |
| schema | `"1"` |
| type | `WEEKLY_REPORT_READY` |
| sentAt | ISO instant |
| accountHint | 로그인 응답의 accountHint(계정별 무작위 값의 SHA-256 앞 16자 hex) |
| phraseKey | `weekly_report.ready` |
| weekStart | ISO 날짜(소속 주 월요일) |

- priority `high`, ttl 12시간, collapse key `weekly_report`. data-only, 건강 정보·숫자 없음(FR-031).
- `LearnRunMessagingService.handle`은 `type == WEEKLY_REPORT_READY`면 `WeeklyReportPushHandler.handle(data)`로 넘긴다.
- handler 순서: schema·phraseKey 확인 → accountHint 대조 → 로컬 프로필 `weeklyReportNotificationReceive=false`면 버림 → `PermissionState.notification` 허용 아니면 버림 → 채널 `weekly_report`("주간 리포트", 중요도 DEFAULT)로 "지난주 리포트가 나왔어요" 표시 → `syncChanges` expedited work.
- 탭: launcher intent에 `destination=weekly_report`, `weekStart`. `MainActivity`가 `openWeeklyReportSignal(weekStart)`를 올리고 `LearnRunNavHost`가 상세로 이동한다. 상세 진입 때 `markRead`.
