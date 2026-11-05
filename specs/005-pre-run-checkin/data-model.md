# 005 데이터 모델

공통 타입과 001 엔티티는 [001 data-model](../001-foundation/data-model.md)을 따른다. 005는 출발 전 임시 상태만 새로 두고, 출발 순간 그 값을 001 엔티티로 넘긴다. 서버 DB 표는 추가하지 않는다.

| 001 엔티티 | 005의 역할 |
| --- | --- |
| §2 UserProfile | `defaultRunMode`, `defaultPhonePosition`(계약 1.1.0에서 nullable, 처음 사용자의 미선택 상태는 null), `autoPause`를 읽고 쓴다(FR-012, FR-013, FR-029~031) |
| §5 RunRecord | 출발 시 `mode`, `phonePosition`, `autoPause`, `weather`, `checkIn`이 들어가도록 006 `RunStartRequest`로 넘긴다. 작성은 006·013 |
| §12 CheckIn | 체크인 값의 최종 저장 형태(계약 1.1.0 `painAreas` 목록). 측정은 null |
| §13 PermissionState | 위치 권한 확인과 권한 카드 |
| §4 StageState 등 | 직접 읽지 않고 004 `TodayRunPlan`을 통해 본다 |

## 1. PreRunDraft (005 신규, spec "러닝 전 준비 상태")

저장: Room `prerun_drafts`만. 사용자당 최대 한 행(PK `userId`). 서버에 올리지 않는다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | 소유자. 계정 잠금은 001 로그아웃 규칙을 따른다 |
| draftId | Id | 준비 한 번의 식별자. 안내 노출 여부를 묶는 단위 |
| mode | `STAGE` / `ASSESSMENT` | 화면 모드. ASSESSMENT면 체크인·종류 선택 필드를 쓰지 않는다 |
| assessmentType | `MeasurementType`(`FIRST` / `REASSESSMENT`)? | ASSESSMENT면 필수 |
| selectionKind | `RunKind`? | `MAINTENANCE`/`CHALLENGE`/`INTERVAL`만 쓴다. 004 `RunSelection.kind`(`RunSlotKind`)와 같은 이름으로 바꿔 쓴다. STAGE에서 사용자가 바꿨을 때만 저장, 없으면 004 기본값 |
| selectionLowerStage | Int? | 004 `RunSelection.stage = Lower(n)`의 n. null이면 Current |
| selectionChallengeTarget | Int? | 004 `RunSelection.challengeTargetStage`. 홈에서 고른 기록 도전 단계(004 FR-019). null이면 바로 다음 단계 도전이거나 도전이 아니다. 홈에서 도전 단계를 넘겨받아 열면 남은 선택보다 먼저 이 값으로 기록 도전을 저장하고, 도전 단계 없이 열면 남은 값을 지운다 (2026-11-05, Room 20) |
| pain | Boolean? | STAGE에서 필수 입력(FR-006). 미응답 null |
| painAreas | Set<PainArea> | pain = true일 때만 값 허용, 선택 항목(빈 집합 가능). pain = false로 바꾸면 비운다 |
| fatigue | Int? | 1~5. STAGE에서 필수 입력 |
| checkInCompletedAt | Instant? | pain·fatigue를 모두 답하고 "다음"을 누른 시각. 이때 통증 안내(FR-007)를 보여 준다. 답을 고치면 비우고 다시 "다음"을 눌러야 채운다. 시작 요청은 이 값이 있어야 만든다 |
| runMode | RunMode? | 이번 준비에서 고른 값. null이면 profile 기본값 |
| phonePosition | PhonePosition? | 미선택 또는 PHONE이 아닌 방식이면 null. 유효 runMode = PHONE으로 시작할 때는 반드시 값이 있어야 함 |
| painNoticeShownAt, windNoticeShownAt, gpsJumpNoticeShownAt | Instant? | 안내 한 번 노출(SC-005) |
| createdAt, updatedAt | Instant | Clock 주입 |

만료: `checkInCompletedAt + 30분 < now`이면 읽을 때 행을 지우고 새 draft로 시작한다(FR-009). 체크인 전 draft는 화면을 떠나면 버린다. ASSESSMENT draft는 체크인이 없으므로 화면을 떠나면 버린다. 단, 강풍·GPS 안내를 이미 보였으면 답과 선택만 비우고 `windNoticeShownAt`·`gpsJumpNoticeShownAt`은 남겨 재진입 때 다시 띄우지 않는다(SC-005). 체크인 전 draft는 `updatedAt + 30분 < now`이면 읽을 때 지운다.

상태 전이:

```text
(없음) → OPEN(생성) → CHECKED_IN(checkInCompletedAt 기록)
CHECKED_IN → EXPIRED(30분 경과, 삭제) → (없음)
OPEN|CHECKED_IN → STARTED(run 시작 또는 워치 전달 성공, 삭제) → (없음)
```

## 2. PreRunState (값 타입, 화면 상태)

`ObservePreRunState()`가 내는 화면 모델. 저장하지 않는다.

| 필드 | 타입 | 출처 |
| --- | --- | --- |
| screenMode | `STAGE` / `ASSESSMENT` / `REDIRECT_ONBOARDING` / `REDIRECT_LADDER_SELECTION` | 004 `TodayRunPlan.readiness`(`StageReadiness`)와 진입 경로(FR-004) |
| error | DomainError? | 측정 계획 생성 실패 또는 필수 profile·stage 누락. 오류가 있으면 시작 요청을 만들지 않는다 |
| todayPlan | TodayRunPlan? | 004 `TodayRunPlanReader.observe()`. STAGE만 |
| selection | RunSelection? | draft의 `selectionKind`·`selectionLowerStage`·`selectionChallengeTarget`, 없으면 `todayPlan.defaultSelection`. STAGE만. 시작 화면은 기록 도전을 새로 고르지 않고 넘겨받은 도전을 기록 유지로 바꾸는 것만 받는다(FR-032) |
| resolvedTarget | ResolvedRunTarget? | 004 `ResolveRunSelection()(plan, selection)`. 실패(`SELECTION_STALE` 등)면 null이고 기본 선택으로 되돌린다 |
| weekOrdinal | Int? | `todayPlan.completedRuns + 1`(FR-001) |
| assessmentPlan | AssessmentPlan? | 003 `AssessmentPlanFactory.create(profile, stage)`의 Success 값. `FirstAssessmentGuideCard(plan)`에 넘기고 시작 요청은 003 `AssessmentStartMapper.toStartRequest`로 만든다(`policyInput`은 `NoPolicyInput`). ASSESSMENT만 |
| intervalPlan | IntervalPlan? | 007 `IntervalPlanner.build(IntervalPlanInput)`. 선택 종류가 INTERVAL일 때만. `IntervalPlanSection(plan)`에 넘기고 시작 요청 `policyInput`에 그대로 쓴다 |
| checkIn | `{pain, painAreas, fatigue, complete}` | draft |
| runModeOptions | List<`{mode, enabled, lockReason?}`> | `RunModePolicy`(FR-011, FR-015) |
| runModeSummary | `{mode, phonePosition?, autoPause, expanded}` | §1·profile, research §7 |
| weather | `Loading` / `Loaded(hours: List<WeatherHour>, strongWind: Boolean)` / `Unavailable` | `WeatherRepository` |
| gps | `GpsStatus` | research §1. 워치만이면 `NOT_USED` |
| waitingForWatchStart | Boolean | 유효 방식이 PHONE_WATCH이고 006 시작 응답을 기다리는 동안만 true. 요청 성공·실패·취소 시 false이며 Room에는 저장하지 않는다. 최대 10초 확인·fallback은 013·006이 수행하고 005는 시작 바의 대기 문구와 비활성 버튼만 표시한다(FR-033) |
| primaryAction | `Start(enabled)` / `SendToWatch(enabled)` / `PermissionCard(kind: PERMISSION/LOCATION_OFF)` | 아래 규칙 |

`primaryAction` 규칙:
- runMode = WATCH → `SendToWatch(enabled = 체크인 완료(STAGE) && 방식 잠금 아님)`.
- 위치 권한 NONE → `PermissionCard(PERMISSION)`, 위치 서비스 꺼짐 → `PermissionCard(LOCATION_OFF)`(FR-021).
- 그 외 → `Start(enabled = gps == READY && (ASSESSMENT || 체크인 완료) && 방식 잠금 아님 && (runMode != PHONE || phonePosition != null) && screenMode ∈ {STAGE, ASSESSMENT})`.

`runMode`와 `phonePosition`은 draft 값이 있으면 우선하고 없으면 profile 기본값을 쓴 유효값이다. `PreRunStartRequestFactory`도 같은 조건을 검사해 `runMode = PHONE && phonePosition = null`이면 요청을 만들지 않는다(FR-012, SC-003).

## 3. RunModeLock (값 타입)

| lockReason | 대상 방식 | 조건 | 문구 |
| --- | --- | --- | --- |
| `WATCH_NOT_CONNECTED` | PHONE_WATCH, WATCH | 013 `WatchStatus.NOT_PAIRED`. 방식 선택 자체를 숨기고 PHONE 고정 | — |
| `WATCH_PERMISSION` | PHONE_WATCH, WATCH | 013 `WatchStatus.NO_PERMISSION` | "워치에서 측정 권한을 허용해 주세요" + 설정 이동(US2-8) |
| `WATCH_DISCONNECTED` | PHONE_WATCH, WATCH | 013 `WatchStatus.DISCONNECTED` | "워치 연결이 끊겼어요" + 설정 이동(US2-8) |
| `INTERVAL_NEEDS_PHONE` | WATCH | 선택 종류 INTERVAL | "인터벌은 휴대폰을 들고 달려야 해요" |
| `ASSESSMENT_NEEDS_PHONE` | WATCH | 측정 모드 | "실력 재기는 휴대폰을 들고 달려야 해요" |

워치 방식은 `WatchStatus.CONNECTED`(`canUseWatchModes`)일 때만 고를 수 있다. 판단 기준은 013 현재 상태이며 `UserProfile.watchConnected`(연결 이력)로 대신하지 않는다.

## 4. WeatherCache (005 신규, spec "날씨 정보")

저장: Room `weather_cache`만. 사용자당 한 행.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | 소유자 |
| fetchedAt | Instant | 앱이 응답을 받은 시각. 1시간 유효(FR-027) |
| queryLatitude, queryLongitude | Double | 소수 둘째 자리로 줄인 질의 좌표. 10km 재요청 판단용(FR-028). run에는 넣지 않는다 |
| issuedAt | Instant | 기상청 발표 시각(서버 응답) |
| hours | List<WeatherHour> | 001 `{at, windSpeedMps, windDirectionDegrees}`. 정시 오름차순, 최대 3개 |

검증: `windSpeedMps ≥ 0`, `0 ≤ windDirectionDegrees < 360`(001). 실패 응답은 저장하지 않는다. 오래된 행은 다시 받지 못하면 화면에 쓰지 않는다.

강풍 판단: `hours.any { it.windSpeedMps ≥ 5.0 }`(research §10).

## 5. PainArea (값 범위)

`KNEE`, `ANKLE`, `SOLE`, `SHIN`, `CALF`, `THIGH`, `LOWER_BACK`, `OTHER`. 001 계약 1.1.0 `CheckIn.painAreas: List<String>`의 값 범위다. 위 순서대로 목록에 넣는다.

## 6. 출발 시 매핑

| 005 값 | 001 저장 위치 | 비고 |
| --- | --- | --- |
| pain, painAreas, fatigue, checkInCompletedAt | `StartRequest.checkIn: CheckInInput` `{pain, painAreas, fatigue, recordedAt}` → RunStart.checkIn | 측정은 null(FR-005). runId는 저장할 때 `CheckInInput.toCheckIn(runId)`로 붙는다 |
| runMode | RunStart.mode | |
| phonePosition | RunStart.phonePosition | PHONE이면 필수, 그 외 null(FR-012, FR-014) |
| weather.hours | `StartRequest.weather` → Tracking.weather | 실패면 `[]`(FR-026) |
| selection, todayPlan.version | `StartRequest.selection`·`preparedPlanVersion` → RunStart 스테이지·목표 필드 | 004 `prepareStart`가 최종 해석(워치만은 005가 직접 불러 교체 반영 snapshot을 워치로 보냄) |
| assessmentPlan | `StartRequest.goalSnapshot`(003 `AssessmentStartMapper`) | `policyInput`은 `NoPolicyInput` |
| intervalPlan | `RunStartRequest.policyInput` | 006이 정책 시작 상태로 저장(007은 계획 `intervals`·`intervalSummary`). `policy`는 `start.kind`로 정해진다 |
| 워치만 runId | `StartRequest.runId` = snapshot.runId | 005가 `IdGenerator`로 한 번 발급한다(013 contracts/watch-prerun.md §2). 휴대폰 run은 null로 두고 004가 발급한다 |
| autoPause | profile.autoPause(즉시), RunStart.autoPause | 001 계약 1.1.0(FR-031) |
| runMode, phonePosition | profile.defaultRunMode, defaultPhonePosition | 출발·전달에 성공했을 때 patch(FR-013, US2-3) |

## 7. 검증 규칙 요약 (FR 매핑)

| 규칙 | FR |
| --- | --- |
| STAGE는 pain·fatigue 없으면 진행 불가, painAreas는 선택 | FR-005, FR-006, Edge Cases |
| 측정은 체크인·종류 선택 없음, 인터벌 전환 불가 | FR-002, FR-003, FR-005 |
| PHONE이면 휴대폰 위치 필수, 미선택이면 Start 비활성·요청 생성 거부 | FR-002, FR-012, FR-014, SC-003 |
| 워치만은 인터벌·측정에서 잠금 | FR-011, FR-015 |
| GPS READY 전 Start 비활성 | FR-017, SC-002 |
| 권한·위치 서비스 없으면 Start 자리에 권한 카드 | FR-021 |
| 날씨 실패가 Start를 막지 않음 | FR-026, SC-007 |
| 안내 3종은 draft당 한 번 | FR-007, FR-019, FR-024, SC-005 |
