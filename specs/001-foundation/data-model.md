> 2026-11-13(S15P31E104-550): 서버는 새 Flyway 마이그레이션으로 친구 표(`friend_*`, `friendships`)와 `user_profiles.friend_notification_public`·`friend_notification_receive`·`friend_share_prompted_at`을 삭제했다. 앱은 Room 27→28 AutoMigration으로 친구 캐시 표와 프로필의 친구 열을 삭제했다. 구버전 프로필 요청의 세 친구 키는 받아서 무시하고, 응답에는 `friendNotificationPublic: false`만 고정값으로 남긴다. `push_devices`는 018 주간 리포트용으로 유지한다.

﻿# 공통 데이터 모델 1.1.0

001의 Key Entities 18개 항목을 아래에 모두 매핑한다(2026-11-06에 여정·고정 시간 안 거리 기록을 더했다). 이름·뜻은 spec을 따르고 저장용 식별자·revision만 추가한다. `?`는 null 허용이며 그 외 필드는 필수다. 목록은 기본 `[]`이고 `null`은 미측정·해당 없음·아직 미확정을 뜻한다. 0으로 대체하지 않는다.

**1.1.0 개정(2026-10-19)**: 002~012 plan이 요청한 항목을 선택 필드로 더했다(minor). 기존 필드는 지우거나 이름을 바꾸지 않는다. 대체되는 `Report.splitPaceVariationSecPerKm`, `CheckIn.painArea`는 deprecated로 남기고 새 값은 `splitPaceCv`, `painAreas`에 쓴다. 1.0.0 payload에 없는 필드는 null·빈 목록으로 읽는다. 바뀐 곳은 표 안에 `(1.1.0)`으로 표시했고, 새 하위 타입은 17절에 모았다. 출시 전이라 Room은 1.1.0을 포함한 schema 1로 시작하고, 서버는 1.1.0 열을 별도 Flyway migration으로 더한다.

**1.7.0 개정(2026-11-09, 늘리기 판정 근거)**: (2026-11-16 폐기, S15P31E104-622: 두 필드는 쓰지 않음(deprecated)이며 Room·Flyway·DTO에 만들지 않는다.) `FixedTimeDistanceMeasurement.gapDistanceMeters: Meters?`와 `Report.paceCollapsed: Boolean?`를 더한다. 모두 선택 필드이며 이전 클라이언트가 생략한 값과 기존 행은 null로 둔다. 계산·판정은 009가 맡고, 저장한 값을 재열람·다른 기기에서 다시 계산하지 않는다. Room·Flyway에 새 migration이 필요하다.

**1.6.0 개정(2026-11-06, 스테이지 규칙 개편)**: 스테이지 축을 `DURATION`(시간 고정)·`DISTANCE`(거리 고정) 두 개로 줄이고 여정(`Journey`, 4-1절)을 더했다. 스테이지 상태·시작 조건에 `journeyId`·`journeyKind`를, 러닝 기록에 `maxContinuousDistanceMeters`와 고정 시간 안 거리(`FixedTimeDistanceMeasurement`, 8-1절)를 더했다. 스테이지 번호는 여정마다 1~30이고, 교체할 때 번호를 이어 붙이던 규칙은 없앴다. 사다리 추천·교체 예약의 `EASIER`·`KEEP`·`RESERVED`·`KEPT`·`NEXT_STAGE_RUN`은 새로 쓰지 않는다. 프로필 `Axis`는 그대로다. 배포 전 테스트 계정은 마지막으로 적용한 유효 측정값으로 새 첫 여정을 만들고, 러닝 기록·XP는 그대로 두며 따로 옮기지 않는다. 계산 규칙은 004의 여정 규칙이 정한다. 서버와 앱은 같이 배포하고 서버만 먼저 올려 두는 기간은 없다. 서버는 배포 첫날부터 더 쓰지 않는 값을 새 행에서 거절하고, 테스트 계정은 다음 조회 때 004 FR-043으로 첫 여정을 만든다(2026-11-06).

## 공통 타입·저장 원칙

| 타입 | 표현·검증 |
| --- | --- |
| `Id` | UUIDv4. Room TEXT, PostgreSQL uuid. 사용자 소유 엔티티에는 `userId: Id`를 둔다. 다른 계정의 FK를 허용하지 않는다. |
| `Instant` | UTC RFC3339 문자열, Room epoch millis INTEGER, PostgreSQL timestamptz. 시각 비교는 UTC로 한다(FR-022). |
| `LocalDate`, `ZoneId`, `LocalTime` | ISO 날짜, IANA zone id, HH:mm:ss. Room TEXT, PostgreSQL date/text/time. |
| `DurationMs`, `Meters`, `Kg`, `Pace` | Long ms ≥0, Double m ≥0, Decimal kg >0, Double sec/km >0. NaN·Infinity는 거절한다. |
| `Axis` | 프로필 목표 종류. 새로 저장하는 값은 `DURATION`(시간 고정)·`DISTANCE`(거리 고정) 둘이다(2026-11-09, 002 FR-004). 화면에서 고른 값을 그대로 저장한다. `RECORD`(기록 줄이기)·`WEIGHT`(체중 줄이기)는 예전에 저장한 프로필·기록을 읽으려고 남긴 읽기용 값이다. |
| `StageAxis` | 스테이지·여정·사다리·주간 안내의 축. (1.6.0) `DURATION`(시간 고정)·`DISTANCE`(거리 고정)만 새로 쓴다. 프로필 → 스테이지 경계(앱 `ProfileStageTarget`, 서버 `Axis.stageAxis()`)에서 `DURATION` X분 → `DURATION` X분, `DISTANCE` Xkm → `DISTANCE` Xkm, `RECORD` Xkm Y분 → `DISTANCE` Xkm + `targetTimeMs` Y, `WEIGHT` → `DURATION` 30분으로 바꾼다. 시간·거리 값이 없으면 `DURATION` 30분, `DISTANCE` 5km다. 1.6.0 전에 저장된 스테이지 `RECORD`는 `DISTANCE` + 목표 기록으로 읽고 새로 쓰지 않는다. 체중 전용 스테이지는 없다. |
| `JourneyKind` | (1.6.0) `EXTEND`(늘리기, `DURATION`), `REDUCE`(줄이기, `DISTANCE`), `HOLD`(버티기, 두 축 모두 가능). |
| `Goal` | `{axis, durationMs?, distanceMeters?, targetTimeMs?, targetWeightKg?, periodWeeks?}`. 축에 맞는 값만 채운다. (1.1.0) RECORD는 distanceMeters 필수·targetTimeMs 선택, WEIGHT는 targetWeightKg·periodWeeks가 각각 선택이다(2026-11-09부터 두 값은 읽기용, 새 목표는 아래 DURATION·DISTANCE 규칙과 002 FR-005를 따른다). DURATION·DISTANCE는 해당 값 하나를 채운다. profile의 목표 값 자체는 선택이다. (1.6.0) DURATION은 durationMs(고정 시간)에 그 시간 안 목표 거리 distanceMeters를, DISTANCE는 distanceMeters(고정 거리)에 목표 기록 targetTimeMs를 선택으로 더 둘 수 있다. 스테이지 목표에서는 늘리기가 durationMs·distanceMeters, 줄이기가 distanceMeters·targetTimeMs를 모두 채우고, 버티기는 고정값 하나만 채운다. |
| `PaceRange` | `{fastSecPerKm: Double, slowSecPerKm: Double}`, 0 < fast ≤ slow. |
| `RunMode`, `PhonePosition` | `PHONE`, `PHONE_WATCH`, `WATCH`; `POCKET`, `ARMBAND`, `HAND`. `WATCH`(워치만)는 2026-11-16 삭제한 방식이라 이전 기록 읽기용으로만 남기고 새 러닝·`defaultRunMode`에는 쓰지 않는다(S15P31E104-622). |
| 서버 메타데이터 | 동기화 엔티티에 `revision: Long`, `updatedAt: Instant`, `changeSeq: Long`. 서버가 발급하며 client 시각으로 덮어쓰지 않는다. |

Room은 화면 조회의 기준이고 PostgreSQL은 계정 간 접근 통제와 다중 기기 복원의 원본이다. Room에서는 하위 표로 정규화하고 서버에서는 조회 키·상태는 열, 시작 snapshot·시계열은 검증된 JSONB로 저장한다. JSONB도 아래 타입과 OpenAPI 계약 검사를 통과해야 한다. 모든 목록에는 안정적인 순서 또는 sample id를 둔다.

## 1. 사용자(계정) — User

저장: Room `users`(현재 계정 캐시), PostgreSQL `users`. 사용자 1:N run·consent, 1:1 profile, 1:0..1 stage.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id, provider, providerSubject | Id, `GOOGLE`, String | 서버만 providerSubject를 보관한다. `(provider, providerSubject)` unique. Google `sub` 사용. |
| nickname | String | 양끝 공백 정리·NFC 정규화 후 한글(완성형)·영문·숫자 2~12자, 영문 대소문자를 무시하고 중복 금지(FR-002). 겹침은 `nickname_key`(소문자) 유일 제약으로 막는다(2026-11-13, 019 FR-002·003, 이전: Unicode 문자 2~12자 중복 허용). |
| createdAt, deletionRequestedAt | Instant, Instant? | 가입 성공 트랜잭션 시각. 삭제 요청은 되돌리지 않는다. |
| status, purgeAt | `ACTIVE/DELETION_PENDING`, Instant? | 요청 즉시 DELETION_PENDING·session 폐기, purgeAt = 요청 + 30일(FR-004). |
| ageVerifiedAt, ageVerifiedOn | Instant, LocalDate | 서버 만 14세 검사 통과 증거. 입력 birthDate는 가입 검증 후 폐기한다(FR-005). |
| dataResetAt | Instant? | (2026-10-30, US7) 마지막 기록 초기화 시각. 초기화한 적이 없으면 null. 로그인 응답 `TokenPair.dataResetAt`으로 내보내 다른 기기가 잠가 둔 이전 DB를 지우게 한다(FR-034, 18절). |
| accountHint | String | (1.1.0) 서버가 계정마다 만든 무작위 값의 SHA-256 앞 16자(hex). 로그인 응답(`TokenPair.accountHint`)으로 받아 기기에 보관한다. 012 탈퇴 FCM 메시지 대조용으로 더했으나 2026-10-22 012가 서버 푸시(FCM)를 뺐고, 지금은 018 주간 리포트 push가 읽는다. 서버가 FCM data에 받는 사람의 accountHint를 넣고, 앱은 기기에 보관한 값과 다르면(로그아웃·계정 전환 뒤 늦게 온 메시지) 표시하지 않는다(018 contracts/android-interfaces.md). 계정 식별자로 쓰지 않는다. |

삭제 완료는 행 제거로 표현한다. 30일 내 Google subject 재가입·복구를 막는다. 보관 데이터는 서비스 조회에서 격리하며 기간 종료 시 원본·복제본·개인 로그·백업 복원 절차까지 삭제 정책을 적용한다. 011의 가명 학습 데이터는 별도 보관 정책과 철회 규칙을 따른다. 로그인 실패·가입 취소는 User를 만들지 않는다.

## 2. 사용자 프로필 — UserProfile

저장: Room/PostgreSQL `user_profiles`. PK/FK `userId`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| experience, continuousRunAnswerMinutes | `NEW/PAST/CURRENT`?, Int? | 온보딩 전 null. `continuousRunAnswerMinutes`는 002 맞춤 질문 삭제(2026-11-16, S15P31E104-622)로 쓰지 않는다. 이전 값은 읽기만 하고 온보딩 완료 검사에 넣지 않는다. |
| axis, targetDistanceMeters, goal | Axis?, Meters?, Goal? | 새로 저장하는 axis는 DURATION·DISTANCE다(2026-11-09). targetDistanceMeters는 예전 RECORD 프로필의 값이라 RECORD이면 >0 필수이고, 새 프로필에는 채우지 않는다. goal.axis는 axis와 같고 목표 기록의 거리도 일치한다. |
| weeklyFrequency | Int? | 온보딩 완료 시 필수, 1~7(2026-11-03, 계약 1.4.0에서 2~5를 넓힘). |
| currentWeightKg, birthYear | Kg?, Int? | 체중은 선택. 생년은 현재 연도 이하 양수이며 심박 계산용 선택값이다. 가입 나이 검증을 대체하지 않는다. |
| defaultRunMode, defaultPhonePosition | RunMode, PhonePosition? | 러닝 방식 기본 PHONE. (1.1.0) 휴대폰 위치는 첫 사용자 null이고 출발에 성공하면 005가 채운다. |
| notificationTime, notificationDays | LocalTime?, Set<Int> | ISO 요일 1~7, 중복 금지. 알림 선택 시 시간·요일을 함께 저장한다. 켜짐 여부는 012 소유다. |
| watchConnected | Boolean | (2026-11-16 쓰지 않음, S15P31E104-622: 013 FR-004 삭제. 다른 스펙이 읽지 않고 013은 기기 저장값으로 연결을 판단한다.) 초기 false. watchConnected는 사용자가 워치를 연결했는지 남긴 이력이며 현재 연결 상태(013 `WatchStatus`)를 대신하지 않는다. 013이 연결·해제 때 PATCH로 바꾼다. |
| heightCm | Double? | (1.3.0) 신장(cm). 선택값이며 초기 null. 100~250, 0.1 단위(초안 값). 서버 열 `height_cm numeric(4,1)`. 범위 밖이나 소수 둘째 자리 값은 거절한다. |
| sex | `MALE/FEMALE/UNSPECIFIED`? | (1.3.0) 성별. 선택값이며 초기 null. null은 아직 받지 않은 값, UNSPECIFIED는 "선택 안 함"을 고른 값이다. 체중은 기존 currentWeightKg(011 체중 기록)를 쓴다. |
| weeklyReportNotificationReceive | Boolean | (1.5.0, 018) "주간 리포트 알림". 초기 true. 서버 열 `weekly_report_notification_receive boolean NOT NULL DEFAULT true`. 1.4.0 클라이언트가 PATCH에 넣지 않으면 유지한다. 기록 초기화 뒤 true로 돌아간다. 012 알림 설정과 서로 영향이 없다. |

주간 빈도는 스테이지 상태가 생긴 뒤 직접 덮어쓰지 않고 목표 변경 예약으로 보낸다(PATCH는 422 RESERVATION_REQUIRED). 축·목표 값·목표 거리는 스테이지 유무와 관계없이 PATCH로 바로 바꾼다(002 FR-018 개정, 2026-10-21). 진행 중인 여정이 있으면 004가 그 여정을 끝내고 새 여정을 만든다(1.6.0, 004의 여정 규칙). 닉네임·체중 등 즉시 적용 필드는 서버 수신 순서의 필드별 last-write다. PATCH의 필드 생략은 유지, nullable 필드의 명시적 null은 삭제다. profile 복원 응답에는 User.nickname과 stage·예약·이력을 함께 포함한다.

## 3. 목표 변경 예약 — GoalChangeReservation

저장: 양쪽 `goal_change_reservations`. User 1:N.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id, userId | Id, Id | 예약 식별자·소유자. |
| field, previousValue, newValue | `AXIS/GOAL/WEEKLY_FREQUENCY`, typed JSON, typed JSON | field에 맞는 Axis/Goal/Int. 목표 거리 변경은 GOAL의 거리 또는 AXIS 전환 입력 묶음에 포함한다. RECORD는 목표 거리를 빠뜨릴 수 없다. |
| changedAt, effectiveOn, zoneId | Instant, LocalDate, ZoneId | 변경 당시 시간대에서 다음 주 월요일. 오늘이 월요일이어도 다음 월요일이다. |
| status, appliedAt, cancelledAt | `PENDING/APPLIED/CANCELLED`, Instant?, Instant? | 대기 중 동일 항목 재변경은 이전 예약 취소 + 새 예약. 적용된 예약은 수정하지 않는다. |

`PENDING → APPLIED/CANCELLED`. 축·목표는 PATCH로 바로 바꾸므로(2절) 새 예약은 `WEEKLY_FREQUENCY`만 만든다. `AXIS`·`GOAL` 값은 이전에 만든 예약을 읽기 위해 남긴다. 적용 시 profile을 원자적으로 갱신하고, 이전 `AXIS`·`GOAL` 예약을 적용할 때만 새 여정·여정 전환 이력을 함께 쓴다. UI와 offline rule engine도 같은 effectiveOn을 사용하고 서버 동기화 때 중복 적용하지 않는다.

## 4. 스테이지 상태 — StageState

저장: 양쪽 `stage_states`, PK/FK userId. 첫 유효 측정 전 행이 없다. 사다리 자체의 스테이지 목록은 004 소유다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| currentStageNumber, reachedAt, axis | Int, Instant, StageAxis | (1.6.0) 현재 여정 안 번호 1~30, 주차와 무관. axis는 `DURATION`·`DISTANCE`. |
| journeyId, journeyKind | Id?, JourneyKind? | (1.6.0) 현재 여정(4-1절)과 그 종류. 1.6.0 전 행은 null이고, 새 규칙으로 첫 여정을 만들면 채운다. |
| maintenanceGoal, challengeGoal, targetPace | Goal, Goal?, PaceRange | 현재 스테이지 유지·다음 스테이지 도전 목표. (1.1.0) 최고 스테이지면 challengeGoal=null(004 FR-010). (1.6.0) 여정의 마지막 스테이지면 null이고 다음 여정을 만들기 전에는 도전 목표가 없다. |
| ladderId, firstStageNumber, firstStageGoal | Id, Int, Goal | 현재 여정의 스테이지 목록. (1.6.0) 여정마다 firstStageNumber=1이다. 교체할 때 current +1에서 시작하던 규칙은 없앴다. |
| assessmentId | Id | 유효 MeasurementResult FK. |
| weeklyCompletedRuns, belongingWeek | Int, LocalDate | ≥0. 주간 수의 기준 Monday를 함께 저장한다. |

004만 변경한다. 판정 확정과 승급 적용은 runId 기준으로 한 번만 처리한다. 낮은 스테이지 선택은 현재 스테이지 하락이 아니다. 유닛·4주 묶음·윗 스테이지 도전 예약을 다시 만들지 않는다.

## 4-1. 여정 — Journey (1.6.0)

저장: 양쪽 `journeys`. User 1:N, 진행 중(`endedAt=null`)인 행은 사용자당 하나. 스테이지 목록 자체(`stage_ladders`)는 004 소유이고 이 행이 `ladderId`로 가리킨다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id, userId | Id, Id | |
| kind, axis | JourneyKind, StageAxis | `EXTEND`는 `DURATION`, `REDUCE`는 `DISTANCE`만. `HOLD`는 둘 다 가능. |
| fixedGoal | Goal | 고정값. `DURATION`은 durationMs, `DISTANCE`는 distanceMeters. 상한(240분, 42.195km)은 004가 검증한다(2026-11-16 120분에서 올림, 002 FR-006·004 FR-010). |
| finalGoal | Goal | 이번 여정의 목표(004 `journeyGoal`과 같다). 늘리기는 고정 시간 안 목표 거리, 줄이기는 목표 기록, 버티기는 고정값. 최종 목표가 비었으면 칸 규칙으로 만든 마지막 단계 값, 30단계로 못 닿으면 사용자가 고른 중간 목표다. null이 아니다. |
| ladderId, stageCount | Id, Int | 스테이지 목록과 그 수 1~30. |
| startBasis, startBasisId | `MEASUREMENT/PREVIOUS_JOURNEY/GOAL_CHANGE`, Id? | 시작 근거. 측정은 MeasurementResult id, 직전 여정은 그 Journey id, 목표 변경은 기준 run id(없으면 측정 id). |
| startedAt, endedAt, endReason | Instant, Instant?, `NEXT_JOURNEY/GOAL_CHANGE/REASSESSMENT`? | 끝나면 둘 다 채운다. 기록 초기화는 행을 지우므로 사유를 두지 않는다. |

004만 만들고 끝낸다. 끝난 여정과 그 여정의 run·판정·XP는 지우거나 새 여정 값으로 다시 계산하지 않는다. 다음 여정은 마지막 스테이지를 깨고 다음 목표를 정한 뒤에 만들며, 그 전에는 다음 여정의 스테이지로 도전할 수 없다. 첫 여정을 만드는 것은 여정 전환 이력(11절)이 아니다.

## 5. 러닝 기록 — RunRecord

저장: 양쪽 `runs`. Room의 `run_route_points`, `run_splits`, `run_cadence_samples`, `run_heart_rate_samples`, `run_pauses`, `run_weather`, `run_signals`, `run_voice_logs`와 1.1.0의 `run_segments`, `run_fatigue_evaluations`, `run_elevation_profiles`가 runId FK로 붙는다. 서버는 같은 이름의 typed JSONB 영역으로 보관한다. 아래 start·칼로리·실측도 이 aggregate의 일부이며 별도 러닝을 만들지 않는다.

| 필드 | 타입 | 규칙·담당 |
| --- | --- | --- |
| id, userId, kind | Id, Id, `ASSESSMENT/MAINTENANCE/CHALLENGE` | 시작 시 UUID. 재측정도 ASSESSMENT이며 MeasurementResult에서 구분한다. 자유 러닝 없음. |
| goalSnapshot, mode, startedAt, endedAt | GoalSnapshot, RunMode, Instant, Instant? | 목표 snapshot은 스테이지의 사다리·스테이지·목표 또는 측정의 종료 목표·안전 상한을 담는다. (1.1.0) `GoalSnapshot.goal`은 측정처럼 목표가 없는 러닝에서 null이다. 006·013 생성. |
| elapsedMs, movingMs, maxContinuousMovingMs, durationGoalAchieved | Long, Long, Long?, Boolean? | 0 ≤ moving ≤ elapsed. (1.6.0) 시간 고정의 늘리기·버티기 여정만 연속 이동·달성 여부(고정 시간 채움)를 쓴다. 1.6.0 전 기록은 `DURATION` 축만 썼다. 근거 없는 과거 기록은 null. |
| maxContinuousDistanceMeters | Meters? | (1.6.0) 버티기 여정의 거리 고정만. 006 FR-038의 연속 구간 중 가장 긴 구간의 거리. 그 밖에는 null. 006·013 작성. |
| distanceMeters, averagePaceSecPerKm | Meters, Pace? | 평균 페이스는 거리 0 또는 유효 이동 자료 없음이면 null. |
| routePoints | List<RoutePoint> | `{seq:Int, at:Instant, latitude:Double, longitude:Double, altitudeMeters:Double?, accuracyMeters:Double}`. seq unique, 시각 정렬, 위도 ±90·경도 ±180, 정확도 ≥0. 샘플 간격·정밀도는 006 소유. |
| splits, gapSplits | List<Split> | `{index:Int, distanceMeters:Meters, movingMs:Long, paceSecPerKm:Pace?}`. 1km 및 마지막 잔여 구간. GAP 미계산은 빈 목록. |
| cadenceSamples | List<CadenceSample> | `{seq, at, spm:Double, source:PHONE/WATCH, estimated:Boolean=false}`, spm ≥0. estimated는 앱 계산값 표시이며 누락 시 false다. 권한 거절은 빈 목록, 0 측정과 구분한다. |
| stepCount, caloriesKcal | Long?, Double? | ≥0, 계산 전 null. caloriesKcal는 칼로리 근거의 결과와 일치한다. |
| pauses | List<Pause> | `{startedAt, endedAt:Instant?, kind:MANUAL}`. 시간 역전 금지. 종료 기록의 열린 pause는 endedAt으로 닫는다. 2026-11-06 자동 일시정지 제거로 `AUTO`는 없고 사용자가 직접 누른 일시정지만 남는다. |
| checkIn, perceivedExertion | CheckIn?, Int? | 체감 1~5. 무효 측정의 체감은 null. |
| inRangeTimeRatio, splitPaceVariationSecPerKm, passed | Double?, Double?, Boolean? | 비율 0~1, 변동 폭 ≥0. 러닝 통과는 009의 여정별 판정 규칙을 따른다. `splitPaceVariationSecPerKm`는 1.1.0부터 deprecated로 새로 쓰지 않는다(null). |
| paceCollapsed | Boolean? | (1.7.0, 쓰지 않음 deprecated 2026-11-16, 만들지 않음) report의 깊이 가드(009 FR-003)에 걸렸는지. `passed=null`인 미판정 report와 1.7.0 전 report는 null, 판정해 깊이 가드에 걸리지 않았으면 false다. true면 반드시 `passed=false`여야 하며 위반하면 422다. 결과 화면은 실패 이유를 추정하지 않고 이 값을 읽는다. |
| splitPaceCv | Double? | (1.1.0) 1km GAP 구간 페이스 변동계수 0~1. 완주 구간 2개 미만이면 null. 통과에 쓰지 않는다. 009 작성. |
| improvement, gapSource, elevationProfile | Improvement?, `DEM/DEVICE/NONE`?, ElevationProfile? | (1.1.0) 009 작성. 고칠 점 하나, gapSplits 확정값의 고도 출처(DEM 실패면 DEVICE로 006 값 유지), DEM 고도 프로필. 17절. |
| stageRunRecognized, phonePosition | Boolean?, PhonePosition? | 인정 미확정 null. PHONE이면 위치 필수, 다른 방식은 null 가능. |
| weather | List<WeatherHour> | `{at, windSpeedMps:Double, windDirectionDegrees:Double}`. 풍속 ≥0, 방향 [0,360). |
| heartRateSamples | List<HeartRateSample>? | watch를 찬 러닝에서 선택. `{seq, at, bpm:Int, trusted:Boolean, source:WATCH_LIVE/WATCH_RETRY/HEALTH_CONNECT}`. bpm >0, 시각 보정은 013. 미수집 null, 관측 중 결측은 빈 구간. |
| fatigueSignals | List<FatigueSignal> | `{id, kind:FATIGUE/OVERLOAD/DRIFT, startedAt, endedAt?, causes:List<String>, evidence:Map<String,Double>, sensitive:Boolean, spoken:Boolean, ruleVersion:String}`. 원인 코드는 008 소유, 의료 진단 아님. |
| voiceLogs | List<VoiceLog> | `{at, phraseKey:String, text:String, triggerSignalId:Id?, metronomeRequested:Boolean, ruleVersion:String}`. 코치 검사 통과 문구만 사용. |
| recommendation | Recommendation? | `{kind:MAINTENANCE/CHALLENGE/NONE, reason:String?, userChoice:String?, chosenAt:Instant?}`. 추천과 실제 선택을 분리해 보존한다. |
| trackingEndReason | `USER/GOAL/SAFETY_LIMIT/STOP/APP_EXIT/PERMISSION_REVOKED/LOCATION_OFF/START_FAILED/PAUSE_TIMEOUT`? | 006의 종료·권한 회수·앱 종료 사유. 권한 회수 흔적을 보존한다. (1.1.0) 코드 목록을 고정했다. (1.2.0, 006) 일시정지를 오래 두어 자동 종료한 `PAUSE_TIMEOUT`(006 FR-032)을 더했다. 그 전 기록은 `USER`로 남아 있다. 진행 중 null. |
| segments | List<TrackSegment> | (1.1.0) 신호 끊김·멈춤(판정 제외)·맞바람·앱 공백 구간(`SIGNAL_LOST/STOPPED_EXCLUDED/HEADWIND/APP_GAP`, 시작·끝 시각). `HEADWIND`는 2026-11-16부터 새로 쓰지 않고 이전 기록 읽기용으로 남긴다(006 FR-035, S15P31E104-622). 006만 쓰고 008·009는 읽기만 한다. 일시정지는 `pauses`에 두고 `Pause.kind`에 값을 더하지 않는다. 17절. |
| completed, goalCompletedAt | Boolean?, Instant? | (1.1.0) 006 FR-039 축별 완료 여부(측정은 null)와 목표를 처음 채운 시각. 종료 뒤 바뀌지 않는다. 004 인정·012 XP 조건이 읽는다. |
| cadenceValid, trackingRuleVersion | Boolean?, String? | (1.1.0) 케이던스를 판정에 쓸 수 있는지, 006 추적 규칙 버전. |
| fatigueEvaluation | FatigueEvaluation? | (1.1.0) 008 피로 판정 요약(판정 제외 사유·규칙 버전·디커플링·과강도 누적 시간). 17절. |
| expiredAt | Instant? | PostgreSQL `runs.expired_at`(V28)만 있고 Room에는 저장하지 않는다. 시작 뒤 24시간 넘게 종료 tracking이 없으면 서버 배치가 쓴다. 행은 지우지 않고 종료 tracking을 받으면 null로 되돌린다. `GET /me/runs` `Run.expiredAt`으로 내보낸다. 16절. |
| syncState | `PENDING/SYNCING/SYNCED/RETRY/CONFLICT` | Room 전용. 서버 반영 여부는 현재 localRevision의 ack 유무로 판단한다. 서버 응답 자체는 반영된 상태다. |

report 저장(1.7.0, 2026-11-16 취소: 만들지 않는다): Room은 `RunEntity.kt`의 `RunReportColumns`에 nullable `runs.pace_collapsed` 열을 더한다. 별도 `run_report_details`가 아니라 공통 report를 담는 `runs`다. 서버는 `RunEntity.java`와 Flyway `V2__foundation_runs.sql`에서 확인한 `runs.report` JSONB의 `paceCollapsed` 키로 저장한다. 서버에 별도 `pace_collapsed` 열은 만들지 않는다. Room 새 migration·schema export가 필요하며 기존 행은 null로 둔다. 서버의 기존 JSON에 키가 없으면 null로 읽고 false로 채우지 않는다.

## 6. 러닝 기록 식별·시작 조건 — RunStartSnapshot / Judgement

저장: Room `runs`의 typed snapshot, PostgreSQL `runs.start_snapshot`·`runs.judgement`. run과 1:1. FR-025.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId, axis, targetDistanceMeters | Id, Axis, Meters? | runId와 id 동일. (1.6.0) 새 run은 스테이지 축 `DURATION`·`DISTANCE`를 쓰고, `DISTANCE`이면 목표 거리 필수다. 1.6.0 전 `RECORD` run은 그대로 두고 `DISTANCE` + 목표 기록으로 읽는다. |
| journeyId, journeyKind | Id?, JourneyKind? | (1.6.0) 시작 당시 여정. 측정과 1.6.0 전 run은 null, 새 스테이지 러닝은 필수. |
| stageRuleVersion | String? | (1.6.0) 시작 당시 004 스테이지 규칙 버전. 1.6.0 앱이 만든 run은 측정 run도 필수, 1.6.0 전 run은 null. 011은 이 값으로 새 거리 고정 기록과 이전 달리는 거리 기록을 가른다(날짜·journeyId로 가르지 않는다). |
| ladderId, currentStageNumber, selectedStageNumber | Id?, Int?, Int? | 측정은 null. 스테이지 러닝은 필수. 번호 ≥1. (1.6.0) 번호는 journeyId 여정 안 번호 1~30이다. |
| challengeStageNumber, challengeGoal, targetPace | Int?, Goal?, PaceRange? | 도전이면 도전 대상·목표 필수. 시작 당시 값 복사. |
| zoneId, localDate, belongingWeek | ZoneId, LocalDate, LocalDate | startedAt을 zoneId로 변환한 날짜, 그 날짜가 속한 Monday. 저장 후 timezone 변경에도 불변. |
| weightKg, weightSource | Kg, `PROFILE/DEFAULT` | 시작 당시 복사. 미입력 기본 65kg, 값·출처를 함께 보존한다. |
| aiConsentId, trainingConsentId | Id?, Id? | 시작 당시 유효 동의 참조. 미동의 null. 클라이언트 값만으로 전송 허용하지 않는다. |
| judgementStatus, finalizedAt, promotionApplied | `PENDING/PASSED/FAILED/NOT_APPLICABLE`, Instant?, Boolean | 판정은 004 담당, 보고 지표는 009 담당. 초기 promotionApplied=false. |

`PENDING → PASSED/FAILED/NOT_APPLICABLE`. 최종 상태에서는 finalizedAt 필수, PENDING은 null이다. 판정 변경은 일반 sync로 되돌리지 않는다. `promotionApplied`는 조건을 만족하는 도전에만 false→true 한 번 전이한다. 재열람은 판정·승급을 실행하지 않는다. measurement와 stage 비대상은 NOT_APPLICABLE이고 승급하지 않는다. 시작 장치의 snapshot 최초 저장 후 수정 요청은 409다.

## 7. 칼로리 추정 근거 — CalorieEstimate

저장: 양쪽 `run_calorie_estimates`, PK/FK runId. start의 체중을 읽고 009가 결과를 보충한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId, weightKg, weightSource | Id, Kg, `PROFILE/DEFAULT` | 시작 조건과 같아야 한다. 프로필 변경으로 재계산하지 않는다. |
| movingMs, paceSecPerKm, metVersion | Long, Pace?, String | 계산에 실제 사용한 입력·MET 기준 버전. |
| caloriesKcal, calculatedAt | Double, Instant | 결과 ≥0. 계산 불가이면 행 자체가 없고 run.caloriesKcal=null이다. |

구체적인 MET 표·계산식은 009에서 버전으로 관리한다. 상세·주간 합계는 저장한 결과를 사용한다.

## 8. 목표 거리 실측 기록 — TargetDistanceMeasurement

저장: 양쪽 `run_target_distance_measurements`, PK/FK runId. 009가 보충한다.

필드: `runId:Id`, `targetDistanceMeters:Meters`, `movingMs:Long`, `reachedAt:Instant`, `calculatedAt:Instant`, `ruleVersion:String`. 거리 고정(줄이기 여정, 거리 고정 측정. 1.6.0 전 기록은 RECORD 축)에서 당시 목표 거리를 처음 채운 시점까지의 이동 시간만 저장한다. 미완주·유효 자료 없음이면 행 전체가 없다. 예상 기록·총 경과 시간으로 대체하지 않는다. 저장 후 재열람 시 계산하지 않는다.

## 8-1. 고정 시간 안 거리 기록 — FixedTimeDistanceMeasurement (1.6.0)

저장: 양쪽 `run_fixed_time_distance_measurements`, PK/FK runId. 009가 보충한다. 8절과 짝을 이루는 값이다.

필드: `runId:Id`, `fixedDurationMs:Long`, `distanceMeters:Meters`, `gapDistanceMeters:Meters?`(1.7.0, 쓰지 않음 deprecated 2026-11-16), `reachedAt:Instant`, `calculatedAt:Instant`, `ruleVersion:String`. 시간 고정 늘리기 여정에서 출발부터 이동 시간(일시정지·멈춤 제외)이 고정 시간에 처음 닿은 시점까지 달린 거리다. fixedDurationMs는 시작 조건 목표의 durationMs와 같아야 한다. 이동 시간이 고정 시간에 닿지 못했거나 유효 자료가 없으면 행 전체가 없다. 총 거리·평균 페이스로 추정한 값으로 대체하지 않는다. 한 번 저장하면 재열람·다른 기기에서 다시 계산하지 않는다. "워치만" 기록은 휴대폰으로 넘어온 뒤 계산한다(013).

(1.7.0, 2026-11-16 폐기: 쓰지 않고 만들지 않는다. 판정 거리는 `distanceMeters`다.) 이전 설계: `gapDistanceMeters`는 `distanceMeters`와 같은 구간(출발부터 이동 시간이 고정 시간에 닿을 때까지)의 경사 보정(GAP) 거리이며 0 이상이다. 고도 자료가 없어 GAP을 구하지 못하면 null이고 0으로 채우지 않는다. 009는 `gapDistanceMeters ?: distanceMeters`를 판정 거리로 쓴다. 한 번 저장하면 다시 계산하지 않는 규칙은 두 거리 모두 같다.

저장 열(1.7.0): Room·PostgreSQL 모두 `run_fixed_time_distance_measurements.gap_distance_meters`를 nullable로 더한다. Room `RunSupplementEntities.kt`·`LearnRunMigrations.kt`에 새 migration과 schema export, 서버에는 새 Flyway migration이 필요하다. 기존 Room 23→24 migration과 Flyway `V45__contract_1_6_0_journey.sql`은 고치지 않는다. 기존 행은 null로 남기고 서버 열은 0 이상 제약을 둔다.

## 9. 측정 결과 — MeasurementResult

저장: 양쪽 `measurement_results`. id PK, runId unique FK. 한 측정 run에 하나.

필드: `id:Id`, `userId:Id`, `runId:Id`, `type:FIRST/REASSESSMENT`, `configuration:WALK_RUN/COMFORTABLE`(2026-11-09부터 003은 새 측정에 `COMFORTABLE`만 쓰고 `WALK_RUN`은 이전 행에만 남는다. enum은 그대로 받는다), `sustainedMs:Long`, `distanceMeters:Meters`, `comfortablePaceSecPerKm:Pace?`, `endReason:USER/STOP/GOAL/SAFETY_LIMIT/APP_EXIT/PERMISSION_REVOKED`, `perceivedExertion:Int?`, `valid:Boolean`, `invalidReason:String?`, `measuredAt:Instant`, `axis:Axis`, `goal:Goal?`, `estimatedTargetTimeMs:Long?`(1.1.0), `stageRuleVersion:String?`(1.6.0, 측정 당시 004 스테이지 규칙 버전. 1.6.0 앱의 새 측정은 필수, 이전 측정은 null. 011 성장 그래프의 신·구 축 구분용).

`estimatedTargetTimeMs`는 거리 고정 축(1.6.0 전 기록은 기록 줄이기 축)의 유효 측정 중 측정 거리가 목표 거리보다 짧을 때 003이 측정 때 계산해 저장하는 목표 거리 예상 기록이다(003 Edge Case). 011은 다시 계산하지 않고 이 값을 읽는다. 다른 축·무효 측정은 null이다.

(1.6.0) `axis`는 측정 당시 스테이지 축(`DURATION`·`DISTANCE`)을 쓴다. 1.6.0 전 행의 `RECORD`는 그대로 두고 `DISTANCE`로 읽는다. 측정 유효 기준(이동 10분·거리 300m)은 003이 정한다. 체감 강도는 기록만 하고 첫 여정 계산에 쓰지 않는다.

유효면 체감 1~5, invalidReason=null. 무효면 체감 null, 무효 사유 필수. 축·목표·측정 구성은 당시 값을 보존한다. 무효 측정으로 stage를 만들거나 교체하지 않는다. 003이 생성하고 004·011이 읽는다.

## 10. 사다리 추천·교체 예약 — LadderReservation

저장: 양쪽 `ladder_reservations`. User 1:N, measurementId FK.

필드: `id:Id`, `userId:Id`, `measurementId:Id`, `axis:StageAxis`, `goal:Goal?`, `recommendedFirstGoal:Goal`, `reason:String`, `recommendedPace:PaceRange`, `choice:DEFAULT/EASIER/KEEP?`, `selectedFirstGoal:Goal?`, `selectedAt:Instant?`, `boundary:INITIAL_SELECTION/NEXT_STAGE_RUN`, `status:AWAITING_SELECTION/RESERVED/APPLIED/CANCELLED/KEPT`, `appliedLadderId:Id?`, `startStageNumber:Int?`, `appliedAt:Instant?`, `appliedWeek:LocalDate?`.

(1.6.0) `appliedJourneyId:Id?`, `journeyKind:JourneyKind?`를 더한다. 이 행은 측정으로 여정을 만드는 확인 한 번을 뜻한다.

- 첫 측정: 측정 결과 화면에서 첫 여정(종류·스테이지 1 목표)을 보여 주고 "시작" 확인 하나로 확정한다. `AWAITING_SELECTION → APPLIED`, choice=`DEFAULT`, `selectedFirstGoal = recommendedFirstGoal`, `boundary=INITIAL_SELECTION`. 적용과 함께 Journey·StageState를 만들고 startStageNumber=1이다. 체감 강도는 추천 계산에 쓰지 않는다.
- 여정 중간 재측정: 측정값이 현재 여정 스테이지 1보다 낮을 때만 새 여정 제안으로 행을 만든다. 사용자가 받아들이면 바로 `APPLIED`(현재 여정을 끝내고 새 여정 생성, 여정 전환 이력 reason=REASSESSMENT), 거절하면 `CANCELLED`다. 그 밖의 재측정은 행을 만들지 않고 스테이지를 유지한다.
- 다음 목표를 정할 때 긴 휴식으로 다시 잰 측정도 같은 방식으로 새 여정을 만든다(004의 여정 규칙).
- 1.6.0 전 값: choice `EASIER`·`KEEP`, status `RESERVED`·`KEPT`, boundary `NEXT_STAGE_RUN`은 이전 행을 읽기 위해서만 남기고 새로 쓰지 않는다. 서버는 이 값으로 새 행을 만들면 앱 버전과 관계없이 422 `INVALID_TRANSITION`으로 거절한다(서버·앱 동시 배포라 1.5.0 앱 예외 없음). 남아 있던 RESERVED 행은 새 규칙 첫 여정을 만들 때 CANCELLED로 닫는다.

`recommendedFirstGoal.axis`와 `selectedFirstGoal.axis`는 `axis`와 같아야 한다. 적용 후 여정·사다리·스테이지·시각·주 필수. 축·목표 변경은 이 엔티티로 표현하지 않는다.

## 11. 여정 전환 이력 — LadderReplacementHistory

spec 이름은 여정 전환 이력(1.6.0, 이전 이름 사다리 교체 이력)이다. 코드·표 이름은 그대로 둔다.

저장: 양쪽 `ladder_replacement_history`. User 1:N, 삭제 전 append-only.

필드: `id:Id`, `userId:Id`, `previousLadderId:Id`, `newLadderId:Id`, `reason:REASSESSMENT/GOAL_CHANGE/NEXT_JOURNEY`, `referenceRunId:Id?`, `goalChangeReservationId:Id?`, `profileChangeId:Id? = null`, `selectedAt:Instant`, `appliedAt:Instant`, `appliedWeek:LocalDate`, `previousLastStageNumber:Int`, `newStartStageNumber:Int`, `newAxis:StageAxis`, `newGoal:Goal`. (1.6.0) `previousJourneyId:Id?`, `newJourneyId:Id?`, `newJourneyKind:JourneyKind?`, `referenceMeasurementId:Id?`.

- `NEXT_JOURNEY`(1.6.0): 마지막 스테이지를 깨고 다음 목표를 정해 다음 여정을 만들었다. 버티기 여정을 다 깨고 늘리기·줄이기 여정으로 넘어가는 것도 여기에 든다. referenceRunId는 직전 여정에서 마지막으로 깬 run이고, 긴 휴식 뒤 다시 쟀으면 referenceMeasurementId를 함께 쓴다.
- `REASSESSMENT`: 재측정이면 referenceRunId(측정 run)가 필수다. 1.6.0부터는 측정값이 현재 여정 스테이지 1보다 낮아 새 여정 제안을 받아들였을 때만 생긴다.
- `GOAL_CHANGE`: 목표 변경은 기존 예약을 적용했다면 goalChangeReservationId, 즉시 저장된 프로필을 반영했다면 profileChangeId를 사용하며 둘 중 하나만 있어야 한다. 즉시 변경은 이 계정의 근거 referenceRunId(마지막으로 깬 run, 없으면 null이고 referenceMeasurementId에 마지막 유효 측정)도 저장한다. profileChangeId는 004가 이전 여정과 적용한 프로필 목표로 만드는 결정적 식별자이며 새 목표 변경 예약을 뜻하지 않는다.

(1.6.0) newStartStageNumber = 1이다. 1.6.0 전 행의 `previousLastStageNumber +1` 값은 그대로 두고 다시 계산하지 않는다. 첫 여정 생성은 전환 이력이 아니다. 이전 run·stage 이력·XP·연속 기록을 삭제하거나 새 사다리 값으로 재계산하지 않는다.

## 12. 체크인 — CheckIn

저장: 양쪽 `check_ins`, `runId:Id` unique FK. 출발 전 준비 값은 005의 임시 상태이며 출발 시 run과 함께 저장한다.

필드: `runId:Id`, `pain:Boolean`, `painArea:String?`(1.1.0 deprecated), `painAreas:List<String>`(1.1.0), `fatigue:Int`, `recordedAt:Instant`. fatigue 1~5. 통증 없음이면 부위는 빈 목록, 통증 있으면 부위를 여러 개 고를 수 있다(빈 목록 가능). 부위 코드는 005의 고정 목록을 쓰고 중복을 허용하지 않는다. 1.0.0 기록의 `painArea`는 한 항목짜리 `painAreas`로 읽고, 1.1.0을 쓰는 쪽은 `painArea`를 null로 둔다. LLM에 넘길 때도 허용된 분류·수치만 선택한다.

## 13. 권한 상태 — PermissionState

저장: Room `permission_states`만. OS가 원본이며 PostgreSQL에 저장하지 않는다. 장치별로 다르고 재설치 후 서버에서 복원하지 않는다.

필드: `deviceId:Id`, `location:NONE/WHILE_IN_USE/ALWAYS`, `activity:GRANTED/DENIED`, `notification:GRANTED/DENIED`, `batteryGuideSeen:Boolean`, `locationCanRequest:Boolean`, `activityApplicable:Boolean`, `notificationApplicable:Boolean`, `observedAt:Instant`.

API 28에서 별도 동작 권한, API 32 이하 알림 runtime 권한처럼 OS별 비적용은 applicable=false로 구분한다. 앱 복귀·설정 복귀·러닝 출발·권한 변경 시 OS를 다시 읽어 Flow로 전달한다. location NONE은 시작만 막고 온보딩·기록·설정은 허용한다. activity DENIED는 러닝을 허용하되 cadence를 비운다. locationCanRequest=false면 설정 링크를 쓴다. batteryGuideSeen은 실제 최적화 제외 상태를 뜻하지 않는다.

## 14. 동의 기록 — ConsentRecord

저장: 양쪽 `consent_records`, User 1:N. 서버 `consent_documents`에 종류·문구 버전·발효 시각·고지 본문을 별도 보관한다.

필드: `id:Id`, `userId:Id`, `kind:AI_FEEDBACK/TRAINING`, `textVersion:String`, `agreedAt:Instant`, `withdrawnAt:Instant?`, `withdrawalObservedAt:Instant?`, `serverReceivedAt:Instant`. 서버 수신 시각과 사용자가 철회한 기기 시각을 구분한다. withdrawnAt은 서버가 인정한 효력 시각이다. offline 철회가 있으면 전송 허용을 보수적으로 차단한다. agreedAt은 기기 동의 시각(1.1.0 `agreedObservedAt`)과 서버 수신 시각 중 이른 쪽이되 문구 발효 시각·같은 종류 이전 동의 시각보다 앞당기지 않고, 기기 시각이 없으면 서버 수신 시각이다. 그래서 offline 재동의 뒤 시작한 run도 허용된다.

이력 전이는 `미동의 → 동의 행 추가 → 철회 시각 기록`, 재동의는 새 id다. 같은 종류·버전의 활성 행은 최대 하나. 새 버전 발효 시 이전 행을 삭제하지 않고 effective 상태를 `RECONSENT_REQUIRED`로 해석한다. 문서는 발효 시각이 가장 늦은 행이 효력을 갖고, 시각이 같으면 버전이 높은 행이 효력을 갖는다. `AI_FEEDBACK` 1.1.0(V36, S15P31E104-279)은 010 입력 항목을 모두 적은 출시 문구로, 출시 전이라 1.0.0과 같은 발효 시각을 써서 처음부터 효력을 갖는다. 출시 뒤 문구를 바꿀 때는 배포 시각 이후로 발효 시각을 둔다. 최신 버전 동의 전까지 외부 사용을 막되 앱은 계속 쓴다. 신규 가입은 AI_FEEDBACK 동의와 계정 생성을 원자적으로 저장한다. TRAINING 거절은 가입을 막지 않는다. 시작 snapshot 참조 + 서버 이력으로 목적별 허용을 계산하며 조회 때 과거 run의 동의 참조를 바꾸지 않는다.

id 교체: `ConsentCreate`(openapi)에는 client id가 없어 서버가 새 id를 준다. 앱은 ack를 받은 Room 트랜잭션에서 로컬 동의 행과 남은 철회 요청을 서버 id로 옮기고, 한 번도 보내지 않은(PENDING·attempts 0) run start의 `aiConsentId`·`trainingConsentId`도 바꾼다. 한 번이라도 보낸 start는 서버가 이미 받았을 수 있어 바꾸지 않는다(시작 조건 불변, 6절). 서버는 ack 전 로컬 id처럼 이 계정 이력에 없는 동의 id를 참조한 start를 거절하지 않고 저장하되, 그 run의 해당 용도 전송은 허용하지 않는다(`ConsentPolicyService`, 사유 `CONSENT_UNKNOWN`). 참조한 동의의 종류가 필드와 다를 때만 422 `CONSENT_REFERENCE_INVALID`다.

## 15. 코치 캐릭터 규칙 — CoachCharacterRules

저장: `shared/coach/coach-rules.json` 단일 버전 관리 resource. Room/PostgreSQL 표를 만들지 않는다.

필드: `version:String`, `displayName:String`, `speechLevel:HAEYO`, `maxSentencesPerUtterance:Int=1`, `maxSpeechDurationMs:Long=3000`, `textWarningLength:Int=20`, `forbiddenExpressions:List<String>`, `safeStopPhrase:String`.

표시명은 디자인 확정 전 `코치`, 안전 문구는 `잠시 멈추고 쉬세요`다. 질환명·원인 단정·의료 판단은 금지한다. 정적 문구와 AI 출력 모두 같은 규칙 버전을 남긴다. 006 마지막 10초 카운트다운처럼 숫자로만 된 음성 문구는 문장이 아니므로 해요체 검사에서 빼고, 금지 표현·문장 수 검사는 그대로 한다(006 FR-043, S15P31E104-534). 음성 3초는 글자 수가 아닌 TTS 실측으로 통과시킨다. 010의 1~2문장 화면 출력도 문장별 규칙을 지키며 한 번의 음성 발화는 한 문장이다. 앱 `CoachPhraseRuleChecker`와 010 서버 `CoachRuleCheck`의 판정 일치는 같은 폴더의 공용 사례 `shared/coach/coach-phrase-cases.json`으로 양쪽 테스트에서 확인한다. 규칙 버전을 올리면 사례의 `rulesVersion`도 함께 올린다(S15P31E104-280).

## 16. 저장·전송 보조 모델과 상태 전이

Key Entities의 `달리기 기록 식별·시작 조건`과 `달리기 기록`은 한 aggregate로 세므로 위 1~15절(4-1·8-1절 포함)에 18개 원문 항목이 모두 포함돼 있다(1.6.0에 여정·고정 시간 안 거리 기록을 더했다). 아래 표는 기능 엔티티를 늘리지 않는 구현용 보조 표다.

| 표·위치 | 필드·역할 |
| --- | --- |
| `outbox` / Room | `mutationId:Id`, `userId:Id`, `entityId:Id`, `kind`, `section`, `baseRevision:Long`, `localRevision:Long`, `payload`, `state`, `attempts:Int`, `nextAttemptAt:Instant?`, `lastError:String?`. run 저장과 원자적 추가. 다른 spec이 등록한 종류는 `kind=REGISTERED`, `section`=종류 이름이고 지정한 종류 바로 뒤에 보낸다(T152). 등록 종류가 "선행 데이터 없음"으로 정한 오류 코드(`RegisteredMutation.deferredErrorCodes`, 예: 010 `FEEDBACK_NOT_READY`)는 그 행만 `PENDING`·`lastError=DEFERRED:<코드>`·행 `nextAttemptAt`(backoff)으로 늦추고, 계정 전체 backoff(RETRY)를 만들지 않아 다른 행 전송을 막지 않는다. `maxDeferredAttempts`(기본 8)를 넘거나 `isObsolete`가 true면 행을 지운다(010 T079, 2026-10-30). |
| `sync_cursors` / Room | 계정·stream별 opaque cursor. 응답 반영과 cursor 갱신을 한 트랜잭션에 넣는다. |
| `sync_mutations` / PostgreSQL | `(userId, mutationId)` unique, payload hash·처리 결과·ack. 같은 mutation 다른 body는 409. |
| `auth_sessions` / PostgreSQL | session id·user id·refresh hash·family id·만료·폐기 시각. refresh 재사용은 family 전체 폐기. |
| `change_log` / PostgreSQL | userId·changeSeq·entityId·revision·종류. 계정별 직렬 증가를 커밋과 묶어 cursor 누락을 막는다. |

`PENDING → SYNCING → SYNCED`; 재시도 가능 오류는 RETRY→SYNCING, revision 충돌은 CONFLICT→병합 후 새 mutation의 PENDING. 프로세스 종료 후 SYNCING은 PENDING으로 복구한다. ack 받은 revision보다 로컬이 앞서면 SYNCED로 표시하지 않는다. 이때 남은 행은 run 영역(`kind=RUN`) 행만 센다. 같은 run을 `entityId`로 쓰는 등록 종류 행(010 반응)이 남아 있어도 run은 SYNCED다(010 T080, 2026-10-30). outbox 삭제는 ack 반영과 같은 트랜잭션에서만 한다. (1.1.0) 진행 중(`endedAt == null`) run의 tracking mutation은 보내지 않고 보류한다. start mutation은 그대로 보낸다.

(1.1.0) 완료 이벤트: `RunRepository`는 run 완료를 Room에 커밋한 뒤 `RunCompleted(runId, origin)`을 Flow로 한 번 낸다. origin은 `LOCAL_FINISH`(이 기기에서 종료), `WATCH_TRANSFER`(워치만 러닝을 넘겨받아 저장. 2026-11-16 워치만 폐기(S15P31E104-622)로 새로 생기지 않고 이전 이벤트 구분용으로 남는다), `SYNC_RESTORE`(로그인 뒤 전체 복원·다른 기기 변경분 수신으로 완료된 run을 처음 저장)다. 커밋이 실패하면 내지 않는다. 011 등 소비자는 runId로 중복을 걸러야 한다. 서버는 run 영역 반영 커밋 뒤 `RunAreaApplied(userId, runId, section, revision)`, 동의 철회 커밋 뒤 `ConsentWithdrawn(userId, consentId, kind, withdrawnAt)`, 탈퇴 요청 커밋 뒤 `AccountDeletionRequested(userId, requestedAt)`를 Spring `ApplicationEvent`로 발행한다. 같은 mutationId 재전송(DUPLICATE)은 다시 발행하지 않는다.

서버 batch는 항목별 트랜잭션이다. `start`는 최초 생성만, `tracking`은 기록 장치, `report`는 009, `judgement`는 004가 작성한다. 서버는 revision과 상태 전이·권한을 검증한다. 확정 snapshot·판정을 덮어쓰는 재전송은 거절하고 미확정 보충만 허용한다. (1.1.0) `endedAt`이 있는 run의 tracking은 종료 뒤 보충 묶음만 바꿀 수 있다: 009 `gapSplits`+`gapSource`(`Report.gapSource`), 008 `fatigueSignals`+`fatigueEvaluation`, 013 `heartRateSamples`(심박 공백 보충), 013 `cadenceSamples`(케이던스 공백 보충). Android의 최초 보충은 `RunRepository.supplementTracking(id, TrackingSupplement)`으로 쓰고, 008 심박 재계산은 `updateFatigueHeartRate`로 쓴다.

서버는 outbox에서 여러 보충이 한 snapshot으로 합쳐질 수 있으므로 한 tracking 요청에 여러 묶음을 허용한다(S15P31E104-411). 각 묶음의 규칙을 모두 통과해야 요청 전체를 원자적으로 반영하고, 적용된 모든 묶음을 run에 남긴다. 한 묶음이라도 잘못되면 전체를 거절한다. 묶음 밖 필드 변경과 일회성 묶음의 두 번째 변경은 기존처럼 409다.

013 심박 묶음은 Health Connect 값이 늦게 들어오므로(종료 직후·10분 뒤·다음 앱 실행) 기존 표본을 그대로 두고 새 표본만 더하는 변경을 여러 번 받는다. 기존 표본을 바꾸거나 지우면 409다. 단, 워치 값(`WATCH_LIVE`·`WATCH_RETRY`)이 1초 안에 들어온 `HEALTH_CONNECT` 표본은 그 값으로 대체할 수 있다(013 FR-020). 013 케이던스 묶음도 여러 번 보충할 수 있고 기존 실제 표본은 바꾸거나 지우면 409다. 예외로 `estimated=true`인 WATCH 표본은 이번 요청에서 새로 추가한 측정 시각 차이 5초 미만의 `estimated=false` WATCH 표본과 일대일로 대체할 수 있다. 기존 실측값은 대체에 재사용하지 않고 새 실측값 하나로 추정값 여러 개를 지울 수 없다. 동기화 충돌 병합에서도 실제 표본을 우선한다. 이 필드와 대체 검증을 지원하는 서버를 먼저 배포하고 phone·watch APK를 함께 갱신한다. 과거 기록의 출처를 역추정해 변경하지 않는다.

008 피로 묶음의 최초 보충은 한 번만 받는다. 이후에는 기존 `fatigueEvaluation`과 심박 표본이 있는 경우에 한해 `hrLimitBpm`·`hrLimitSource`·`decouplingPct`·`driftDetected`·`overloadTotalMs` 및 DRIFT 신호의 재계산을 허용한다. 최초 평가의 나머지 필드와 FATIGUE·OVERLOAD 신호는 그대로여야 한다. 미판정(`evaluated=false`) 기록의 신호는 재계산으로 바꾸지 않는다. 심박 보충과 같은 요청이거나 심박 보충 ACK 뒤의 별도 요청이어도 같은 규칙을 적용한다. 재시도에서 확정 결과를 지우지 않는다. 다른 기기의 같은 run 수정 충돌은 원문을 로컬에 보존하고 최신 서버 값과 병합한다.

기존 tracking에 `CONFLICT:INVALID_TRANSITION`이 남아 있으면 Android는 run snapshot을 처음부터 다시 조회한다. 서버 검증 규칙만 수정해 배포하면 run revision은 그대로여서 기존 변경분 cursor로는 충돌 기록을 다시 받지 못하기 때문이다. 전체 재조회 시도는 계정·run별 1시간 간격으로 제한하며 다음 허용 시각을 `sync_cursors`의 `tracking-recovery:<runId>` stream에 저장한다. 병합으로 mutationId가 바뀌거나 앱이 재시작돼도 제한은 유지한다. 재조회 중 네트워크 오류가 나도 같은 제한을 적용하고, 제한 시간 동안 일반 변경분 조회는 계속한다. 1시간은 초기 운영값이며 복구 지연·트래픽을 관찰한 뒤 조정한다. 원문 행은 직접 초기화하거나 지우지 않고 기존 병합 트랜잭션에서 새 mutation으로 교체한다. 로컬의 심박 기반 피로 재계산은 최초 평가의 비심박 필드·비DRIFT 신호가 같고, 병합된 심박 표본이 로컬 계산의 표본 집합과 같을 때만 보존한다. 미판정 기록의 신호는 서버 값을 유지한다. 다른 기기 표본이 추가되면 그 표본을 반영하지 않은 로컬 재계산은 덮어쓰지 않는다.

(T179) 미종료 run 만료: 009 짧은 기록 "버리기"처럼 기기에서 지운 run은 서버에 시작 영역만 남는다. 서버 `RunExpiryJob`이 매시(UTC, `learnrun.run-expiry.cron`) `ended_at IS NULL AND expired_at IS NULL AND started_at < now - 24h`(`learnrun.run-expiry.after`)인 run에 `expired_at`을 쓰고 revision을 올려 change_log(RUN)를 남긴다. 행은 지우지 않는다. 만료된 run에 `endedAt`이 있는 tracking이 오면 평소처럼 받고 `expired_at`을 비운다(오프라인으로 늦게 온 기록 보호). 다른 영역 규칙은 그대로다. Android `InitialRestore`·`ChangePuller`는 `expiredAt != null && endedAt == null`인 run을 받으면, 그 run의 보내지 않은 outbox 행이 없고 이 기기에서 진행 중인 세션이 아닐 때 로컬 run과 딸린 행을 지운다. 보낼 행이 있으면 두고, 전송 뒤 서버가 만료를 푼다(T180).

로그아웃 전 미반영 기록이 있으면 올린 뒤 로그아웃하거나 로컬에 보관하는 선택을 준다. 보관한 DB·outbox는 계정별로 잠그고 그 계정으로 다시 로그인해야 보인다. 다른 계정으로 전송하지 않는다. 삭제 요청을 확정하면 로컬 기록·outbox도 제거하고 해당 계정 작업을 취소한다.

## 17. 1.1.0 추가 하위 타입

| 타입 | 필드 | 규칙·소유 |
| --- | --- | --- |
| `TrackSegment` | `seq:Int`, `kind:SIGNAL_LOST/STOPPED_EXCLUDED/HEADWIND/APP_GAP`, `startedAt:Instant`, `endedAt:Instant?`, `headingDegrees:Double?`, `headwindMps:Double?`, `announced:Boolean` | 006 작성. seq unique, 시각 역전 금지, 같은 kind끼리 겹치지 않는다. endedAt=null은 진행 중 run에서만 허용한다. 방향 [0,360), 맞바람 ≥0은 HEADWIND만 채운다. `APP_GAP`은 이동 시간·거리에 넣지 않는다. Room `run_segments`. |
| `FatigueEvaluation` | `ruleVersion:String`, `evaluated:Boolean`, `notEvaluatedReason:TOO_SHORT/NO_PACE_DATA?`, `sensitive:Boolean`, `sensitiveReasons:Set<CHECKIN_PAIN/CHECKIN_FATIGUE/PREV_RPE_HIGH/PREV_STAGE_FAILED>`, `cadenceAvailable:Boolean`, `gapAvailable:Boolean`, `hrLimitBpm:Int?`, `hrLimitSource:BIRTH_YEAR/DEFAULT?`, `decouplingPct:Double?`, `driftDetected:Boolean?`, `overloadTotalMs:Long?`, `liveEvaluated:Boolean`, `evaluatedAt:Instant` | 008 작성. evaluated=false면 사유 필수. 심박 항목은 심박 기록이 있을 때만 채우고 013 보충 뒤 심박 항목만 다시 쓴다. `sensitiveReasons`는 010 LLM 입력에 넘기지 않는다. Room `run_fatigue_evaluations`. |
| `Improvement` | `kind:FATIGUE/VARIATION/FAST/SLOW/NONE`, `phraseKey:String`, `numbers:Map<String,Double>` | 009 작성. 고칠 점은 항상 하나이고 근거 숫자를 함께 둔다. Room `runs`의 report 열. |
| `ElevationProfile` | `dataset:String`, `points:List<{distanceMeters:Double, elevationMeters:Double?}>`, `fetchedAt:Instant` | 009 작성. 10m 간격, 최대 4,000점. DEM 조회 실패면 null. Room `run_elevation_profiles`. |

전체 1.1.0 추가 항목과 영향 spec은 spec.md Key Entities의 `공통 계약 개정: 2026-10-19 (1.1.0)`에 적었다.

## 18. 기록 초기화 (2026-10-30, US7)

탈퇴(FR-004)와 달리 계정 행을 남기고 데이터만 가입 직후 상태로 되돌린다(FR-030~FR-035). 서버 `AccountResetService`가 `users` 행을 잠근 한 트랜잭션에서 지우고, 실패하면 아무것도 지우지 않는다. 확인은 탈퇴의 `deletion_challenges`에 `purpose`(`DELETION`·`DATA_RESET`)를 더해 같은 방식(5분 일회성 token, 해시만 저장)으로 한다. 삭제용 token으로 초기화하거나 그 반대는 할 수 없다.

아래 표는 Flyway V1~V38에서 계정 식별자를 가진 표 전부다(2026-10-30 기준). 015 시뮬레이터는 서버 표가 없고 앱의 별도 저장 공간만 쓴다. 새 migration이 사용자 소유 표를 더하면 이 표와 `AccountResetService`, `AccountResetIntegrationTest`의 허용 목록을 함께 고친다. 통합 테스트는 `information_schema`에서 계정 열(`user_id`·`requester_id`·`addressee_id`·`user_a`·`user_b`·`blocker_id`·`blocked_id`·`target_user_id`)을 가진 표를 모두 찾아 남김 목록 밖 표에 그 계정 행이 0건인지 본다.

| 표 | 만든 spec | 초기화 | 비고 |
| --- | --- | --- | --- |
| `users` | 001 | 남김 | nickname·provider_subject·age_verified_*·account_hint 그대로, `data_reset_at`만 갱신 |
| `consent_records` | 001 | 남김 | 가입 동의와 이후 철회·재동의 이력 |
| `auth_sessions` | 001 | 일부 | 요청한 session의 family는 남기고 나머지는 `revoked_at`을 채운다 |
| `deletion_challenges` | 001 | 남김 | 쓴 token은 `consumed_at`이 채워지고 만료 뒤 `AccountPurgeJob`이 지운다 |
| `admin_audit_log` | 016 | 남김 | 운영자 감사 기록. FK 없이 `target_user_id`만 가진다 |
| `user_avatars` | 019 | 남김 | 프로필 사진(V54, 2026-11-13). 닉네임처럼 남기고 계정을 실제로 지울 때 cascade로 지운다 |
| `user_profiles` | 001·002·018 | 기본값(신체 정보 남김) | 행을 지우고 가입 때와 같은 기본 행(`user_id`, `updated_at`)을 다시 넣되, 가입 때만 받는 `birth_year`·`height_cm`·`sex`와 현재 체중 `current_weight_kg`은 옮겨 담는다(2026-11-15, S15P31E104-615). revision은 0부터. 018 주간 리포트 알림(`weekly_report_notification_receive`)도 기본값(켜짐)이 된다 |
| `onboarding_progress` | 002 | 지움 | 행이 없으면 온보딩 처음부터 |
| `runs` (+ `check_ins`, `run_calorie_estimates`, `run_target_distance_measurements`, `run_fixed_time_distance_measurements`(1.6.0) cascade) | 001 | 지움 | |
| `measurement_results`, `ladder_reservations`, `goal_change_reservations`, `stage_states`, `journeys`(1.6.0), `ladder_replacement_history` | 001·003·004 | 지움 | FK에 cascade가 없는 표가 있어 참조하는 쪽부터 지운다 |
| `stage_ladders`, `weekly_run_guides` | 004 | 지움 | |
| `feedback_requests`, `feedback_results`, `feedback_reactions` | 010 | 지움 | `feedback_requests` 삭제 trigger가 연결된 품질 점검 표본(`feedback_review_items`·`feedback_review_links`·`feedback_review_history`)을 함께 지운다. 탈퇴와 같다 |
| `weekly_report_requests`, `weekly_reports` | 018 | 지움 | 요청이 리포트를 참조해 요청부터 지운다. `weekly_report_requests` 삭제 trigger가 그 요청에서 뽑은 품질 점검 표본(`feedback_review_items`)을 지우고 대응표(`weekly_report_review_links`)는 FK cascade로 함께 지워진다. 탈퇴는 `users` cascade로 같은 결과다 |
| `xp_awards`, `streak_weeks`, `streak_best`, `notification_settings`, `reminder_logs` | 012 | 지움 | `engagement_change_seq` sequence는 전역이라 그대로 |
| `distance_milestone_streams`, `distance_milestones`, `distance_milestone_changes`, `weight_records` | 011 | 지움 | 체중 기록(이력)은 지우고 현재 체중은 `user_profiles.current_weight_kg`에 남는다. 앱 `WeightCurrentProfileUpdater`는 기록이 없으면 현재 체중을 건드리지 않는다 |
| `training_link.pseudonym_links`(+ `pseudonym_run_links` cascade), `training_link.training_jobs`, `training.training_records` | 011 | 지움 | 이 계정 가명 키의 학습 기록까지 바로 지운다. 초기화 뒤 run은 새 가명 키로 다시 모은다 |
| `push_devices` | 공용 push(018 사용) | 지움 | push 기기는 앱이 다음 실행 때 다시 등록한다 |
| `change_log`, `sync_mutations` | 001 | 지움 | changeSeq는 1부터 다시 시작한다. 이전 cursor를 가진 기기는 session이 폐기돼 다시 로그인하며, 로그인 때 기기 DB를 지운다 |
| `auth_challenges`, `operator_sessions`, `feedback_review_samples`, `feedback_settings`, `feedback_settings_history`, `consent_documents` | 001·010·016 | 해당 없음 | 계정 식별자가 없다 |

다시 올라오는 이전 변경(FR-036): 서버 `DataResetRunStartVerifier`가 `X-Data-Reset-At` 없이 온 run start의 `startedAt + 10분 < users.data_reset_at`이면 항목 REJECTED(422 `DATA_RESET_STALE`)로 거절하고(헤더를 보낸 요청은 시작 시각을 보지 않는다. 기기 시계 오차로 정상 run을 버리지 않기 위해서다), 그 run의 다른 영역은 run이 없어 404다. `DataResetGuard`는 `/me/**` 변경 요청(초기화·삭제 확인과 `DELETE /me` 제외)의 `X-Data-Reset-At` 헤더가 `data_reset_at`(없으면 `none`)과 다르면 409 `DATA_RESET_STALE`로 거절한다. 헤더가 없는 이전 앱 요청은 검사하지 않는다. run start 검사는 계정 잠금 안에서 해 초기화와 순서가 섞이지 않는다.

앱(Room·기기 저장값):

| 대상 | 초기화 |
| --- | --- |
| 계정 DB 파일 `learnrun-<userId>.db`(기록·outbox·cursor 전부) | 지우고 빈 DB로 다시 열어 초기 복원(`InitialRestore`)을 돈다. 서버가 남긴 신체 정보·현재 체중·프로필 사진 주소(`users.avatar_url`)는 이 복원으로 다시 받는다 |
| 그 계정의 WorkManager 작업 | 취소 |
| `AccountDeletionHook`(013 Health Connect 동기화 토큰, 워치 기록 삭제 요청, 대기 중 심박 보충) | 탈퇴와 같이 부른다 |
| 토큰(`TokenStore`) | 남김. 현재 session을 그대로 쓴다 |
| 기기 설정(권한 상태, 음성 안내, 워치 연결 정보, 015 시뮬레이터 저장 공간) | 남김. 계정 기록이 아니라 기기 설정이다 |
| 초기화 시각 모름 표시(`DataResetMarkers`) | 진행 중 표시가 남은 채 앱을 다시 열어 기기 DB를 지우면 서버 초기화 시각을 모르므로 표시하고, 그동안 `X-Data-Reset-At`을 보내지 않는다. 초기 복원 뒤 `GET /me/profile`의 `user.dataResetAt`을 기억하면 지운다 |
| 초기화 표시(`DataResetMarkers`) | 서버 요청 전 "진행 중"을 남기고, 기기 정리를 마치면 지운 뒤 서버의 `dataResetAt`을 계정별로 저장한다. 앱을 다시 열 때 "진행 중"이 남아 있으면 기기 DB를 먼저 지운다. 로그인 응답의 `dataResetAt`이 저장한 값과 다르면 잠가 둔 DB를 지운다 |



## 2026-11-05 폐기 결정에 따른 기존 기록 처리

저장된 `INTERVAL` 러닝은 `MAINTENANCE`로 옮긴다. `intervals`, `intervalSummary`, `adjustments`와 해당 구간 저장 구조는 제거한다. 이미 인정된 완료 수와 적립된 XP는 재계산·차감하지 않는다. 기록 목록·상세에서는 일반 기록 유지로 보여 주며, 없어진 구간 값으로 통과나 완료를 새로 추정하지 않는다. 앱·서버 데이터 마이그레이션 구현은 007 Phase 9의 T048·T050에서 진행한다.

## 2026-11-06 자동 일시정지 제거에 따른 기존 기록 처리

자동 일시정지(005 US5·006 US5)는 기능을 없앴다(S15P31E104-459). 프로필의 `autoPause`와 시작 조건 `RunStart.autoPause`를 지우고, `Pause.kind`는 `MANUAL`만 남긴다. 저장된 `AUTO` 일시정지는 이미 이동 시간에서 빠진 구간이라 `MANUAL`로 이름만 바꿔 남기고, 멈춤(판정 제외) 구간으로 되돌리거나 시간을 다시 계산하지 않는다. 앞으로의 멈춤은 설정과 관계없이 006 `STOPPED_EXCLUDED` 구간으로만 남는다. 서버는 Flyway V44(`user_profiles.auto_pause` 삭제, `runs.start_snapshot`의 `autoPause` 키 제거, `tracking.pauses[].kind` 치환), 앱은 Room 22→23(`user_profiles.auto_pause`·`runs.auto_pause`·`run_sessions.auto_pause_enabled` 삭제, `run_pauses.kind` 치환)으로 옮긴다. 서버는 모르는 키를 받지 않으므로 `autoPause`를 보내는 옛 앱 빌드는 400을 받는다. 인터벌 제거 때와 같이 앱·서버를 함께 배포한다.
