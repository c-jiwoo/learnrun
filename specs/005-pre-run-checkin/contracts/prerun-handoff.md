# 005 Android 계약 1.1.0

시작 화면의 입력(003·004·006·007·013에서 받는 값)과 출력(006·013에 넘기는 값)이다. 표현 규칙은 [001 android-interfaces](../../001-foundation/contracts/android-interfaces.md), 필드 타입은 [data-model.md](../data-model.md), [004 stage-interfaces](../../004-stage-progression/contracts/stage-interfaces.md), [006 run-session](../../006-run-tracking-coach/contracts/run-session.md), [007 interval-plan](../../007-interval-running/contracts/interval-plan.md)을 따른다. 아래 signature는 port 계약이다. 013 쪽 이름은 013 plan에서 확정하며, 여기서는 005가 기대하는 모양을 적는다.

시작 버튼 연결의 소유자는 005다. 005는 `PreRunStartRequestFactory`로 006 `RunStartRequest`를 만들어 `RunSessionController.start`에 직접 넘긴다. 별도 `RunLauncher`·`PreRunHandoff` 타입은 두지 않는다.

## 1. 진입

```text
PreRunRoute.stage()                                  // 스테이지 홈·알림(012)에서 진입
PreRunRoute.assessment(type: FIRST | REASSESSMENT)   // 003 StageLockedContent, 003 재측정에서 진입
```

`PreRunRoute`는 feature/prerun에 있고 app 모듈 `LearnRunNavHost`가 등록한다. 다른 feature 모듈은 이 route를 직접 참조하지 않고 app 모듈이 넘긴 콜백으로 이동한다. 진입 후 004 `TodayRunPlan.readiness`로 다시 분기한다(FR-004): `NEEDS_ONBOARDING` → 002, `NEEDS_FIRST_ASSESSMENT` → 측정 모드, `NEEDS_LADDER_SELECTION` → 003 결과 화면의 선택 단계.

## 2. 입력

| 제공 | 계약 | 005가 쓰는 값 |
| --- | --- | --- |
| 004 | `ObserveTodayRunPlan(): Flow<TodayRunPlan>`(`android/core/data/.../stage/usecase/`), `ResolveRunSelection(plan, selection)`(`android/core/domain/.../stage/usecase/`), `StageRepository.prepareStart`(워치만), `RunSelectionPanel` composable(slot) | 종류·단계·목표·페이스·이번 주 회차, 재측정 교체 미리보기, 판정 중 표시, 워치만 전달용 snapshot |
| 003 | `AssessmentPlanFactory.create(profile, stage, clock): AssessmentPlan`, `FirstAssessmentGuideCard(plan)` composable(slot) | 측정 방식, 종료 조건, 목표·안전 상한, 첫 측정 문구(FR-001). 005는 내용을 만들지 않고 카드를 화면 맨 위에 붙인다. 카드 내용 확인은 003이 한다 |
| 007 | `IntervalPlanner.build(IntervalPlanInput): DomainResult<IntervalPlan>`, `IntervalPlanSection(plan)` composable(slot) | 종류가 INTERVAL일 때 구성 표시와 시작 요청의 `policyInput` |
| 006 | `FusedLocationSource`(`core/data/location`), `RunSessionController` | GPS 대기와 날씨 위치, 시작 명령 |
| 013 | `WatchStatusProvider.observe(): Flow<WatchStatus>` (`CONNECTED` / `NO_PERMISSION` / `DISCONNECTED` / `NOT_PAIRED`) | 방식 선택지·잠금 이유(FR-011) |
| 001 | `ProfileRepository`, `PermissionStateProvider` | 기본값(`defaultPhonePosition`은 1.1.0에서 nullable), 위치 권한 |

## 3. 출력 — RunStartRequest (`PreRunStartRequestFactory`)

시작 버튼(휴대폰만·휴대폰+워치) 또는 워치로 보내기(워치만)에서 만든다. 006 `RunStartRequest` = 001 `StartRequest` + `policy` + `policyInput`이다. 005가 채우는 값은 아래와 같고, 단계·목표·페이스는 004 `prepareStart`가 `selection`으로 다시 해석해 확정한다. 한 draft에서 한 번만 성공한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| draftId | Id | 같은 준비의 중복 시작·전달 방지 키 |
| preparedAt | Instant | 버튼을 누른 시각 |
| localDate, zoneId | LocalDate, ZoneId | 준비 날짜. 013 FR-036의 "그날 것" 판단용 |
| kind | `ASSESSMENT` / `MAINTENANCE` / `CHALLENGE` / `INTERVAL` | 001 RunRecord.kind |
| assessmentType | `FIRST` / `REASSESSMENT`? | ASSESSMENT만 |
| selection | RunSelection? | 004. ASSESSMENT면 null. `prepareStart`가 이 값으로 다시 해석한다 |
| preparedPlanVersion | Long? | 004 `TodayRunPlan.version` |
| checkIn | CheckIn? | 001 계약 1.1.0 형태(`pain`, `painAreas: List<String>`, `fatigue`, `recordedAt`). ASSESSMENT면 null |
| mode | RunMode | PHONE / PHONE_WATCH / WATCH |
| phonePosition | PhonePosition? | PHONE이면 필수, PHONE_WATCH·WATCH면 null |
| autoPause | Boolean | 이번 달리기 값. 001 계약 1.1.0 `RunStart.autoPause`로 저장된다 |
| weather | List<WeatherHour> | 화면에 보인 값. 실패면 `[]` |
| lastFix | `{at: Instant, accuracyMeters: Double}`? | PHONE·PHONE_WATCH의 READY fix. 006 시작 직후 품질 로그용 |
| policy | `STAGE` / `ASSESSMENT` / `INTERVAL` | 006 `RunPolicyKey`. INTERVAL이면 007 `IntervalPolicy`가 돈다 |
| policyInput | `AssessmentPlan` / `IntervalPlan` / null | ASSESSMENT는 003 plan, INTERVAL은 `intervalSection`에 보여 준 007 plan 그대로 |

불변식:
- `kind = ASSESSMENT` ⇒ `selection = null`, `checkIn = null`, `mode ≠ WATCH`, `policy = ASSESSMENT`, 인터벌 구성 없음(FR-003).
- `kind = INTERVAL` ⇒ `mode ≠ WATCH`, `policy = INTERVAL`, `policyInput`은 화면에 보인 `IntervalPlan`.
- `mode = PHONE` ⇔ `phonePosition ≠ null`.
- PHONE·PHONE_WATCH는 GPS READY에서만 만들 수 있다(SC-002).

유효 mode가 PHONE이고 profile 기본값과 draft의 `phonePosition`이 모두 null이면 화면의 Start를 비활성화한다. `PreRunStartRequestFactory`도 같은 불변식을 다시 검사해 요청을 만들지 않는다. 선택값은 `RunSessionController.start`가 성공한 뒤에만 `ProfileRepository.patch`로 `defaultPhonePosition`에 저장한다(FR-012, FR-013, SC-003).

## 4. 소비 측 port

| 소비자 | port | 처리 |
| --- | --- | --- |
| 006 | `RunSessionController.start(request: RunStartRequest): DomainResult<Id>` | 001 `StageRepository.prepareStart` → `RunRepository.start`(시작 조건 고정, 인터벌이면 `IntervalPolicy` 시작 저장) → foreground service(006 FR-037). 성공한 경우에만 005가 draft를 지우고 방식·위치를 profile에 patch한다 |
| 004 | `StageRepository.prepareStart(request with mode = WATCH): RunStartSnapshot` | 워치만일 때 005가 직접 부른다. 휴대폰 run은 만들지 않지만 RESERVED 재측정 교체를 적용한 snapshot을 돌려준다 |
| 013 | `WatchPrepSender.send(request: RunStartRequest, snapshot: RunStartSnapshot): DomainResult<Unit>` | 워치에 "워치 저장 선택"으로 보관(013 FR-022·FR-036). 목표는 snapshot의 교체 반영 값을 쓴다(FR-016). 성공하면 "워치에서 시작해 주세요" 표시, draft 삭제, 방식 patch |

오류는 004의 `SELECTION_STALE`·`CHALLENGE_UNAVAILABLE`·`STAGE_NOT_READY`를 그대로 받는다. 005는 최신 `TodayRunPlan`을 다시 보여 주고 draft는 유지한다. GPS·권한 오류(`Validation(LOCATION_UNAVAILABLE)`)는 권한 카드로 바꾼다.

## 5. 006과 공유하는 값

| 값 | 위치 | 쓰는 곳 |
| --- | --- | --- |
| `WindRules.STRONG_WIND_MPS = 5.0` | `core/domain/weather` | 005 강풍 안내, 006 맞바람 안내 |
| `FusedLocationSource` | `core/data/location`(006 소유) | 005 GPS 대기·날씨 위치, 006 추적. 005는 따로 위치 소스를 만들지 않는다 |
| `PreRunConfig.GPS_READY_ACCURACY_M = 20.0` | `core/domain/prerun` | 005, 013 워치 GPS 대기(013 FR-022 "005와 같은 정확도 기준") |

## 6. 화면 slot — app 모듈

feature/prerun은 다른 feature 모듈을 참조하지 않는다. `PreRunScreen`이 slot을 받고 app 모듈 `LearnRunNavHost`가 채운다.

| slot | 들어가는 composable | 보이는 때 |
| --- | --- | --- |
| `selectionPanel` | 004 `RunSelectionPanel(plan, selection, onSelectionChange)` | 스테이지 모드 |
| `intervalSection` | 007 `IntervalPlanSection(plan)` | 선택 종류가 INTERVAL. CHALLENGE로 바꾸면 접고 plan을 버린다 |
| `assessmentGuide` | 003 `FirstAssessmentGuideCard(plan)` | 측정 모드, 화면 맨 위 |

자동 일시정지 설정 항목 `AutoPauseSettingItem`은 feature/prerun이 composable로 제공하고, app 모듈 `SettingsScreen`이 001 설정 뼈대의 "목표·달리기" 그룹에 넣는다.
