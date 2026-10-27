# 005 기술 결정

기준일: 2026-10-19. 2026-10-21에 003·004·006·007·013 구현에 맞춰 §1·§2·§8·§10·§11·§12를 고쳤다(§13). 공통 스택·동기화·권한 흐름은 [001 research](../001-foundation/research.md)와 [001 android-interfaces](../001-foundation/contracts/android-interfaces.md)를 따른다. 초안 값은 `PreRunConfig`에 모은다.

## 1. GPS 준비 판정

- **Decision**: 006 `LocationUpdates` port(core/domain `tracking`)의 `fixes()`를 그대로 쓰고, 화면이 STARTED일 때만 구독한다. 구현은 006이 `core/data/location`에 둔 `FusedLocationSource`(FusedLocationProviderClient, `PRIORITY_HIGH_ACCURACY`, 간격 1초)다. 005는 별도 위치 소스를 만들지 않는다. `GpsReadinessEvaluator`는 아래 상태를 낸다.

| 상태 | 조건 |
| --- | --- |
| `PERMISSION_REQUIRED` | 001 PermissionState.location = NONE |
| `LOCATION_OFF` | 위치 서비스 꺼짐 |
| `SEARCHING` | 위 둘이 아니고 아직 READY 조건을 못 채움 |
| `SLOW` | SEARCHING이 60초 이상 계속됨. 안내만 바꾸고 버튼은 잠금 |
| `READY` | 마지막 fix의 `accuracy ≤ 20m`이고 fix 나이(`elapsedRealtimeNanos` 기준) ≤ 5초 |

READY에서 조건을 벗어나도 10초 동안은 READY를 유지하고, 10초 넘게 조건을 못 채우면 SEARCHING으로 돌아간다. 60초 타이머는 화면 진입, 권한 획득, 위치 서비스 켜짐 때 다시 시작한다.
- **Rationale**: Fused provider는 GNSS·Wi-Fi·셀을 합쳐 첫 fix가 빠르고, 006 추적과 같은 소스(같은 객체)를 써야 시작 직후 위치 품질이 이어진다. 오래된 fix(캐시)는 정확도 값이 좋아도 현재 위치가 아니라서 나이 제한을 둔다. 10초 유예는 정확도가 20m 언저리에서 흔들릴 때 버튼이 깜박이는 것을 막는다.
- **Alternatives considered**: `LocationManager.GPS_PROVIDER` 직접 사용은 순수 GNSS라 기준이 명확하지만 첫 fix가 느리고 006과 소스가 달라진다. 위성 수(`GnssStatus`) 기준은 기기별 편차가 커서 정확도 값보다 설명하기 어렵다.

화면을 벗어나면(ON_STOP) 요청을 해제한다(FR-022). 시작 버튼을 누른 경우에는 006 추적 runner가 자기 위치 요청을 등록했다는 신호를 받은 뒤 해제해 fix가 끊기지 않게 한다. 워치만 방식이면 휴대폰은 GPS를 요청하지 않는다(spec Edge Cases).

2026-10-22 보완: 006의 위치 수집은 서비스 자체가 아니라 앱 범위 runner가 맡는다. 해당 runner 구독의 `fixes(onRegistered)`가 OS 등록 성공을 알린 뒤에만 `Started`·`start` 성공을 내도록 RunSession 계약 1.2.0에 명시했다. 별도 ack API나 첫 fix 대기는 추가하지 않는다. 등록 실패·시간 초과는 `LOCATION_REGISTRATION_FAILED`이며 005는 draft를 유지한다. 대기는 5초이고, 시간이 넘어도 구독이 살아 있으면 느린 기기·Play 서비스 콜드 스타트를 고려해 한 번 더 기다린다(최대 10초). 5초는 실기기 검증이 필요한 임시 상한이다.

## 2. 위치 서비스 꺼짐 감지

- **Decision**: 006 `LocationUpdates.availability(): Flow<LocationAvailability>`(`AVAILABLE`/`OFF`)를 쓴다. 006 구현이 이미 `LocationManager.isLocationEnabled`와 `PROVIDERS_CHANGED_ACTION` broadcast로 지금 상태를 먼저 내고 바뀔 때마다 보내므로, 005는 별도 `LocationServiceStatusProvider`를 만들지 않는다. 권한 카드는 001 `PermissionStateProvider.requestNext()`/`openSettings()`를 쓰고, 위치 서비스가 꺼졌으면 `Settings.ACTION_LOCATION_SOURCE_SETTINGS`로 보낸다.
- **Rationale**: 001 PermissionState는 권한만 다루고 위치 서비스 스위치는 없다. FR-021은 둘 다 권한 카드로 처리하라고 한다.
- **Alternatives considered**: `SettingsClient.checkLocationSettings`의 resolution dialog는 한 번 눌러 켤 수 있어 편하지만 "OS 설정으로 가는 길"(001)과 흐름이 달라진다. 구현 때 보조 수단으로 쓸 수 있으며 기본은 설정 화면 이동이다.

## 3. 날씨 제공자

- **Decision**: 서버가 기상청 단기예보 조회서비스의 초단기예보(`getUltraSrtFcst`)를 호출한다. 앱은 `GET /weather/wind?lat&lon`만 부른다([contracts/weather-api.yaml](contracts/weather-api.yaml)). 서버는 좌표를 기상청 5km 격자(nx, ny)로 바꿔 외부에 격자만 보내고, `(nx, ny, baseDateTime)` 키로 Caffeine 캐시(최대 65분)를 둔다. 응답은 지금 시각이 속한 정시부터 3시간의 `WSD`·`VEC`다. 새 발표를 쓰는 매시 45~59분에는 지금 정시 값이 없어 다음 정시부터 3시간을 준다. 제공자는 `WeatherProvider` port 뒤에 둔다. 서비스 키가 없으면 가짜 값을 기상청 예보처럼 내보내지 않도록 503으로 응답하고, FAKE 제공자는 로컬·테스트에서 명시할 때만 쓰며 출처를 "테스트 데이터"로 둔다.
- **Rationale**: 국내 사용자에게 시간별 풍속·풍향을 1시간 간격으로 무료 제공하고, 격자 단위라 정밀 좌표가 외부로 나가지 않는다. 같은 격자 사용자끼리 캐시를 나눠 호출 수가 사용자 수가 아니라 "격자 × 시간"에 비례한다. 서비스 키를 앱에 넣지 않는다.
- **Alternatives considered**: Open-Meteo는 키 없이 쓰기 쉽지만 무료 API는 비상업 조건이라 상업 이용 시 유료 계약이 필요하다. OpenWeatherMap One Call 3.0은 일정 호출 이후 과금이다. 앱에서 직접 호출하면 키 노출과 좌표 외부 전송이 생긴다.
- **확인 필요(후속: 005)**: 공공데이터포털 개발·운영 계정의 일일 호출 한도, 초단기예보 발표 시각과 실제 제공 지연, 공공누리 이용 조건(출처 표시 위치), 국외 위치 처리. 임시 기본값: 개발 계정 한도 안에서 격자 캐시로 운영, 출처 표기는 날씨 칸 하단 작은 글씨, 격자 범위 밖 좌표는 422 `OUT_OF_COVERAGE`로 응답하고 앱은 "날씨를 못 가져왔어요"로 처리한다. 확인 결과에 따라 FR-023 3시간과 FR-027 1시간을 조정한다(spec Assumptions).

## 4. 날씨 캐시와 위치 기준

- **Decision**: 앱 Room `weather_cache`에 마지막 응답 하나를 둔다. 재사용 조건은 `fetchedAt`이 1시간 이내이고 질의 위치와 현재 위치가 10km 미만이다. GPS READY 전에는 첫 fix(정확도 무관)로 묻는다. 006 `LocationUpdates`에는 마지막 위치 조회가 없다(§13). 이후 READY fix가 질의 위치와 10km 이상 다르면 다시 묻는다. 1시간이 지났는데 다시 받지 못하면 오래된 값을 쓰지 않고 비운다(FR-027). 다시 받지 못했을 때는 지금 위치에서 10km 안인 값만 보여 준다. 먼 곳의 예보를 지금 위치 날씨처럼 보이지 않게 하려는 것이다. 요청 실패와 빈 응답은 캐시하지 않고, 1분 뒤 다음 fix(정확도 무관)로 다시 묻는다. 위치 요청 오류(권한 외)는 5초 뒤 다시 구독한다.
- **Rationale**: FR-027·FR-028과 Edge Cases를 그대로 옮겼다. 좌표는 소수 둘째 자리(약 1km)로 줄여 보내므로 10km 기준과 충돌하지 않는다.
- **Alternatives considered**: 서버 캐시만 쓰면 오프라인 재진입 때 1시간 안 값을 보여 줄 수 없다(US4-5).

출발 시 run의 `weather`에는 화면에 보인 시간별 항목(최대 3개)을 그대로 복사한다. 실패면 빈 목록이다. 조회 시각·질의 위치는 로컬 캐시에만 두고 run에는 넣지 않는다.

## 5. 준비 상태 보관(30분)

- **Decision**: Room 로컬 전용 `prerun_drafts`에 사용자당 한 행을 둔다. 체크인을 마친 시각부터 30분이 지나면 읽을 때 버리고 처음부터 묻는다. 시작 버튼을 누르면(run 생성 성공 후) 지운다. 자동 일시정지는 프로필 값이라 draft에 따로 두지 않는다.
- **Rationale**: FR-009. 프로세스가 죽어도 남아야 해서 메모리(`SavedStateHandle`)만으로는 부족하다. 서버에 올릴 이유가 없다(출발 시 run으로 간다).
- **Alternatives considered**: DataStore도 가능하지만 001이 Room을 로컬 저장 기준으로 정했고 계정별 잠금(001 로그아웃 규칙)을 같은 방식으로 적용하기 쉽다.

## 6. 기본값 저장 시점

- **Decision**: 자동 일시정지는 토글 즉시 `ProfileRepository.patch`(FR-031)하고 이번 값은 시작 요청 `autoPause`로 run에 남긴다. 달리기 방식·휴대폰 위치는 출발(또는 워치로 보내기)에 성공했을 때 patch한다.
- **Rationale**: 준비만 하고 취소한 값이 다음 기본값을 바꾸지 않게 한다. spec US2-3·FR-013의 "출발에 성공했을 때"와 같다.

## 7. 접힘 요약과 펼침 조건

- **Decision**: 방식·휴대폰 위치·자동 일시정지는 "휴대폰만 · 주머니 · 자동 일시정지 켜짐"처럼 한 줄로 접는다. 아래 중 하나면 펼친 채로 연다.
  1. 휴대폰 위치를 한 번도 고른 적이 없다(`UserProfile.defaultPhonePosition == null`, 001 계약 1.1.0).
  2. 기본 방식이 지금 잠겨 있다: 워치만인데 인터벌·측정, 워치 방식인데 워치가 "권한 없음"·"끊김"·미연결.
- **Decision**: 유효 달리기 방식이 PHONE이고 `defaultPhonePosition`과 draft의 `phonePosition`이 모두 null이면 임의의 위치를 선택하지 않는다. 사용자가 주머니·암밴드·손 중 하나를 고를 때까지 `primaryAction`의 시작 버튼을 비활성화하고, `PreRunStartRequestFactory`도 위치 없는 PHONE 요청을 만들지 않는다.
- **Rationale**: FR-002는 처음 사용자와 워치만 잠금만 예로 들지만, 기본값이 잠겼으면 어차피 다시 골라야 한다. 같은 규칙으로 묶었다. 화면과 요청 생성 경계에서 같은 조건을 확인해야 UI를 우회해도 SC-003을 지킬 수 있다.
- **Alternatives considered**: 처음 사용자에게 HAND를 임의 기본값으로 넣는 방식은 실제 소지 위치와 다른 케이던스 기준을 기록할 수 있어 제외했다.

- **Decision**: 워치 방식 잠금은 사용자 조치가 다른 네 상황을 별도 문구로 구분한다. `WATCH_PERMISSION`은 "워치에서 측정 권한을 허용해 주세요", `WATCH_DISCONNECTED`는 "워치 연결이 끊겼어요", `INTERVAL_NEEDS_PHONE`은 "인터벌은 휴대폰을 들고 달려야 해요", `ASSESSMENT_NEEDS_PHONE`은 "실력 재기는 휴대폰을 들고 달려야 해요"를 쓴다. `WATCH_NOT_CONNECTED`는 워치 방식을 숨기고 PHONE으로 고정하므로 잠금 문구에 포함하지 않는다.
- **Rationale**: 권한 없음과 연결 끊김은 사용자가 취해야 할 조치가 다르므로 문구에서도 원인을 구분한다.
- **Alternatives considered**: 두 상태를 공통 문구로 합치는 방식은 사용자가 필요한 조치를 구분할 수 없어 제외했다.

## 8. 워치만 전달과 시작 조건

- **Decision**: 워치만은 시작 버튼 대신 "워치로 보내기"를 쓴다. 005가 `IdGenerator`로 runId를 한 번 발급해 `PreRunStartRequestFactory`가 만든 요청의 `start.runId`에 넣고, 004 `StageRepository.prepareStart(request.start)`(mode = WATCH)를 불러 RESERVED 재측정 교체를 적용한 같은 runId의 snapshot을 받은 뒤, 요청·snapshot을 013 `WatchPrepSender.send(request, snapshot)`로 넘긴다(013 FR-036, 013 contracts/watch-prerun.md §2). 날짜는 따로 넘기지 않고 snapshot의 `localDate`·`zoneId`·`belongingWeek`를 쓴다. 휴대폰 GPS·위치 권한은 이 버튼을 막지 않는다(워치 GPS는 013 FR-022).
- **Rationale**: FR-016. 휴대폰은 워치의 출발 시점을 모르므로 전달 시점을 출발로 보고 교체를 적용해, 워치가 교체 전 목표로 달리지 않게 한다. 013은 runId·snapshot을 자체 생성하지 않고 누락·불일치를 거절하므로, 같은 runId를 요청과 snapshot에 넣는 일은 005가 맡는다. 출발 시각은 워치가 정한다. 전달 뒤 워치에서 시작하지 않은 경우의 처리는 004 research §12에 남겼다.
- **1.1.0과 다른 점**: 처음 설계는 "run id는 워치가 정한다"였지만 013 계약이 005의 사전 발급으로 정해졌다.

## 9. 통증 부위 코드

- **Decision**: `PainArea` = `KNEE`(무릎), `ANKLE`(발목), `SOLE`(발바닥), `SHIN`(정강이), `CALF`(종아리), `THIGH`(허벅지), `LOWER_BACK`(허리), `OTHER`(기타). 표시 순서도 이 순서다.
- **Rationale**: FR-010 초안 목록. 008·010은 코드만 읽고 LLM에도 코드만 넘긴다(001 CheckIn).
- **Alternatives considered**: 자유 입력은 의료 정보가 섞이고 LLM 전송 규칙(001 §7)과 맞지 않는다.

## 10. 초안 값과 기본값

| 항목 | spec 근거 | 임시 기본값 |
| --- | --- | --- |
| GPS 잡힘 정확도 | FR-017 | 20m(fix 나이 5초 이내, 이탈 유예 10초는 이번 설계 기본값) |
| GPS 안내 전환 | FR-020 | 60초 |
| 체크인 유지 | FR-009 | 30분 |
| 날씨 표시 범위 | FR-023 | 지금 정시부터 3시간 |
| 날씨 유효 시간 | FR-027 | 1시간 |
| 날씨 재요청 거리 | FR-028 | 10km |
| 강풍 기준 | FR-024 | 3시간 중 하나라도 5m/s 이상. 005가 `WindRules.STRONG_WIND_MPS`를 만들고, 지금 숫자 5.0으로 들어 있는 006 `TrackingRuleConfig.headwindMps` 기본값도 이 상수를 쓰게 바꿔 맞바람 안내와 공유한다 |
| 통증 부위 | FR-010 | §9의 8개 |
| 자동 일시정지 기본 | FR-030 | 켜짐(001 profile 초기값과 같음) |
| 인터벌·측정의 워치만 잠금 | FR-015 | 잠금, 안내 문구 spec 그대로 |
| 날씨 요청 타임아웃 | 이번 설계 | 앱 5초, 서버→기상청 3초 |

## 11. spec·001과 어긋나는 점

2026-10-19 분석 반영으로 spec US2-3·FR-013·FR-016·FR-031 문구를 고쳤고, 001 계약 1.1.0에 맞춰 설계를 바꿨다.

| 항목 | 내용 | 임시 처리 |
| --- | --- | --- |
| 휴대폰 위치 "기본 선택 없음" | US2-1은 처음 사용자에게 기본 선택이 없고, FR-002·FR-012는 PHONE의 휴대폰 위치를 필수로 둔다. | 001 계약 1.1.0에서 `UserProfile.defaultPhonePosition`은 nullable로 유지한다. null이면 선택 없이 펼치고 Start를 비활성화하며, 요청 팩토리도 PHONE + null을 거부한다. 휴대폰 위치 이력 조회나 임의 기본값은 쓰지 않는다. |
| 통증 부위 복수 선택 | FR-005·US1-3은 여러 부위를 고른다. | 001 계약 1.1.0 `CheckIn.painAreas: List<String>`에 §9 순서로 넣는다. 기존 `painArea`는 쓰지 않는다. |
| 자동 일시정지의 run 기록 | FR-031은 이번 달리기에 반영하라고 하고 009는 "자동 일시정지를 꺼 둔 기록"을 구분한다. | 001 계약 1.1.0 `RunStart.autoPause`에 시작 요청 값을 저장한다. |
| 자동 일시정지 담당 | 001 data-model은 "동작은 005가 정한다", 005 Assumptions는 "멈춤 감지 기준은 006"이라고 한다. | 005는 켜짐/꺼짐 값만, 감지 기준은 006으로 본다. |
| 위치 서비스 꺼짐 | 001 PermissionState에 위치 서비스 상태가 없다. | 006 `LocationUpdates.availability()`(§2). |
| 워치만과 위치 권한 카드 | FR-021은 "시작 화면"에서 시작 버튼 자리에 권한 카드를 두지만, 워치만은 휴대폰에서 시작하지 않는다. | 워치만은 휴대폰 위치 권한으로 막지 않는다(§8). 날씨는 위치가 없으면 실패 처리. |
| 워치만 + 재측정 교체 예약 | 004는 예약을 "다음 스테이지 달리기 출발" 때 적용하는데, 워치만은 휴대폰이 출발 시점을 모른다. | 005가 runId를 발급한 요청으로 004 `prepareStart`(mode = WATCH)를 불러 교체를 적용하고 교체 반영 snapshot을 보낸다(§8, FR-016). |
| GPS 상태 "불가" | Key Entities에 GPS 상태 "불가"가 있으나 FR에 정의가 없다. | `PERMISSION_REQUIRED`·`LOCATION_OFF`를 "불가"로 본다. |

## 12. 시작 요청 조립과 화면 slot

- **Decision**: 시작 버튼 연결은 005가 소유한다. `PreRunStartRequestFactory`가 draft·004 선택·003 `AssessmentPlan`·007 `IntervalPlan`을 006 `RunStartRequest(start, policyInput)`로 묶고, `StartRun`이 006 `RunSessionController.start`를 직접 부른다. `policy`는 006이 `start.kind`에서 정한다. 측정은 003 `AssessmentStartMapper.toStartRequest`로 `start`를 만들고 `policyInput`은 `NoPolicyInput`이다. 인터벌은 `policyInput = IntervalPlan`이다. 측정 안내 카드(003 `FirstAssessmentGuideCard(plan)`), 종류·단계 선택(004 `RunSelectionPanel(plan, selection, onSelectionChange, onReassess)`), 인터벌 구역(007 `IntervalPlanSection(plan)`)은 `PreRunScreen`의 slot으로 받고 app 모듈 `LearnRunNavHost`가 채운다.
- **Rationale**: 중간 타입(`PreRunHandoff`)과 adapter(`RunLauncher`)를 없애 006 계약 하나로 시작 경로를 맞춘다. feature 모듈끼리 직접 참조하지 않아 004 ↔ 005 사이 모듈 순환이 생기지 않는다(001 화면 이동 규칙).
- **Alternatives considered**: feature/prerun이 feature/stage·assessment·interval에 직접 의존하면 004 홈이 005 route로 이동할 때 순환이 생긴다.

자동 일시정지 설정 항목은 feature/prerun의 `AutoPauseSettingItem` composable이고, app 모듈 `SettingsScreen`이 001 설정 뼈대의 "목표·달리기" 그룹에 넣는다.

## 13. 다른 spec 구현과 맞춘 점 (2026-10-21)

003·004·006·007·013이 dev에 들어온 뒤 실제 코드와 005 설계를 대조했다. 계약 상세는 [contracts/prerun-handoff.md](contracts/prerun-handoff.md) 1.2.0에 있다.

| 항목 | 처음 설계 | 실제 구현 | 005 처리 |
| --- | --- | --- | --- |
| 004 계획 관찰 | `ObserveTodayRunPlan()`(core/data) 직접 호출 | core/domain port `TodayRunPlanReader.observe()`, 구현 `ObserveTodayRunPlan` | feature/prerun은 port만 쓴다. feature 모듈은 core:data에 의존할 수 없다 |
| 004 선택 패널 | `RunSelectionPanel(plan, selection, onSelectionChange)` | `onReassess` 인자 추가 | app이 003 재측정 route로 이어 준다 |
| 003 측정 계획 | `AssessmentPlanFactory.create(profile, stage, clock): AssessmentPlan` | `create(profile, stage): DomainResult<AssessmentPlan>`, 종류는 `stage` 유무로 결정 | 실패면 측정 모드를 열지 않고 오류를 보여 준다 |
| 003 측정 시작 | `policyInput = AssessmentPlan` | `AssessmentPlan`은 `PolicyInput`이 아니고, `AssessmentStartMapper.toStartRequest`가 `goalSnapshot`에 구성을 넣는다 | 측정 요청은 매퍼로 만들고 `policyInput = NoPolicyInput` |
| 측정 정책 등록 | 006에 ASSESSMENT `RunPolicy`가 있다고 가정 | 003 측정 규칙은 완료됐지만 `AssessmentEndPolicy`를 006 `RunPolicy`로 감싸 등록하는 어댑터가 003·006 어느 tasks에도 없다. 등록된 정책은 STAGE(006)·INTERVAL(007)뿐이다 | 측정 시작은 `Validation(NOT_ALLOWED, "policy")`로 실패한다. 어댑터가 들어올 때까지 측정 시작 연결을 끝낼 수 없다(contracts/prerun-handoff.md §7) |
| 006 시작 요청 | `policy`·`draftId`·`preparedAt`·`localDate`·`zoneId`·`lastFix` 필드 | `RunStartRequest(start, policyInput)`. `policy`는 `start.kind`에서 정한다. 나머지 필드는 없다 | 요청에 넣지 않고 005 안에서만 쓴다 |
| 006 위치 | `FusedLocationSource` 직접 사용, 마지막 위치 조회 | `LocationUpdates` port(`fixes()`, `availability()`). 마지막 위치 조회 없음 | port를 쓰고, 날씨 첫 질의는 첫 fix를 기다린다 |
| 006 위치 오류 | `Validation(LOCATION_UNAVAILABLE)` | RunSession 계약 1.2.0에서 등록 실패·시간 초과는 `LOCATION_REGISTRATION_FAILED`로 반환한다. 기존 `NOT_ALLOWED`(runSession·policy)·`FOREGROUND_START_FAILED`도 유지한다 | 권한·위치 서비스는 시작 전에 권한 카드로 막고, 등록 실패는 draft를 유지해 재시도를 허용한다 |
| 006 강풍 기준 | `WindRules.STRONG_WIND_MPS` 공유 | `TrackingRuleConfig.headwindMps = 5.0` 숫자만 있음 | 005 US4에서 `WindRules`를 만들고 006 기본값이 이 상수를 쓰게 바꾼다 |
| 007 인터벌 | `IntervalPlanner.build(IntervalPlanInput)` | 같은 이름. object이고 `config` 기본값이 있다. 004 Phase 7 전에는 `prepareStart`가 INTERVAL에 호출자 `startSnapshot`을 요구한다 | 인터벌 선택·시작 연결은 004 Phase 7 뒤에 한다 |
| 013 워치 | 이름 미확정, run id는 워치가 정함 | `WatchStatusProvider`·`WatchPrepSender`(core/domain `watch`), Fake는 core/fixtures `watch`. runId는 005가 미리 발급 | §8 |
| app route | `PreRunRoute`를 새로 등록 | `run-start/stage`·`run-start/assessment/first`·`run-start/assessment/reassessment` route와 자리 화면이 이미 있다 | route 문자열은 그대로 두고 자리 화면을 `PreRunRoute`로 바꾼다 |
