# 012 Android 계약 1.1.0

2026-10-22 clarify 반영(1.1.0): 홈 slot 컴포넌트·미리보기 추가, `claimThisDevice`와 돌아보기 딥링크 제거.

002·004·009·011이 쓰는 012 계약과 012가 004에서 읽는 port다. 표현 규칙(`Flow`, `DomainResult`, Clock·IdGenerator 주입)은 001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)를 따른다. 아래 signature는 구현 코드가 아닌 공개 계약이다.

## 012가 제공하는 port (core/domain)

| 인터페이스 | 주요 signature | 사용처 |
| --- | --- | --- |
| `XpRepository` | `observeRunAward(runId): Flow<XpAward?>`, `observeTotal(): Flow<Int>`, `observeAwards(week: LocalDate?): Flow<List<XpAward>>` | 009 결과 "+N XP", 011 상단 누적·상세 적립 내역, 004 홈 상단 누적 XP |
| `StreakRepository` | `observe(): Flow<StreakSummary>`, `evaluateNow(reason: EvaluateReason)`, `markGoalCardShown(week: LocalDate)` | 011 상단, 004 홈 상단·목표 달성 카드, 앱 시작·run 도착 hook |
| `NotificationSettingsRepository` | `observe(): Flow<NotificationSettingsView>`, `save(enabled: Boolean, time: LocalTime?, days: Set<Int>): DomainResult<Unit>`, `refreshFromServer()` | 012 `RunReminderPrompt`(002 온보딩 마지막 단계에 들어감), 설정 화면, 앱 시작·foreground 복귀 |
| `ReminderScheduler` | `reschedule(reason)`, `cancelAll()` | 설정 저장·부팅·시간대 변경·권한 변경·로그아웃·탈퇴 |

```text
StreakSummary(currentStreak, bestStreak, thisWeekCompleted, thisWeekFrequency, thisWeekStart,
              thisWeekSuccess: Boolean, goalCardPending: Boolean)
NotificationSettingsView(enabled, time: LocalTime?, days: Set<Int>, isThisDeviceNotificationDevice,
                         nextAt: ZonedDateTime?, blockedReason?, exactAlarmAllowed, preview: ReminderPreview?)
// save(enabled, time, days): 저장한 기기가 알림 기기가 된다(FR-026). days는 ISO 요일 1(월)~7(일)
// refreshFromServer(): 서버 설정을 받아 이 기기가 알림 기기가 아니면 ReminderScheduler.cancelAll()
EvaluateReason = APP_START | RUN_FINALIZED | RUN_ARRIVED | DATE_CHANGED | RESTORED
```

S15P31E104-570 후속(2026-11-16): 설정에서 알림을 꺼도 기존 시간·선택 요일을 유지하고 요일을 흐리게 표시한다. 꺼진 상태의 스위치 켜기·첫 요일 탭은 기존 선택 그대로 활성화하고, "매일"은 모든 요일을 선택해 활성화한다. 마지막 요일을 해제하면 끄되 마지막 설정을 유지한다. 저장 API·DB와 아래 온보딩 계약은 변경하지 않는다.

- `save`는 enabled=true인데 시간이 없거나 요일이 비면 `Validation(DAYS_REQUIRED|TIME_REQUIRED)`를 돌려주고 저장하지 않는다(FR-021, US4-5). 저장 성공 시 Room·outbox 한 트랜잭션 후 `reschedule`.
- `thisWeekCompleted`와 `thisWeekFrequency`는 004 값을 그대로 옮긴다. 011 FR-009와 같은 숫자다.
- `currentStreak`는 2026-11-09 이후 주는 첫 인정 러닝 저장 즉시 늘어난 값이다(FR-007). 그 전 주는 기존 결과와 빈도 기준을 유지하고, 7일 재판정 창에서도 같은 기준을 쓴다(2026-11-11). 004 홈·011 상단이 같은 값을 읽는다. 009 결과 화면에는 연속 기록을 넣지 않는다.
- `goalCardPending`은 `thisWeekCompleted >= thisWeekFrequency && goalCardShownWeek != thisWeekStart`다. 연속 기록 성공 여부와 별개로 빈도를 채워야 카드를 띄운다(2026-11-11). 카드가 실제로 보인 뒤(1초 이어서 보임 또는 닫기) 카드 쪽이 `markGoalCardShown(thisWeekStart)`를 부른다(research R17).
- 001 `ProfileRepository.patch`로 알림 시간·요일을 바꾸지 않는다. 012 `save`만 쓴다.

## 순수 규칙 (core/domain)

| 함수 | 입력 → 출력 |
| --- | --- |
| `XpRules.award(run: RunRecord, measurement: MeasurementResult?, rules: XpRuleTable): XpAwardDraft?` | research R2 표. 판정 PENDING이면 null. |
| `StreakCalculator.evaluate(weeks, completedByWeek, frequencyByWeek, arrivals, firstWeek, now, zone): StreakResult` | research R4·R5. 새 주 행·바뀐 주 행·current·best. 같은 입력이면 같은 출력. |
| `ReminderPlanner.next(settings, now, zone, weekProgress, lastSentOn): ReminderPlan` | 다음 예약 시각과 설정 화면 표시 시각(이번 주 목표 달성이면 다음 주 첫 선택 요일). |
| `ReminderPlanner.decide(context): ReminderDecision` | research R10 순서로 SENT 또는 첫 skip 사유. |
| `ReminderPreviewBuilder.build(plan, kindOn: (LocalDate) -> RunKindOfDay?, lookbackOn: (LocalDate) -> LookbackItem?): ReminderPreview?` | research R18. 다음 예정일의 제목·본문. |
| `LookbackFinder.find(date, runsOn: (LocalDate) -> List<RunRef>): LookbackItem?` | research R11. 알람은 오늘, 미리보기는 다음 예정일을 넣는다. |

## 012가 구현하는 다른 spec의 port

| port | 구현 | 사용처 |
| --- | --- | --- |
| 009 `XpSource`(core/domain report.slot) | `XpRepositoryXpSource` — `XpRepository.observeRunAward(runId)`를 `XpBadge(amount)`로, 없으면 null | 009 결과 화면 XP 자리. 009 `XpBadgeLabel`이 "+N XP"를 그리고 null이면 자리를 비운다(US1-4). 012는 배지 화면을 따로 만들지 않는다. |

## 012가 004·001에서 읽는 port

| port | signature | 제공 |
| --- | --- | --- |
| `WeeklyProgressReader` | `observeThisWeek(): Flow<WeeklyProgress?>`, `completedRuns(week: LocalDate): List<RunRef>`, `frequencyAt(week: LocalDate): Int?`, `firstCountingWeek(): LocalDate?` | 004. 인정 run 목록·주간 빈도 이력·첫 주. 안내가 없는 주나 로그아웃 상태의 진행·빈도는 null이다. 관련 기록 미수신 시 `RunRef.startedAt`은 null이며 runId는 유지한다. 012가 다시 계산하지 않는다. |
| `NextRunKindReader` | `nextDefaultKind(today: LocalDate): RunKindOfDay?` | 004. MAINTENANCE/CHALLENGE. 스테이지나 해당 주 guide가 없으면 null. 최고 스테이지의 기본 도전 러닝은 기록 유지로 안내한다(004 FR-019). |
| `StageRepository.observe()` | 001 | 스테이지 존재 여부. |
| `RunRepository.observePage(RunQuery)` | 001 | 오늘 시작한 run, 한 달 전 같은 날짜 run. |
| `PermissionStateProvider.observe()` | 001 | 알림 권한. |

`WeeklyProgressReader`·`NextRunKindReader`는 004 plan이 구현하며 이름이 달라지면 004 쪽 이름을 따른다.

## Compose 컴포넌트 (feature/engagement)

| 컴포넌트 | 사용처 | 동작 |
| --- | --- | --- |
| `EngagementSummaryHeader()` | 011 상단 | 누적 XP, "이번 주 {완료}/{빈도}, 연속 {N}주", 최고 연속. |
| `HomeEngagementBar()` | 004 홈 상단 slot | 누적 XP, "{N}주 연속". 011 상단과 같은 값(FR-005·FR-011). |
| `WeeklyGoalCard(onDismiss)` | 004 홈 하단 slot | `goalCardPending`일 때만 그린다. "이번 주 목표를 채웠어요", "연속 {N}주가 됐어요", 알림 켜짐이면 "이번 주 러닝 알림은 쉬어요", {완료}/{빈도}. 홈이 RESUMED이고 `LocalScreenCovered`가 false인 상태로 1초 보였거나 닫으면 `markGoalCardShown`, 그 뒤에도 이번 방문 동안은 카드를 둔다(FR-025). |
| `RunReminderPrompt(onDone, onSkip)` | 002 온보딩 마지막 단계 | "러닝 알림을 받을까요?". 화면·저장·권한 요청은 012 소유. 아래 "002 연결 계약" 참고. |
| `NotificationSettingsScreen` | 설정 > 알림 | 켜짐·시간·요일·"다음 알림" 또는 차단 사유 안내, "정시에 받기" 링크, 켜짐일 때 "이렇게 와요" 미리보기(FR-021). 기기 선택 UI는 없다(FR-026). |

## 002 연결 계약 — 온보딩 마지막 알림 단계

002 마지막 단계는 012의 `RunReminderPrompt`를 그대로 넣는다. 002는 알림 화면을 따로 만들지 않고, 프로필 알림 필드나 켜짐 여부를 직접 쓰지 않으며, OS 알림 권한도 요청하지 않는다.

| 항목 | 계약 |
| --- | --- |
| 위치 | `android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/onboarding/RunReminderPrompt.kt`. 002는 feature 모듈을 직접 참조하지 않고 app 모듈 `LearnRunNavHost.kt`의 온보딩 route에서 slot으로 받는다. |
| 문구 | 제목 "러닝 알림을 받을까요?"(spec FR-020, 002 FR-025). 시안 210:2의 "달릴 날 아침에 알려 드릴까요?"는 쓰지 않는다(docs/design/screens.md). |
| 초기 상태 | 꺼짐, 요일 미선택, 시간 선택기 초깃값 07:00(저장 전 표시용, profile에 쓰지 않음), "매일" 칩 = 1~7 |
| "켜기" | 요일이 비면 "최소 하루는 골라 주세요" 안내 후 저장 안 함. 요일이 있으면 API 33 이상에서 012가 `POST_NOTIFICATIONS`를 요청하고, 권한 결과와 관계없이 `NotificationSettingsRepository.save(enabled = true, time, days)`를 부른 뒤 성공하면 `onDone()`. 권한을 거절해도 켜짐으로 저장하고 설정 화면이 권한 안내를 보여 준다(research R8). |
| "건너뛰기"·취소 | 아무것도 저장하지 않고 `onSkip()`. 서버에는 알림 설정 행이 없고 기본값(꺼짐)이 적용된다. |
| 저장 실패 | `save`가 `Validation`(`DAYS_REQUIRED`·`TIME_REQUIRED`)이면 해당 안내를, 그 밖의 오류면 다시 시도 안내를 보여 주고 콜백을 부르지 않는다. 사용자는 건너뛰기로 온보딩을 마칠 수 있다. |
| 002가 하는 일 | `onDone`·`onSkip`을 받으면 온보딩 단계를 완료로 저장하고 다음 화면(001 권한 설명)으로 이동한다. |

## 딥링크

| URI | 화면 |
| --- | --- |
| 런처 intent + extra `com.learnrun.engagement.OPEN_PRERUN` | 005 러닝 시작 화면. 돌아보기가 붙은 알림도 같다(FR-018). |

006 진행 중 알림(`RunNotification.EXTRA_OPEN_RUN`)처럼 URI 딥링크를 두지 않고 MainActivity가 extra를 읽는다. 로그인 전이거나 진행 중 러닝이 있으면 시작 화면으로 옮기지 않는다.

## Fake와 서버 경계

- fakeDebug: `FakeEngagementApi`가 XP 확정을 run 동기화 직후 같은 규칙으로 흉내 내고, 다른 기기 저장은 debug 메뉴의 "다른 기기에서 저장" 버튼(서버 설정의 `notificationDeviceId`를 바꿈)으로 흉내 낸다. debug 메뉴에서 Clock을 옮겨 주 경계·알람을 검증한다.
- 서버가 필요한 검증: XP 확정 유일성, 주 병합 검증, 알림 기기 전환 뒤 이전 기기 예약 정리(동기화), 탈퇴 정리.

2026-11-16 S15P31E104-570 후속: 활성화 요청은 즉시 저장하되 화면은 재예약 완료 뒤 새 `observe()` 조회에서 읽은 예정·미리보기와 함께 켠다. 설정 행만 먼저 바뀐 중간 관찰값은 표시하지 않는다. 끄기는 시계·요일·예정·미리보기를 즉시 함께 끈다. DB·API와 온보딩 계약은 유지한다.

S15P31E104-631 리뷰 보완: `activationPending` 동안 요일·매일 입력은 기존 선택을 유지하며 무시한다. route의 꺼진 스위치를 재탭하면 ViewModel에 끄기를 요청해 대기를 취소한다. 활성화 저장 뒤 새 관찰 조회는 요청과 달라도 최종 상태로 반영하고 대기를 해제한다. 시간 입력의 미완성 시는 편집 대상 변경·완료 시 마지막 유효한 휠 값으로 복구한다.
