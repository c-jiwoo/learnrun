# 005 Android 계약 1.2.0

시작 화면의 입력(003·004·006·007·013에서 받는 값)과 출력(006·013에 넘기는 값)이다. 표현 규칙은 [001 android-interfaces](../../001-foundation/contracts/android-interfaces.md), 필드 타입은 [data-model.md](../data-model.md), [004 stage-interfaces](../../004-stage-progression/contracts/stage-interfaces.md), [006 run-session](../../006-run-tracking-coach/contracts/run-session.md), [007 interval-plan](../../007-interval-running/contracts/interval-plan.md), [013 watch-prerun](../../013-galaxy-watch/contracts/watch-prerun.md)을 따른다.

1.2.0(2026-10-21): 003·004·006·007·013 구현에 맞춰 signature와 위치를 실제 코드 기준으로 고쳤다. 1.1.0에서 005가 기대했던 모양과 다른 점은 각 절의 "1.1.0과 다른 점"에 적었다.

시작 버튼 연결의 소유자는 005다. 005는 `PreRunStartRequestFactory`로 006 `RunStartRequest`를 만들어 `RunSessionController.start`에 직접 넘긴다. 별도 `RunLauncher`·`PreRunHandoff` 타입은 두지 않는다.

## 1. 진입

```text
PreRunRoute.stage()                                     // 스테이지 홈·알림(012)에서 진입
PreRunRoute.assessment(type: MeasurementType)           // FIRST | REASSESSMENT. 003 StageLockedContent, 003 재측정에서 진입
```

`PreRunRoute`는 feature/prerun에 있고 app 모듈 `LearnRunNavHost`가 등록한다. 다른 feature 모듈은 이 route를 직접 참조하지 않고 app 모듈이 넘긴 콜백으로 이동한다. 진입 후 004 `TodayRunPlan.readiness`(`StageReadiness`)로 다시 분기한다(FR-004): `NEEDS_ONBOARDING` → 002, `NEEDS_FIRST_ASSESSMENT` → 측정 모드, `NEEDS_LADDER_SELECTION` → 003 결과 화면의 선택 단계.

app 모듈에는 005 화면이 들어오기 전부터 쓰던 route 문자열과 자리 화면이 있다. `PreRunRoute`는 이 문자열을 그대로 쓰고 자리 화면만 바꾼다.

| route | 현재 자리 화면 | 005가 바꿀 내용 |
| --- | --- | --- |
| `LearnRunRoutes.STAGE_RUN_START` = `run-start/stage` | `StageStartPlaceholder`(004 `RunSelectionPanel`만 표시) | `PreRunRoute.stage()` |
| `LearnRunRoutes.FIRST_ASSESSMENT_START` = `run-start/assessment/first` | `DestinationPlaceholder` | `PreRunRoute.assessment(FIRST)` |
| `LearnRunRoutes.REASSESSMENT_START` = `run-start/assessment/reassessment` | `DestinationPlaceholder` | `PreRunRoute.assessment(REASSESSMENT)` |

`LearnRunRoutes.assessmentStart(type)`와 예전 `run-start` → 첫 측정 이동은 그대로 둔다.

## 2. 입력

| 제공 | 계약(실제 위치) | 005가 쓰는 값 |
| --- | --- | --- |
| 004 | `TodayRunPlanReader.observe(): Flow<TodayRunPlan>`(core/domain `stage/TodayRunPlanReader.kt`, 구현 core/data `stage/usecase/ObserveTodayRunPlan`) | 종류·단계·목표·페이스·이번 주 회차(`completedRuns`), `version`, `pendingReplacement`, `judgementPendingRunIds`, `selectableStages` |
| 004 | `ResolveRunSelection()(plan, selection): DomainResult<ResolvedRunTarget>`(core/domain `stage/usecase/`) | 선택한 종류·단계의 목표와 페이스. 실패 코드는 `STAGE_NOT_READY`·`SELECTION_STALE` |
| 004 | `StageRepository.prepareStart(request: StartRequest): DomainResult<RunStartSnapshot>` | 워치만 전달용 snapshot(재측정 교체 반영). 휴대폰 run은 006이 부른다 |
| 004 | `RunSelectionPanel(plan, selection, onSelectionChange, onReassess, modifier)`(feature/stage `selection/`) | `selectionPanel` slot |
| 003 | `AssessmentPlanFactory.create(profile: UserProfile, stage: StageState?): DomainResult<AssessmentPlan>`(core/domain `assessment/`) | 측정 구성·목표·종료 기준·안전 상한. `stage`가 null이면 FIRST, 있으면 REASSESSMENT다. 축·경험이 없으면 `Validation(REQUIRED)` |
| 003 | `AssessmentStartMapper.toStartRequest(plan, mode, phonePosition, autoPause): DomainResult<StartRequest>` | 측정 시작 요청의 `goalSnapshot`. WATCH는 `NOT_ALLOWED`, PHONE인데 위치가 없으면 `REQUIRED` |
| 003 | `FirstAssessmentGuideCard(plan, modifier)`(feature/assessment `guide/`) | `assessmentGuide` slot. 005는 내용을 만들지 않고 화면 맨 위에 붙인다 |
| 007 | `IntervalPlanner.build(input: IntervalPlanInput, config = IntervalRuleConfig.DEFAULT): DomainResult<IntervalPlan>`(core/domain `interval/`, object) | 종류가 INTERVAL일 때 구성 표시와 `policyInput` |
| 007 | `IntervalPlanSection(plan, modifier)`(feature/interval `plan/`) | `intervalSection` slot |
| 006 | `LocationUpdates.fixes(): Flow<LocationFix>`, `LocationUpdates.availability(): Flow<LocationAvailability>`(core/domain `tracking/TrackingInputs.kt`, 구현 core/data `location/FusedLocationSource`) | GPS 대기, 위치 서비스 꺼짐(`OFF`), 날씨 질의 위치 |
| 006 | `RunSessionController.start(request: RunStartRequest): DomainResult<RunId>` | 시작 명령 |
| 013 | `WatchStatusProvider.observe(): Flow<WatchStatus>`(core/domain `watch/`) | 방식 선택지·잠금 이유(FR-011). `WatchStatus.canUseWatchModes`는 `CONNECTED`일 때만 true |
| 013 | `HeartRatePolicy.maxHeartRate(birthYear, currentYear): HeartRateBasis` | app 조립 지점이 프로필 생년·주입한 Clock의 연도로 PHONE_WATCH 인터벌 기준을 만든다. 생년이 없으면 013의 190·estimated=true 규칙을 그대로 쓴다. 별도 주입 기준이 있으면 우선한다 |
| 013 | `WatchPrepSender.send(request: RunStartRequest, snapshot: RunStartSnapshot): DomainResult<Unit>` | 워치만 전달 |
| 001 | `ProfileRepository`, `PermissionStateProvider`, `IdGenerator`, `Clock` | 기본값(`defaultPhonePosition` nullable), 위치 권한, 워치만 runId 발급 |

`IntervalPlanInput`은 `selectedKind`, `source`(`IntervalSource.PLACEMENT`/`USER_SELECTED`), `experience`, `selectedStageNumber`, `stageTargetPace`, `mode`, `heartRateBasis`(PHONE_WATCH일 때만)를 받는다. `selectedKind ≠ INTERVAL`이면 `NOT_INTERVAL`, `mode = WATCH`면 `WATCH_ONLY_NOT_ALLOWED`다.

1.1.0과 다른 점:
- 004 관찰은 `ObserveTodayRunPlan()`을 직접 부르지 않고 core/domain port `TodayRunPlanReader`로 받는다. feature/prerun이 core/data 구현에 의존하지 않게 하기 위해서다.
- 003 `AssessmentPlanFactory.create`는 `clock`을 받지 않고 `DomainResult`를 돌려준다. 측정 종류는 인자가 아니라 `stage` 유무로 정해진다.
- 006 위치는 `FusedLocationSource` 구현체가 아니라 `LocationUpdates` port로 받는다. 위치 서비스 켜짐 여부도 이 port의 `availability()`가 낸다. 마지막 위치 조회는 없다.

## 3. 출력 — RunStartRequest (`PreRunStartRequestFactory`)

006 `RunStartRequest`는 `RunStartRequest(start: StartRequest, policyInput: PolicyInput = NoPolicyInput)`이다. `policy`는 필드가 아니라 `start.kind`에서 정해지는 값(`RunPolicyKey.of(kind)`: MAINTENANCE·CHALLENGE → STAGE, ASSESSMENT → ASSESSMENT, INTERVAL → INTERVAL)이다.

`start`(001 `StartRequest`)에 005가 채우는 값:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId | RunId? | 휴대폰만·휴대폰+워치는 null(004 `prepareStart`가 발급). 워치만은 005가 `IdGenerator`로 한 번 발급해 넣는다(§4) |
| kind | RunKind | ASSESSMENT / MAINTENANCE / CHALLENGE / INTERVAL |
| goalSnapshot | GoalSnapshot? | ASSESSMENT는 003 `AssessmentStartMapper`가 만든 값. 스테이지 run은 004 `prepareStart`가 `selection`으로 확정한다 |
| mode | RunMode | PHONE / PHONE_WATCH / WATCH |
| phonePosition | PhonePosition? | PHONE이면 필수, PHONE_WATCH·WATCH면 null |
| checkIn | CheckInInput? | `{pain, painAreas: List<String>, fatigue, recordedAt}`. `painAreas`는 `PainArea` 표시 순서. ASSESSMENT면 null. runId는 006·001이 저장할 때 붙인다 |
| autoPause | Boolean | 이번 달리기 값. 001 계약 1.1.0 `RunStart.autoPause`로 저장된다 |
| weather | List<WeatherHour> | 화면에 보인 값. 실패면 `[]` |
| selection | RunSelection? | 004. ASSESSMENT면 null. `prepareStart`가 이 값으로 다시 해석한다 |
| preparedPlanVersion | Long | 004 `TodayRunPlan.version`. ASSESSMENT면 기본값 0 |
| startedAt, startSnapshot | — | 005는 채우지 않는다. 006이 `prepareStart` 결과를 넣는다. 예외는 아래 인터벌 |

`policyInput`:

| kind | policyInput |
| --- | --- |
| MAINTENANCE, CHALLENGE | `NoPolicyInput` |
| ASSESSMENT | `NoPolicyInput`. 측정 구성·안전 상한은 `AssessmentStartMapper`가 `goalSnapshot`에 넣는다. `AssessmentPlan`은 `PolicyInput`이 아니다 |
| INTERVAL | 화면 `intervalSection`에 보인 007 `IntervalPlan` 그대로 |

005 안에서만 쓰고 요청에 넣지 않는 값: `draftId`(같은 준비의 중복 시작·전달 방지), 버튼을 누른 시각, 준비 날짜, READY fix(`lastFix`). 006 `StartRequest`에 해당 필드가 없다. 날짜는 `prepareStart`가 만든 snapshot의 `localDate`·`zoneId`·`belongingWeek`를 기준으로 하고, 013도 snapshot 날짜로 "그날 것"을 판단한다.

불변식:
- `kind = ASSESSMENT` ⇒ `selection = null`, `checkIn = null`, `mode ≠ WATCH`, 인터벌 구성 없음(FR-003).
- `kind = INTERVAL` ⇒ `mode ≠ WATCH`, `policyInput`은 화면에 보인 `IntervalPlan`.
- `mode = PHONE` ⇔ `phonePosition ≠ null`.
- PHONE·PHONE_WATCH는 GPS READY에서만 만들 수 있다(SC-002).

유효 mode가 PHONE이고 profile 기본값과 draft의 `phonePosition`이 모두 null이면 화면의 Start를 비활성화한다. `PreRunStartRequestFactory`도 같은 불변식을 다시 검사해 요청을 만들지 않는다. 선택값은 시작이 성공한 뒤에만 `ProfileRepository.patch`로 `defaultPhonePosition`에 저장한다(FR-012, FR-013, SC-003).

1.1.0과 다른 점: `draftId`·`preparedAt`·`localDate`·`zoneId`·`lastFix`·`assessmentType`·`policy`를 요청 필드로 적었지만 006 `StartRequest`에는 없다. 위 표처럼 실제 필드에 맞췄다.

## 4. 소비 측 port

| 소비자 | port | 처리 |
| --- | --- | --- |
| 006 | `RunSessionController.start(request): DomainResult<RunId>` | PHONE_WATCH면 먼저 013의 워치 측정 시작 확인(최대 10초)으로 유효 방식을 확정한다. 이어 `StageRepository.prepareStart` → run 생성·정책 시작값 저장 → 엔진 → foreground service 순서로 처리한다. 005는 응답 대기 문구만 표시하고 타이머·fallback을 중복 구현하지 않는다(FR-033). 성공한 경우에만 draft를 지우고 선택한 방식·위치를 profile에 patch한다 |
| 004 | `StageRepository.prepareStart(start with mode = WATCH, runId = 발급값): DomainResult<RunStartSnapshot>` | 워치만일 때 005가 직접 부른다. 휴대폰 run은 만들지 않지만 RESERVED 재측정 교체를 적용하고 snapshot을 저장한다. snapshot의 `runId`는 요청의 `runId`와 같다 |
| 013 | `WatchPrepSender.send(request, snapshot): DomainResult<Unit>` | 워치에 준비값을 보관한다(013 FR-022·FR-036). 성공은 "워치가 보관했다"는 뜻이고 달리기 시작이 아니다. 성공하면 "워치에서 시작해 주세요" 표시, draft 삭제, 방식 patch |

워치만 순서: `IdGenerator.newId()`로 runId 발급 → `request.start.runId`에 넣음 → `prepareStart(request.start)` → 같은 runId의 snapshot → `WatchPrepSender.send(request, snapshot)`. 013은 runId 누락(`REQUIRED`)·불일치(`MISMATCH`)·WATCH가 아닌 방식이나 ASSESSMENT·INTERVAL 종류(`NOT_ALLOWED`)를 보완하지 않고 거절한다. 실패하면 draft를 유지하고 기본 방식을 바꾸지 않는다.

오류 처리:

GPS 인계는 006 RunSession 계약 1.2.0을 따른다. `start` 성공과 `Started`는 해당 추적 구독의 실제 위치 요청 등록 완료 뒤에만 나온다(첫 fix는 기다리지 않음). 005는 이를 확인한 뒤 준비 GPS 요청을 해제하며, 시작 실패면 draft를 유지한다. 실제 모니터·lifecycle 연결은 T037·T042·T062에서 검증한다.

| 출처 | 오류 | 005 처리 |
| --- | --- | --- |
| 004 | `Validation(SELECTION_STALE)`·`Validation(STAGE_NOT_READY)`·`Validation(CHALLENGE_UNAVAILABLE)` | 최신 `TodayRunPlan`을 다시 보여 주고 draft는 유지한다 |
| 006 | `Validation(NOT_ALLOWED, "runSession")` | 진행 중 run이 있다. 006 달리기 화면으로 보낸다 |
| 006 | `Validation(NOT_ALLOWED, "policy")` | 해당 종류의 `RunPolicy`가 등록되지 않았다. 시작 실패로 보여 주고 draft는 유지한다 |
| 006 | `Validation(FOREGROUND_START_FAILED, "foregroundService")` | 006이 run을 START_FAILED로 닫았다. 다시 시작할 수 있게 draft를 유지한다 |
| 006 | `Validation(LOCATION_REGISTRATION_FAILED, "location")` | 위치 요청 등록 실패·등록 전 구독 종료·시간 초과(5초씩 최대 두 번 대기). 006이 START_FAILED 종료를 처리하며, 005는 draft를 유지하고 재시도를 허용한다 |
| 013 | `Validation`·`Offline`·`Unavailable` | 워치 전달 실패. draft 유지 |

위치 권한·위치 서비스는 시작 전에 화면에서 권한 카드로 막는다. 006에는 별도 `LOCATION_UNAVAILABLE` 코드가 없다.

## 5. 006과 공유하는 값

005 내부 GPS port는 `PreRunGpsMonitor.observe(mode: RunMode): Flow<PreRunGpsReading>`다. `PreRunGpsReading(status, lastFix?, error?)`는 화면 판정·품질 로그에만 쓰고 시작 요청에는 넣지 않는다. 구현은 core/data `GpsFixMonitor`이며 006 `LocationUpdates`를 재사용한다. 화면은 STARTED에서만 수집하고, 시작 성공 또는 화면 이탈 시 수집을 취소한다. 006 추적 구독의 수명에는 영향을 주지 않는다. 이 port는 006 시작 API를 대체하지 않는다.

| 값 | 위치 | 쓰는 곳 |
| --- | --- | --- |
| `WindRules.STRONG_WIND_MPS = 5.0` | `core/domain/weather`(005 US4에서 추가) | 005 강풍 안내. 006 `TrackingRuleConfig.headwindMps` 기본값(지금 5.0 숫자)도 이 상수를 쓰도록 같은 task에서 바꾼다 |
| `LocationUpdates` | core/domain `tracking`(006 소유, 구현 `FusedLocationSource`) | 005 GPS 대기·위치 서비스 상태·날씨 위치, 006 추적. 005는 따로 위치 소스를 만들지 않는다 |
| `PreRunConfig.GPS_READY_ACCURACY_M = 20.0` | `core/domain/prerun` | 005, 013 워치 GPS 대기(013 FR-022 "005와 같은 정확도 기준") |

## 6. 화면 slot — app 모듈

feature/prerun은 다른 feature 모듈을 참조하지 않는다. `PreRunScreen`이 slot을 받고 app 모듈 `LearnRunNavHost`가 채운다.

| slot | 들어가는 composable | 보이는 때 |
| --- | --- | --- |
| `selectionPanel` | 004 `RunSelectionPanel(plan, selection, onSelectionChange, onReassess)` | 스테이지 모드. `onReassess`는 app이 003 재측정 route로 이어 준다 |
| `intervalSection` | 007 `IntervalPlanSection(plan)` | 선택 종류가 INTERVAL. CHALLENGE로 바꾸면 접고 plan을 버린다 |
| `assessmentGuide` | 003 `FirstAssessmentGuideCard(plan)` | 측정 모드, 화면 맨 위 |

자동 일시정지 설정 항목 `AutoPauseSettingItem`은 feature/prerun이 composable로 제공하고, app 모듈 `SettingsScreen`이 001 설정 뼈대의 "목표·달리기" 그룹에 넣는다.

## 7. 구현된 연동과 후속 확인 범위

| 항목 | 현재 상태 | 005 영향 |
| --- | --- | --- |
| ASSESSMENT `RunPolicy` 어댑터 | P8 T069에서 `AssessmentRunPolicy`가 기존 003 계획·종료 규칙을 재사용하도록 연결했고, app의 `AssessmentPolicyModule`이 등록한다. 006의 `RunContext.policyInput`은 저장된 목표·시작 snapshot으로 시작·재개·복구 종료 입력을 구성한다 | 005 요청은 `NoPolicyInput`을 유지한다. 실제 controller·Room 시작/종료와 복구를 자동 검증했다. 실제 GPS 멈춤·재개와 음성 재생 타이밍은 기기 확인 대상이다 |
| 004 인터벌 선택·시작 확정 | 004 Phase 7이 반영됐다. 실제 `RunSelectionPanel`에서 인터벌을 선택하고 `prepareStart`가 선택과 현재 사다리로 snapshot을 확정한다 | 기존 선행 조건은 해결됐다. P8에서 화면 전환과 실제 controller·Room 시작을 자동 검증했다 |
| 013 워치만 준비 전달 | P8 T063에서 `PhoneWatchPrepSender` → 기존 Data Layer 메시지 통로 → `WearMessageRouter` → `WatchPrepReceiver`·`StoredWatchPrepStore` → 보관 ACK를 연결했다. 실제 상태 provider와 sender는 `MainActivity`에서 주입한다 | 재측정 교체 목표 전달, ACK 누락 시 초안 보존, 같은 runId 재시도를 자동 검증했다. 실제 무선 통신·워치 재부팅 뒤 보관은 기기 확인 대상이며, 워치 단독 시작 gate·GPS·기록 엔진 전체는 013 US6 후속 범위다 |

### 병합 후 버그 보완 — S15P31E104-260

- 화면을 계속 연 채 체크인 유효 시간이 지나도 `PreRunDraftSession`이 시작 요청 조립·전달과 재확인 전에 만료를 검사한다. 만료된 답변·완료 시각·안내 이력은 새 draft에서 초기화하고 종류·단계·방식·휴대폰 위치 선택은 유지한다. 저장 성공 후 화면에 반영하며 `CHECK_IN_EXPIRED(checkIn)`으로 재체크인을 안내한다. 초기화 저장에 실패하면 기존 상태를 유지하고 출발하지 않는다.
- 워치 준비 전송은 ACK 수신 리스너 등록 완료를 확인한 뒤 수행한다. 등록 대기·실패·취소도 기존 준비 ACK 시간 제한에 포함하며, 전송 완료만으로 성공 처리하지 않는다. 휴대폰+워치 시작의 시각 보정·측정 시작도 같은 등록 순서를 따르며, 시각 보정 송신 시각은 등록 완료 직후에 기록한다. 이 보완은 기존 시작 요청 필드나 워치 메시지 형식을 바꾸지 않는다.
