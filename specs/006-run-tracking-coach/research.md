# 006 기술 조사와 결정

기준일 2026-10-19. 001 [research.md](../001-foundation/research.md)의 공통 결정(스택, Room·outbox, runId 발급, 코치 규칙)은 다시 다루지 않는다. spec의 초안 값은 아래 결정을 임시 기본값으로 쓰고, 모두 `TrackingRuleConfig`(버전 `tracking-1`) 한 곳에 모아 바꿀 수 있게 한다. 기록에는 쓴 규칙 버전을 남긴다.

## 1. 화면이 꺼져도 도는 실행 단위

- **Decision**: `LifecycleService`를 `foregroundServiceType="location"`으로 선언하고, 시작 버튼을 누른 직후(앱이 보이는 상태) `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_LOCATION)`으로 올린다. 권한은 `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`(API 34+), `POST_NOTIFICATIONS`(API 33+), `ACTIVITY_RECOGNITION`(API 29+), `WAKE_LOCK`. 달리는 동안 `PARTIAL_WAKE_LOCK`을 잡고 종료 때 놓는다. `onStartCommand`는 `START_NOT_STICKY`를 돌려준다. 백그라운드 위치(`ACCESS_BACKGROUND_LOCATION`)는 요청하지 않는다.
- **Rationale**: 앱이 보일 때 시작한 위치 FGS는 사용 중 위치 권한만으로 화면 끔 상태에서도 위치를 받는다. Android 14+는 FGS 타입별 권한을 검사하고, 시스템이 백그라운드에서 다시 띄운 FGS에는 사용 중 위치 권한이 주어지지 않는다. 그래서 sticky 재시작에 기대지 않고 앱을 다시 열 때 이어 가는 흐름(FR-005)으로 맞췄다. wake lock은 1Hz 위치 콜백 사이에도 메트로놈, 음성 큐가 밀리지 않게 하려는 것이다.
- **Alternatives considered**: WorkManager·AlarmManager 주기 작업은 1Hz 기록이 불가능하다. `:tracking` 별도 프로세스로 UI 크래시와 기록을 떼는 방식은 Room 다중 인스턴스 무효화와 IPC가 필요해 MVP에서는 제외한다. UI 크래시로 기록이 끊긴 사례가 현장 테스트에서 나오면 다시 검토한다. `health` FGS 타입은 걸음 센서 수신에 필요하지 않아 쓰지 않는다.

진행 중 알림은 `IMPORTANCE_LOW` 채널 "러닝 기록"에 띄운다. 경과 시간은 `setUsesChronometer`로 시스템이 그리고, 거리는 중간 저장 때(10초) 갱신한다. 일시정지·재개는 알림 action으로 바로 처리한다. 알림에는 "종료" action도 두지만 누르면 바로 끝내지 않고 달리기 화면을 열어 길게 누르기로 끝내게 한다(FR-001의 종료 조작, FR-003의 실수 방지). 알림 권한이 없으면 서비스는 그대로 돌고 알림만 숨는다. 이 경우 시작 때 한 번 알린다.

Play Console의 위치 FGS 사용 신고(용도 설명·영상)는 출시 체크 항목으로 둔다.

## 2. 위치 수집

- **Decision**: `FusedLocationProviderClient.requestLocationUpdates`에 `LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).setMinUpdateIntervalMillis(1000L).setMaxUpdateDelayMillis(0).setWaitForAccurateLocation(false)`를 쓴다. 콜백은 서비스 전용 `HandlerThread` looper에서 받는다. `LocationAvailability` 콜백과 `PROVIDERS_CHANGED_ACTION`으로 위치 서비스 꺼짐을 감지한다.
- **Rationale**: 1초 간격이어야 1km 구간 경계, 멈춤·재개 5초·3초 판정을 초 단위로 맞출 수 있다. 실시간 코칭이라 배치 전달은 쓰지 않는다. Galaxy·Pixel 모두 GMS가 있어 FLP의 Doppler 속도(`Location.speed`)와 정확도 추정을 그대로 쓸 수 있다.
- **Alternatives considered**: `LocationManager.GPS_PROVIDER` 직접 사용은 Play services 의존이 없지만 실내·도심 초기 fix가 느리고 속도 정확도 처리를 직접 해야 한다. GMS 없는 기기는 001 범위 밖이다. 2초 이상 간격은 배터리에 유리하지만 멈춤 판정·구간 경계 오차가 커져 제외했다.

`FusedLocationSource`는 005가 시작 화면에서 날씨용 현재 위치를 얻을 때도 같이 쓰므로 `core/data/location`에 두고, looper는 호출하는 쪽이 넘긴다.

배터리 목표(60분 15% 이하)는 GNSS 1Hz + 화면 끔 + wake lock 기준 실측으로 확인한다. 넘으면 정지·일시정지 중에만 `PRIORITY_BALANCED_POWER_ACCURACY` 5초로 내리는 것을 먼저 적용한다.

## 3. 시각과 순서

- **Decision**: 모든 경과·이동 시간은 `SystemClock.elapsedRealtimeNanos` 차이로 잰다. 기록 시각은 `startedAt`(시작 때 `Clock` 값) + (샘플의 `elapsedRealtimeNanos` − 시작 시 `elapsedRealtimeNanos`)로 만든다. 위치 샘플은 `Location.elapsedRealtimeNanos`를 쓴다. 중간 저장에는 wall clock, elapsedRealtime, `Settings.Global.BOOT_COUNT`를 함께 남긴다.
- **Rationale**: 기기 시각·시간대가 바뀌어도 경과 시간과 경로 점 순서가 흔들리지 않는다(FR-011). 재부팅 뒤에는 elapsedRealtime이 0부터 다시 시작하므로 boot count가 바뀌었으면 공백 길이를 wall clock으로 추정한다.
- **Alternatives considered**: `Location.time`(GNSS UTC)은 fused 위치에서 시스템 시각이 섞일 수 있어 순서 기준으로 쓰지 않는다. `System.currentTimeMillis` 차이는 시각 보정에 깨진다.

## 4. 위치 이상치 필터와 신호 불량

- **Decision**: 위치 점마다 아래 순서로 거른다.
  1. elapsedRealtime이 직전 점 이하 → 버림
  2. 수평 정확도 > 20m → 경로 점으로는 저장(`accuracyMeters` 그대로)하되 거리·페이스 계산에서 뺌
  3. 직전 채택 점 대비 속도 > 10m/s(36km/h) → 버림
  4. 멈춤 상태이거나 Doppler 속도가 1.5km/h 미만이면, 이동량이 정확도 반경 안일 때 거리 0으로 봄(제자리 흔들림 억제). 멈춤 확정 전이라도 위치가 기준점 5m 안에 5초 넘게 머물면 같은 처리를 한다(2026-11-04 변경 T187, 2026-11-17 변경 T236).

  채택할 점이 10초 넘게 없거나 정확도 > 20m 상태가 10초 넘게 이어지면 그 시작 시각부터 `SIGNAL_LOST` 구간을 연다. 좋은 점이 연속 3개 들어오면 닫는다. 구간 사이 거리는 메우지 않고(FR-007), 경로는 끊어 그린다.
- **Rationale**: 정확도·속도 게이트만으로도 400m 트랙 ±3%를 넘는 주원인(터널 출구 튐, 건물 반사)을 대부분 거른다. 20m는 003 "위치 정확도 나쁜 구간" 비율과 같은 기준으로 쓴다.
- **Alternatives considered**: Kalman filter는 위치를 부드럽게 하지만 튜닝 비용이 크고 터널 구간을 보간해 "메우지 않는다"는 요구와 충돌할 수 있다. MVP는 게이트 방식으로 시작하고 SC-002 실측이 기준을 못 넘으면 도입한다. 지도 매칭은 지도 provider가 미정(001 research 9절)이라 제외했다.

## 5. 현재 페이스와 페이스 상태

- **Decision**: 현재 페이스는 FLP Doppler 속도의 5초 지수 이동 평균으로 계산한다. 속도 정확도 추정(`speedAccuracyMetersPerSecond`)이 1m/s를 넘는 속도는 평균과 멈춤 판정에 넣지 않는다(2026-11-04 추가, T188). 속도가 없는 점은 채택 점 간 거리/시간으로 대신한다. 평균 페이스는 이동 시간 / 채택 거리다. 실시간 게이지와 음성 안내는 GAP를 쓰지 않은 페이스로 판정한다. 상태는 매초 `SLOW / IN_RANGE / FAST`로 나누고, 같은 상태가 10초 이어지면 확정한다.
- **Rationale**: 1Hz 위치 차분은 3~5m 흔들림 때문에 10초 창에서도 ±15% 넘게 튄다. Doppler 속도는 오차가 작아 10초 판정에 맞다. GAP는 고도 평활화에 수십 초가 걸려 실시간 안내가 늦어진다. 통과 판정(009)은 끝난 뒤 GAP 1분 페이스로 따로 계산하므로 실시간 안내와 섞지 않는다.
- **Alternatives considered**: 실시간 GAP 게이지는 오르막에서 덜 "느림"으로 보이는 장점이 있지만 지연과 고도 잡음이 커서 뒤로 미룬다. 사용자 테스트에서 오르막 오해가 크면 다시 본다.

## 6. 페이스 안내 규칙 (FR-016~020)

| 항목 | 임시 기본값 | 근거·대안 |
| --- | --- | --- |
| 1km 구간 안내 | 구간 경계 통과 시 "N킬로 달렸어요, 페이스는 M분 S초, 앞으로 X분 남았어요" 한 문장. 페이스가 없으면 페이스 설명만 생략한다. | 001 코치 규칙(한 문장·3초) 검사 대상. 3초를 넘으면 숫자 표현을 줄인다. |
| 처음 1km | 거리 1km 전, FAST 확정 시 "초반에는 조금 천천히 달리세요". 008 과강도 신호가 있으면 같은 자리에 "처음부터 너무 빨라요, 속도를 줄이세요" | FR-019. 008 요청을 006이 처음 1km 문구로 바꿔 한 번만 말한다([voice-guidance.md](contracts/voice-guidance.md)). |
| 빠름 | FAST 10초 확정 | spec 초안 그대로 |
| 범위 안 | 범위 밖 → IN_RANGE 10초 확정 | spec 초안 그대로 |
| 흔들림 | 최근 60초 안 10초 평균 페이스의 최댓값−최솟값 ≥ 목표 범위 폭 → "일정한 속도로 달리세요" | spec 초안. 008의 "숨을 고르면서 달리세요"와 다른 문구. |
| 같은 문구 간격 | phraseKey별 60초 | spec 초안 |
| 느림 | 게이지만 "느림" 표시, 음성 없음 | spec FR-018(2026-10-20 clarify). 느림 문구는 만들지 않는다. |
| 목표 달성 뒤 | `goalCompletedAt`이 생기면 페이스 상태 안내(`pace.*`)와 1km 구간 안내(`split.km`)를 더 만들지 않는다. 008 안내·배터리·위치 상실 알림은 그대로 | spec FR-025(2026-10-20 clarify) |

측정(003)처럼 목표 페이스가 없으면 페이스 안내를 하지 않는다(FR-010).

## 7. 멈춤 감지 (FR-031~032, 003 FR-006)

2026-11-06 자동 일시정지 제거(S15P31E104-459): 아래 "켜짐" 분기와 신호음은 지웠다. 멈춤은 설정과 관계없이 `STOPPED_EXCLUDED`로만 남는다.

- **Decision**: `MotionDetector` 하나가 세 용도를 같이 판정한다. 입력은 Doppler 속도 3점 중앙값과(권한이 있으면) 최근 걸음 수다.
  - 멈춤: 속도 < 1.5km/h가 5초. 걸음은 멈춤을 막지 않는다(2026-11-17 걷기 보호 삭제, T235). 제자리에서 휴대폰을 흔들면 걸음이 잡히고, 흔들 때 GPS 속도가 1~1.5km/h로 나오면 걷기 보호 때문에 멈춤이 되지 않아 이동 시간이 계속 늘었다.
  - 위치 멈춤: 위치(정확도 20m 이하)가 기준점에서 5m 안에 15초 머물면 속도·걸음과 관계없이 멈춤이고, 시작 시각은 기준점을 잡은 시각이다. 기준점의 중심은 처음 3점의 평균이고, 중심에서 5m를 벗어난 점이 오거나 위치가 2초 넘게 끊기면 그 점에서 다시 잡는다. 흔들면 안테나가 실제로 움직여 Doppler 속도가 1~3km/h로 나올 수 있지만 위치는 멀어지지 않는다(2026-11-17, T235). 달리다 멈추면 기준점이 달리던 마지막 1~2초에서 잡힐 수 있어 멈춤 시작이 그만큼 이를 수 있다.
  - 재개: 속도 ≥ 3km/h가 3초, 또는 멈춘 뒤 걸음 3초 연속 + 속도 ≥ 1.5km/h. 위치를 받고 있으면 멈춘 자리(기준점에 머문 점 전체의 평균)에서 5m를 넘게 벗어나야 하고, 재개 시각은 멈춘 자리 2.5m 안에 마지막으로 있던 시각보다 앞서지 않는다. 흔드는 동안 채워진 속도·걸음 조건으로 재개하거나 재개 시각을 앞당기지 않기 위해서다(2026-11-17, T235).
  - 위치 멈춤은 15초가 차야 확정되므로 그 사이 늘어난 이동 시간(최대 15초)은 되돌리지 않는다. 화면 타이머가 뒤로 가지 않게 하기 위해서다(019 FR-007). 멈춤 구간(`STOPPED_EXCLUDED`)은 기준점을 잡은 시각부터라 008·009가 그 시간과 거리를 뺀다.
  - 멈춤 → 타이머는 계속, `STOPPED_EXCLUDED` 구간 기록(FR-031).
  - 003 측정 → 멈춤 20초 이어지면 측정 종료.
  - 일시정지 30분 → "러닝을 끝낼까요?" 알림 한 번(FR-032).
  - 그 뒤 30분(일시정지 총 60분) 동안 재개·종료·알림 응답이 없으면 자동 종료한다. `endedAt`은 마지막 일시정지 시작 시각으로 두고 그 일시정지는 `pauses`에 넣지 않아 방치 시간이 경과 시간에 들어가지 않게 한다(FR-032, 2026-10-20 clarify). 화면이 꺼져 있어도 서비스 타이머로 판단한다.
  - **확인 필요(후속: 001)**: 001 `TrackingEndReason`에 방치 자동 종료에 맞는 값이 없다. 001에 `PAUSE_TIMEOUT` 추가를 요청하고, 001 개정 전까지는 `USER`로 남긴다. 006 내부 `FinishReason`은 `PAUSE_TIMEOUT`으로 구분한다.
- **Rationale**: 1.5km/h(0.42m/s)는 정지 상태 GPS 속도 잡음과 비슷한 크기라 속도만으로는 신호 대기를 놓칠 수 있다. 제자리에서 휴대폰을 흔들면 걸음과 속도가 모두 움직임처럼 보이지만 위치는 멀어지지 않으므로 위치 이동으로 가른다. 1.5km/h 이상으로 걸으면 15초에 6m 넘게 움직여 위치 멈춤에 걸리지 않으므로 걷기는 멈춤으로 보지 않는다는 003 요구도 지킨다. 같은 감지기를 008·009가 읽는 "멈춘 구간"의 원본으로 써서 기준을 하나로 둔다.
- **연결 시점**: `MotionDetector`와 엔진 연결(멈춤 플래그, `STOPPED_EXCLUDED` 구간, 멈춤 지속 시간을 `EngineTick`으로 정책에 전달)은 MVP인 US1에 둔다. FR-038 연속 구간과 003 20초 멈춤이 이 값에 기대기 때문이다. US5는 방치 알림만 더한다(자동 일시정지 켜짐 처리와 신호음은 2026-11-06 제거).
- **Alternatives considered**: Activity Recognition API(`STILL` 전환)는 지연이 수십 초라 5초 기준에 못 맞춘다. 가속도 직접 분석은 배터리와 주머니·팔 위치별 튜닝 비용이 크다.

신호음은 `ToneGenerator` 대신 메트로놈과 같은 `AudioTrack` 정적 버퍼(80ms 클릭)로 낸다. 음악 앱 소리를 낮추지 않는다.

## 8. 연속 이동과 완료 (FR-038·FR-039)

- **Decision**: `ContinuousMovingTracker`는 일시정지, `STOPPED_EXCLUDED`, `APP_GAP`(13절)에서 현재 연속 구간을 끝낸다. `maxContinuousMovingMs`는 시간 축(`DURATION`) 기록 유지·도전에서만 저장하고 다른 축·측정은 null이다. 목표 시간 이상이 되는 순간 `durationGoalAchieved=true`를 고정하고 이후 휴식으로 되돌리지 않는다. `CompletionEvaluator`는 시간 축은 `durationGoalAchieved`, 거리·기록 줄이기는 `distanceMeters ≥ 목표 거리`로 완료를 정한다. 측정은 003이 정한다.
- **Rationale**: spec 예시(10분·5분 휴식·10분 = 최대 10분)를 그대로 재현한다. `SIGNAL_LOST`는 사용자가 멈춘 게 아니므로 연속 구간을 끊지 않는다. `APP_GAP`은 일반 러닝에서 연속 구간을 끊는다. 첫 측정·재측정의 20초 이하 공백은 연속을 끊지 않고 이어 세지만 공백 시간 자체는 버틴 시간에 더하지 않는다(spec Edge Case).
- **Alternatives considered**: 누적 이동 시간으로 완료를 보는 방식은 FR-039가 명시적으로 막는다.

완료하면 `goalCompletedAt`을 남기고 "목표를 달성해서 러닝을 마칠게요" 안내 뒤 `GOAL`로 자동 종료한다(spec FR-025, 2026-11-11 S15P31E104-533. 이전 2026-10-20 clarify는 계속 기록). 종료는 새 경로를 만들지 않고 003 측정 자동 종료와 같은 `PolicyDecision.finish`를 쓴다. `StageRunPolicy`가 `GoalCompleted` 이벤트와 완료한 뒤의 tick(복구 포함)에 `FinishReason.GOAL`을 돌려준다. 009 FR-003의 판정 구간은 그대로 이 값에 맞춘다.

2026-11-17(S15P31E104-689)부터 이 자동 종료를 설정으로 끌 수 있다. 시작할 때 `GoalAutoFinishSettings`(기기 DataStore, 기본 켜짐) 값을 `StagePolicyInput(autoFinish)`로 넣고, `StageRunPolicy`가 정책 상태(`run_sessions.policyState`)에 저장해 복구에도 같은 값을 쓴다. 꺼짐이면 `finish`를 내지 않고, `RunRecovery`는 켜짐일 때만 완료한 세션을 `GOAL`로 닫는다. 정책 상태가 없거나 읽지 못하면 켜짐으로 본다. 목표 뒤 구간을 결과 계산에서 자르는 규칙은 core/domain `GoalCut`이 맡는다(S15P31E104-690).

## 9. 1km 구간과 GAP (FR-006)

- **Decision**: 1km 경계는 채택 점 사이를 선형 보간해 통과 시각을 구한다. 마지막 잔여 구간도 저장한다(001 `Split`). GAP는 Minetti(2002) 에너지 비용 다항식 `C(i)=155.4i⁵−30.4i⁴−43.3i³+46.3i²+19.5i+3.6`으로 경사 i의 등가 평지 속도를 `v·C(i)/C(0)`로 구한다. 경사는 수평 30m 이상 창에서 고도차로 계산하고 ±0.25로 자른다. 고도는 기압 센서가 있으면 기압 상대 고도(시작 GNSS 고도 기준), 없으면 GNSS 고도 5점 중앙값 평활값을 쓴다. 계산식은 006이 소유하는 `core/domain/tracking/gap/GapCalculator` 하나다.
  - 달리는 중: 최근 수평 30m 이상 창으로 `LiveGap`을 계산해 1Hz `RunSample.liveGap`에 담는다. 008 피로 판정 입력이고 실시간 게이지·음성에는 쓰지 않는다(5절).
  - 종료 때: 같은 식으로 1km `gapSplits` 잠정값을 저장한다.
  - 결과 확정 때: 009 `FinalizeRunResultUseCase`가 DEM 고도로 같은 `GapCalculator`를 한 번 불러 `gapSplits`를 덮어쓰고 `report.gapSource=DEM`을 남긴다. 실패하면 006 값을 그대로 두고 `DEVICE`다. 009·008은 GAP 식을 따로 두지 않는다.
- **Rationale**: Minetti 식은 러닝 GAP에서 가장 널리 쓰는 공개 모델이다. 휴대폰 GNSS 고도 오차가 10m 단위라 기압계가 있으면 상대 변화가 훨씬 안정적이다.
- **Alternatives considered**: Strava식 경험 모델은 공개 식이 없다. 수치표고모델(DEM)은 달리는 중에는 네트워크·외부 전송이 필요해 쓰지 않고, 끝난 뒤 009가 확정값을 낼 때만 쓴다.

## 10. 걸음 수·케이던스 (FR-012~014)

- **Decision**: `TYPE_STEP_COUNTER`를 `maxReportLatencyUs=0`으로 등록해 걸음 누적값을 받고, 5초마다 최근 10초 걸음 증가분으로 SPM을 계산해 `CadenceSample(source=PHONE)`으로 저장한다. 시작 시 카운터 값을 기준점으로 잡아 `stepCount`를 계산한다. 휴대폰+워치면 013 실시간 값만 `source=WATCH`로 저장하고 워치가 끊긴 구간은 휴대폰 값으로 메우지 않는다. 센서가 없거나 권한이 없으면 시작 때 "이번에는 케이던스를 기록할 수 없어요"를 한 번 알리고 `cadenceSamples=[]`, `stepCount=null`로 둔다.
- **케이던스 무효**: 이동 시간(일시정지·멈춤·신호 불량·워치 끊김 제외) 중 SPM < 120 또는 > 220인 시간이 30% 이상이면 `cadenceValid=false`(spec 초안). 범위 안 시간 비율·통과에는 쓰지 않는다.
- **Rationale**: 걸음 카운터는 하드웨어 저전력 센서다. 주머니·팔 위치 차이는 하드웨어 알고리즘이 흡수한다.
- **Alternatives considered**: `TYPE_STEP_DETECTOR`는 이벤트가 걸음마다 와서 wake가 많다. 가속도 원시값 분석은 배터리·튜닝 비용이 크다. 갤럭시 워치 고급 러닝 지표(접지 시간 등)는 spec의 확인 필요 항목으로 013이 확인한다. 그 전까지 006은 SPM만 쓴다.

## 11. 음성 안내 (FR-016~024)

- **Decision**: 기기에 설치된 삼성 TTS 한국어 음성1(`ko-KR-SMTl05`, 오프라인)을 우선 사용하고, 연결·초기화·음성 선택·발화 시작 전 실패 시 `TextToSpeech`의 휴대폰 기본 엔진(`Locale.KOREAN`)으로 전환한다(FR-042). 이미 시작한 문장을 다시 읽지 않고 다음 안내부터 기본 엔진을 사용한다. 발화마다 `AudioFocusRequest(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)`와 `AudioAttributes(USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, CONTENT_TYPE_SPEECH)`를 쓰고 완료·실패·취소 시 포커스를 놓는다. 큐는 우선순위 순서로 한 번에 하나만 재생한다.
  - 삼성의 프레임워크 자동 연결은 이 기기에서 `not allowed [-4]`로 거절됐지만, 내보낸 `SamsungTTSService`에 직접 연결하면 실제 앱 패키지에서 음성1을 오프라인 재생할 수 있었다. AOSP [ITextToSpeechService](https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/speech/tts/ITextToSpeechService.aidl)·[ITextToSpeechCallback](https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/speech/tts/ITextToSpeechCallback.aidl)의 Binder 계약을 `SamsungTtsVoiceOutput`에 격리한다. 루팅·시스템 설정 변경·모델 내장은 필요하지 않다.
  - 이 계약은 공개 SDK가 아니다. 삼성/Android 버전에 따라 서비스·음성 ID·거래 코드·접근 정책이 달라질 수 있으므로 연결 실패는 로그와 기본 엔진 전환으로 처리하며 모든 삼성 기기의 호환성을 보장하지 않는다. 검증 기준은 SM-F711N / Android 15 / One UI 7 / 삼성 TTS 3.5.02.16이다.
  - 초기화 대기는 5초, 콜백 대기는 30초로 제한한다(초안 값, 느린 기기·긴 문장으로 추가 조정 필요). 원격 Binder 호출 자체의 실행 시간은 이 제한으로 강제 중단되지 않는다. `stop`·서비스 종료 시 대기 중 발화를 완료하고 연결·콜백을 해제한다. `streamType`으로 안내 오디오 속성을 덮어쓰지 않는다.
  - 우선순위: 안전·종료(측정 자동 종료, 위치 잃음) > 008 상태 안내 > 006 페이스·구간·목표 안내 > 맞바람·배터리
  - 밀린 요청은 종류별로 다르게 처리한다(FR-020, 2026-10-20 clarify). 버린 요청은 로그에 남기지 않는다.
    - 페이스 상태 안내(`pace.*`): 7초 넘게 기다렸거나 재생 직전 다시 확인한 페이스 상태가 요청 때와 다르면 버린다(`EXPIRED`, `STALE`).
    - 1km 구간 안내(`split.km`): 버리지 않는다. 재생 직전에 남은 시간(또는 거리)으로 문장을 다시 만든다.
    - 008 안내(`fatigue.*`, `metronome.cadence_drop`): 006의 7초·재확인 기준으로 버리지 않는다. 요청한 쪽이 보낸 `expiresAfterMs`만 따른다(008은 신호 판정 뒤 10초, 008 FR-018).
    - 그 밖의 안내(안전·종료, 목표 달성, 맞바람, 배터리, 케이던스): 10초.
  - `AudioManager.mode`가 `MODE_IN_CALL`·`MODE_IN_COMMUNICATION`이거나 포커스 요청이 실패하면 건너뛴다(FR-023). 통화가 끝나면 다음 요청부터 자연스럽게 재생된다. `READ_PHONE_STATE`는 요청하지 않는다.
  - 출력 장치는 `AudioManager.getDevices(GET_DEVICES_OUTPUTS)`로 유선·BT A2DP·BLE·USB 헤드셋 여부를 본다. 없으면 스피커로 재생한다(spec 초안). 달리는 중 이어폰이 끊겨도(`ACTION_AUDIO_BECOMING_NOISY`, BT 연결 해제) 안내를 멈추지 않고 다음 발화부터 휴대폰 스피커로 이어서 재생한다. 다시 연결되면 시스템 경로를 따라 이어폰으로 돌아간다(FR-022, 2026-10-20 clarify). 재생 중인 문장은 끊지 않는다.
  - 실제로 재생을 시작한 발화만 `VoiceLog`에 남긴다(FR-024).
- **Rationale**: 시스템 TTS면 숫자가 들어간 구간 안내를 녹음 없이 만들 수 있다. `MAY_DUCK`은 음악을 멈추지 않고 줄였다가 되돌린다(FR-021).
- **Alternatives considered**: 미리 녹음한 음원은 음질이 일정하지만 페이스·남은 시간 숫자 조합이 많아 제외했다. 고정 문구만 녹음으로 바꾸는 건 디자인 확정 뒤 검토한다. 클라우드 TTS는 오프라인 요구(001 FR-019)와 맞지 않는다.

한국어 음성이 없으면 화면에 한 번 알리고 기록은 계속한다. 음성 안내 켜기·끄기(FR-022)는 001 프로필에 필드가 없어 기기 DataStore `voiceGuidanceEnabled`(기본 true)에 둔다. 다른 기기로 복원되지 않는다.

### 삼성 우선 출력 검증 (2026-11-11, S15P31E104-514)

MR !509 리뷰 보완(T219): 동기 AIDL 계약의 응답 형식을 유지하기 위해 임의로 oneway로 바꾸지 않는다. 발화·stop·콜백 해제 요청을 IO의 FIFO 채널에서 처리한다. stop·shutdown은 세대 번호 증가와 대기 중 발화 완료만 즉시 처리하고 원격 응답을 기다리지 않는다. shutdown의 binding 해제는 원격 요청 완료와 별개로 IO에서 처리한다. 원격 Binder 자체가 멈추면 해당 IO 작업은 남을 수 있지만 호출 스레드·음성 큐는 기다리지 않는다. bind가 false를 반환하거나 SecurityException을 던진 경우도 한 번 해제한다([Context 계약](https://developer.android.com/reference/android/content/Context#bindService(android.content.Intent,%20android.content.ServiceConnection,%20int))). `SamsungTtsVoiceOutputTest` 8개로 멈춘 speak/stop과 로컬 중단·종료, false/예외 시 해제, 시작·성공·중단·오류 콜백의 Parcel 매핑을 확인했다.

MR !509 리뷰 보완(T220): `unavailable`은 두 엔진 모두 한국어 초기화에 실패했을 때 표시한다. 삼성에서 이미 시작한 문장의 오류는 중복 재생 없이 반환하되 이 준비 상태를 변경하지 않는다. 실제 `TtsVoiceOutput`과 fake 삼성 Binder·기본 TTS shadow를 조합한 회귀 테스트 3개로 기본 한국어 엔진이 정상일 때 삼성 발화 실패, 두 엔진 모두 초기화 실패, 기본 엔진 실패 시 삼성 재생을 확인했다. 첫 시나리오는 수정 전에 실패하고 수정 후 통과했다. 리뷰 수정 후 관련 테스트 총 36개·tracking Android lint·serverDebug APK 빌드 통과. 이 리뷰 수정 APK는 실기기에 재설치하지 않았으며, 아래 실기기 결과는 T217·T218 당시 빌드의 결과다.

설치된 `com.learnrun`의 `TtsVoiceOutput`을 별도 instrumentation에서 호출했다. 실패 전환은 테스트용 Context에서 삼성 서비스의 bind만 false로 반환해 확인했다. APK에 진단 화면이나 테스트 설정은 추가하지 않았다.

| 조건 | 결과 |
| --- | --- |
| 기기 기본 엔진이 Supertonic인 상태에서 삼성 우선 재생 | `ko-KR-SMTl05` 준비, `DONE`, 시작 콜백 1회 |
| Wi-Fi·모바일 데이터 없이 삼성 음성1 재생 | `DONE`, 시작 콜백 1회 |
| 삼성 bind 거부 + 기본 엔진 Google + 오프라인 | Google 경로로 전환, `DONE`, 시작 콜백 1회 |
| 삼성 재생 시작 뒤 stop | `INTERRUPTED`, 시작 콜백 1회 |
| 삼성 bind 거부 + 기본 엔진 Supertonic + 오프라인 | 기본 엔진 요청·시작 콜백까지 확인. 삼성 FreecessController가 외부 엔진을 `Frozen`으로 바꾸고 완료 콜백이 오지 않아 30초 뒤 `TTS_UNAVAILABLE`. 성공으로 간주하지 않는다. |

- `FallbackVoiceOutputTest` 7개, 기존 `VoiceGuidanceQueueTest` 10개·`MetronomePlayerTest` 8개 통과. 삼성에서 시작한 문장의 오류·중단·코루틴 취소는 기본 엔진으로 중복 재생하지 않는다.
- tracking의 ktlint·Android lint 통과(기존 코드 경고 2건). `serverDebug` APK 업데이트 설치 후 DB 26→27 마이그레이션과 61개 테이블의 기존 기본 키 보존 확인. DB 27은 최신 dev에 포함된 018 변경이며 이 TTS 작업에는 스키마·API·의존성·음성 모델 추가가 없다.
- 테스트 뒤 기본 엔진 Supertonic, Wi-Fi 켜짐·모바일 데이터 꺼짐으로 복원했다. 기본 엔진 전환은 외부 엔진의 절전 정책·설치된 한국어 음성·엔진 자체의 정상 동작까지 보장하지 않는다. 삼성 미설치 단말·다른 삼성/Android 버전·장시간 러닝·실제 음악/통화/이어폰 전환은 추가 기기 QA 대상이다.

## 12. 메트로놈 (FR-026~028)

- **Decision**: `AudioTrack`(`MODE_STREAM`, 48kHz mono PCM16, `PERFORMANCE_MODE_LOW_LATENCY`)에 전용 스레드가 클릭 샘플과 무음을 프레임 단위로 써 넣는다. 다음 비트 위치를 프레임 수로 계산하므로 누적 드리프트가 없다. `AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_SONIFICATION)`로 재생하고 메트로놈 자체는 오디오 포커스를 요청하지 않는다(음악과 같이 들림). 음성 코칭의 `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`와 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` 처리는 유지한다. TTS `onStart`~`onDone` 동안 메트로놈 gain을 0.3으로 낮췄다가 1.0으로 복원한다.
- **2026-11-03 변경(S15P31E104-413)**: 시스템 효과음 경로는 휴대폰의 시스템 효과음 음소거에 따라 비트가 들리지 않을 수 있다. 팀 합의에 따라 코칭과 메트로놈 모두 미디어 음량을 따르게 하고, 앱 내부 gain으로 상대 음량을 조절한다. 미디어 음량을 임의로 올리거나 시스템 음소거를 해제하지 않는다. 자동 테스트는 출력 속성과 gain 전이를 확인하며, 실제 스피커·이어폰 출력과 외부 음악·통화 중 동작은 별도 실기기 QA에서 확인한다.
- **목표 케이던스**: 첫 측정 기록과 최근 5회 기록 중 이번 러닝과 케이던스 출처가 같고 `cadenceValid=true`인 기록의 기록별 SPM 중앙값을 모아 다시 중앙값을 낸다. 없으면 170SPM. 결과는 120~220으로 자른다(spec 초안 값).
- **008 요청**: 메트로놈이 꺼져 있으면 켠다. 이번 러닝에서 사용자가 직접 껐으면 켜지 않고 008 문구만 재생한다(spec 초안).
- **Rationale**: 메트로놈은 입력 지연이 아니라 템포 안정성이 중요하다. `AudioTrack` 스트리밍은 Kotlin만으로 샘플 정확도를 얻는다.
- **Alternatives considered**: `SoundPool` + `Handler` 예약은 스케줄 지연이 10~50ms씩 쌓인다. Oboe(C++)는 정확하지만 NDK 빌드가 추가되고 이 용도에 비해 과하다.

## 13. 중간 저장과 이어 달리기 (FR-005·FR-037, SC-007)

- **Decision**: `RunCheckpointWriter`가 10초마다 지난 저장 뒤 추가된 경로 점·케이던스·심박·일시정지·구간·음성 로그와 `run_sessions` 상태(누적 시간, 연속 구간, 페이스 코치 상태, 메트로놈)를 한 Room 트랜잭션으로 쓴다. 일시정지·종료·구간 전환 같은 사건 때도 즉시 저장한다. runId는 시작 때 001 `RunRepository.start`가 발급한 값을 계속 쓴다.
- **복구**: 앱 실행 시 `run_sessions`에 `RUNNING`/`PAUSED`인데 서비스가 없으면 복구 화면을 띄운다.
  - 공백 = 지금 − 마지막 저장(같은 boot면 elapsedRealtime, 아니면 wall clock)
  - 위치 권한이 없으면 묻지 않고 마지막 저장 지점에서 종료, `trackingEndReason=PERMISSION_REVOKED`. 권한 회수는 OS가 프로세스를 죽이므로 이 경로로 감지된다.
  - 측정(003): 공백 ≤ 20초이면 "이어서 달릴까요?" → 이어 가면 공백은 `APP_GAP` 구간으로 남기고 이동 시간·거리에 넣지 않는다. 연속 구간은 끊지 않고 이어 세지만 공백 시간은 버틴 시간에 더하지 않는다. 20초 초과면 묻지 않고 마지막 저장 지점에서 끝내고 `trackingEndReason=APP_EXIT`, 유효성은 003 FR-009로 판정한다.
  - 일반: 공백 길이와 관계없이 묻는다. 이어 가면 공백은 `APP_GAP` 구간으로 남기고 이동 시간·연속 구간에서 뺀다(연속 구간은 새로 센다). 이어 가지 않으면 마지막 저장 지점에서 종료, `APP_EXIT`.
  - 24시간 안에 답이 없으면 다음 실행 때 묻지 않고 `APP_EXIT`로 닫는다.
  - `FINISHING`으로 남은 행(종료 저장 실패, FR-004)은 묻지 않고 종료 확정을 다시 한다. 서비스가 살아 있는 동안에는 엔진이 백오프로 재시도한다. outbox mutation id는 runId·revision으로 정해 재시도해도 1건이다.
- **Rationale**: 10초마다 추가분만 쓰면 1시간 360회, 회당 수십 행이라 Room 부담이 작다. 종료 때 한 번만 outbox에 tracking 전체를 올려 달리는 중 네트워크를 쓰지 않는다.
- **Alternatives considered**: 매 점 즉시 저장은 쓰기 횟수가 10배다. 30초 간격은 SC-007(10초)을 못 지킨다. 진행 중 tracking을 주기적으로 서버에 올리는 방식은 배터리와 데이터를 쓰고 다중 기기 복원 요구도 없다.

시작 버튼 처리 순서는 `StageRepository.prepareStart` → `RunStartWriter`(`RunRepository.start`의 runId·시작 조건·outbox와 `RunPolicy.initialRecord`가 돌려준 보충값을 `core/data` 안 한 트랜잭션으로) → FGS 시작이다. 시작 버튼을 `RunSessionController.start`에 잇는 일은 005가 한다. FGS 시작이 예외로 실패하면 같은 run을 `trackingEndReason=START_FAILED`, 거리 0으로 닫는다. 011·012는 이 사유의 run을 목록·연속 기록에서 뺀다([run-record-output.md](contracts/run-record-output.md)).

## 14. 권한 회수·위치 꺼짐·배터리 (FR-008·FR-009)

- **Decision**: 위치 서비스 꺼짐은 `LocationAvailability.isLocationAvailable=false` + `LocationManager.isLocationEnabled=false`로 확인하고 기록을 멈춘 뒤 "위치를 확인할 수 없어 기록을 멈췄어요"를 말하고 저장한다(`LOCATION_OFF`). 배터리는 `ACTION_BATTERY_CHANGED`를 받아 15% 미만 첫 진입 때 한 번 알린다(spec 초안).
- **Rationale**: 위치 서비스 꺼짐은 프로세스가 살아 있으므로 바로 안내할 수 있다. 권한 회수는 프로세스가 죽어 13절 복구에서 처리한다.

## 15. 맞바람 (FR-033~036)

- **Decision**: 채택 점을 100m 단위로 묶어(마지막 50m 이상 잔여도 포함) 시작점→끝점 방위각을 진행 방향으로 쓴다. 해당 시각에 가장 가까운 이전 시간대 `WeatherHour`의 풍향(바람이 불어오는 방향, 기상 관례)과 비교해 맞바람 성분 `ws·cos(windFrom − heading)`이 5m/s 이상이면 `HEADWIND` 구간으로 기록하고 "지금은 맞바람이 불어요"를 말한다(2026-11-16 개정: 구간 기록은 없애고 안내만 한다, FR-035). 같은 안내는 3분 안에 반복하지 않는다. 날씨가 비어 있으면 계산하지 않는다.
- **Rationale**: spec 예시(서풍 6m/s, 서쪽 100m 진행 → 안내)와 그대로 맞는다. 5m/s는 005 바람 안내와 같은 값이다.
- **Alternatives considered**: 50m 단위는 GPS 방향 잡음이 커서 지그재그 경로에서 오탐이 많다. 바람 판정 보정(RP-08)은 범위 밖이다.

## 16. 상태 공유 방식

- **Decision**: `ActiveRunSessionHolder`(@Singleton)가 `StateFlow<RunSessionSnapshot>`, `SharedFlow<RunEvent>`, 1Hz `SharedFlow<RunSample>`을 갖고, 서비스의 `RunEngine`이 1초마다 갱신한다. 화면·008·013은 이 창구만 구독한다. 008은 `samples`를 받아 자기 쪽 어댑터에서 5초로 묶는다. 명령은 `RunSessionController`(suspend)로 받는다. 반대 방향으로 008은 `SharedFlow<FatigueSignal>`을 공개하고 엔진이 구독해 `RunPolicy.onExternalSignal`로 넘긴다.
- **Rationale**: 같은 프로세스 안에서 Flow를 바로 쓰면 바인딩 수명 관리가 필요 없다. 008은 `core/domain` 인터페이스만 보므로 fake로 단위 테스트할 수 있다.
- **Alternatives considered**: bound service + Messenger는 같은 프로세스에선 이점이 없다. Room을 1초마다 관찰하는 방식은 쓰기 부하가 크다.

## 17. 남은 초안 값

| spec 항목 | 임시 기본값 | 다시 볼 때 |
| --- | --- | --- |
| 종료 길게 누르기(FR-003) | 1.5초 누르기, 진행 링 표시 | 디자인에서 두 번 확인 방식과 비교 |
| 진행 중 알림 내용(FR-001) | 거리·경과 시간, 일시정지/재개 action, 종료 action은 러닝 화면 열기 | 디자인 확정 |
| 중간 저장 간격 | 10초 | SC-007 실측 |
| 케이던스 무효 | 이동 시간 30% 이상이 120 미만·220 초과 | SC-005 실측 |
| 메트로놈 | 최근 5회 중앙값, 기본 170SPM, 같은 출처만 | 사용자 테스트 |
| 008 요청 시 사용자가 끈 메트로놈 | 켜지 않고 문구만 | 사용자 테스트 |
| 멈춤(판정 제외) | 1.5km/h 5초 멈춤, 3km/h 3초 재개, 위치 5m 안 15초 멈춤·5m 벗어나야 재개(`tracking-5`) | SC-004 현장 테스트, T189 |
| 맞바람 | 100m 구간, 5m/s, 3분 | 사용자 테스트 |
| 배터리·일시정지 방치 | 15%, 알림 30분·자동 종료 60분 | — |
| 밀린 페이스 상태 안내 | 7초 넘게 밀리거나 상태가 바뀌면 버림 | SC-003 실측 |
| 이어폰 없을 때·달리는 중 끊겼을 때 | 스피커 재생(끊기면 바로 전환) | 사용자 테스트 |
| 목표 달성 뒤 계속 러닝 | 페이스 상태·구간 안내 멈춤, 판정은 `goalCompletedAt`까지(009가 자름) | spec FR-025 확정, 009 FR-003 반영 필요 |
| 배터리 최적화 직접 제외 요청 | 쓰지 않음, 001 안내만 | 001 확인 필요 항목 |
| 워치 진동 안내 | 휴대폰+워치에서 휴대폰의 페이스 안내 때 워치가 함께 진동(2026-11-16 워치만 폐기로 옮김) | 013 FR-037 |
| 갤럭시 고급 러닝 지표 | 쓰지 않음 | 013 확인 뒤 spec 개정 |
