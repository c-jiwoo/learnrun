# 005 Android 계약 1.0.0

시작 화면의 입력(003·004·013에서 받는 값)과 출력(006·013에 넘기는 값)이다. 표현 규칙은 [001 android-interfaces](../../001-foundation/contracts/android-interfaces.md), 필드 타입은 [data-model.md](../data-model.md)와 [004 stage-interfaces](../../004-stage-progression/contracts/stage-interfaces.md)를 따른다. 아래 signature는 port 계약이다. 006·013 쪽 이름은 각 plan에서 확정하며, 여기서는 005가 기대하는 모양을 적는다.

## 1. 진입

```text
PreRunRoute.stage()                                  // 스테이지 홈·알림(012)에서 진입
PreRunRoute.assessment(type: FIRST | REASSESSMENT)   // 004 잠금 화면, 003 재측정에서 진입
```

진입 후 004 `TodayRunPlan.readiness`로 다시 분기한다(FR-004): `NEEDS_ONBOARDING` → 002, `NEEDS_FIRST_ASSESSMENT` → 측정 모드, `NEEDS_LADDER_SELECTION` → 003 결과 화면의 선택 단계.

## 2. 입력

| 제공 | 계약 | 005가 쓰는 값 |
| --- | --- | --- |
| 004 | `ObserveTodayRunPlan(): Flow<TodayRunPlan>`, `ResolveRunSelection(plan, selection)`, `RunSelectionPanel` composable | 종류·단계·목표·페이스·이번 주 회차, 재측정 교체 미리보기, 판정 중 표시 |
| 003 | `ObserveAssessmentGuide(type): Flow<AssessmentGuide>`와 `AssessmentGuideCard` composable | 측정 방식, 종료 조건, 목표·안전 상한, 첫 측정 문구(FR-001). 005는 내용을 만들지 않고 화면 맨 위에 둔다 |
| 013 | `WatchStatusProvider.observe(): Flow<WatchStatus>` (`CONNECTED` / `NO_PERMISSION` / `DISCONNECTED` / `NOT_PAIRED`) | 방식 선택지·잠금 이유(FR-011) |
| 001 | `ProfileRepository`, `PermissionStateProvider`, `RunRepository.observePage` | 기본값, 위치 권한, 휴대폰 위치 선택 이력 |

## 3. 출력 — PreRunHandoff

시작 버튼(휴대폰만·휴대폰+워치) 또는 워치로 보내기(워치만)에서 만든다. 한 draft에서 한 번만 성공한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| draftId | Id | 같은 준비의 중복 전달 방지 키 |
| preparedAt | Instant | 버튼을 누른 시각 |
| localDate, zoneId | LocalDate, ZoneId | 준비 날짜. 013 FR-036의 "그날 것" 판단용 |
| runKind | `ASSESSMENT` / `MAINTENANCE` / `CHALLENGE` / `INTERVAL` | 001 RunRecord.kind |
| assessmentType | `FIRST` / `REASSESSMENT`? | ASSESSMENT만 |
| selection | RunSelection? | 004. ASSESSMENT면 null. `prepareStart`가 이 값으로 다시 해석한다 |
| resolvedTarget | ResolvedRunTarget? | 004. 화면에 보인 목표·페이스·단계. 워치만에서는 워치 시작 조건의 원본 |
| planVersion | Long? | 004 `TodayRunPlan.version` |
| assessmentGuide | AssessmentGuide? | ASSESSMENT만. 종료 목표·안전 상한은 003 값 그대로 |
| checkIn | CheckIn? | 001 형태. ASSESSMENT면 null. `painArea`는 research §11 직렬화 |
| runMode | RunMode | PHONE / PHONE_WATCH / WATCH |
| phonePosition | PhonePosition? | PHONE일 때만 |
| autoPause | Boolean | 이번 달리기 값(= 직전 profile 값) |
| weather | List<WeatherHour> | 실패면 `[]` |
| lastFix | `{at: Instant, accuracyMeters: Double}`? | PHONE·PHONE_WATCH의 READY fix. 006 시작 직후 품질 로그용 |

불변식:
- `runKind = ASSESSMENT` ⇒ `selection = null`, `checkIn = null`, `runMode ≠ WATCH`.
- `runKind = INTERVAL` ⇒ `runMode ≠ WATCH`, `resolvedTarget.intervalStyle ≠ null`.
- `runMode = PHONE` ⇔ `phonePosition ≠ null`.
- PHONE·PHONE_WATCH는 GPS READY에서만 만들 수 있다(SC-002).

## 4. 소비 측 port

| 소비자 | 기대하는 port | 처리 |
| --- | --- | --- |
| 006 | `RunLauncher.start(handoff: PreRunHandoff): DomainResult<RunId>` | 같은 로컬 트랜잭션에서 001 `StageRepository.prepareStart`와 `RunRepository.start`를 호출해 run id·시작 조건을 저장하고 foreground service를 띄운다(006 FR-037). 성공하면 005가 draft를 지우고 방식·위치를 profile에 patch한다 |
| 013 | `WatchPrepSender.send(handoff: PreRunHandoff): DomainResult<Unit>` | 워치에 "워치 저장 선택"으로 보관(013 FR-022·FR-036). 성공하면 "워치에서 시작해 주세요" 표시, draft 삭제 |

`RunLauncher.start` 오류는 004의 `SELECTION_STALE`·`CHALLENGE_UNAVAILABLE`·`STAGE_NOT_READY`를 그대로 전달한다. 005는 최신 `TodayRunPlan`을 다시 보여 주고 draft는 유지한다. GPS·권한 오류(`Validation(LOCATION_UNAVAILABLE)`)는 권한 카드로 바꾼다.

## 5. 006과 공유하는 값

| 값 | 위치 | 쓰는 곳 |
| --- | --- | --- |
| `WindRules.STRONG_WIND_MPS = 5.0` | `core/domain/weather` | 005 강풍 안내, 006 맞바람 안내 |
| `LocationSource` | `core/data/prerun/location` | 005 GPS 대기, 006 추적. 006이 다른 adapter를 쓰면 같은 정확도 기준으로 맞춘다 |
| `PreRunConfig.GPS_READY_ACCURACY_M = 20.0` | `core/domain/prerun` | 005, 013 워치 GPS 대기(013 FR-022 "005와 같은 정확도 기준") |
