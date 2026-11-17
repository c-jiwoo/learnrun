# 006 검증 시나리오

구현 뒤 아래 순서로 확인한다. 자동 테스트 → 에뮬레이터 → 실기기 현장 테스트 순이다. 표의 "근거"는 spec의 User Story 인수 시나리오(US1-1 = US1 시나리오 1)와 SC 번호다.

## 준비

- debug 빌드(`fakeDebug`, 001)로 서버 없이 진행한다. 샘플 목표는 `core/fixtures`의 `MAINTENANCE`(25분 이어 달리기, 목표 페이스 7:00~7:30), 거리 축 5km, `FIRST_VALID` 측정 시나리오를 쓴다. 005 시작 화면 없이 debug 메뉴 "샘플 목표로 시작"에서 바로 시작한다.
- 재생 스트림(`TrackReplaySource`): `TRACK_400M_5LAPS`, `TUNNEL_60S`, `SIGNAL_WAIT_30S`, `WEST_WIND_6MPS`, `SPRINT_THEN_EASY`, `SWAY_1MIN`, `CADENCE_LOW_40PCT`.
- 실기기: Galaxy S 시리즈 1대(One UI, 배터리 최적화 제외 완료), Pixel 1대. 블루투스 이어폰, 음악 앱.

### 안내 문구 변경의 머지 전 확인 (S15P31E104-518)

길이 경고가 있는 `assessment.start`, `fatigue.cadence`, `fatigue.overload`, `fatigue.walk`,
`tracking.location_lost`, `pace.first_km_overload`, `pace.back_in_range`, `split.km`은 실기기 청취와 재생 시간 확인을 마친 뒤 머지한다.
삼성 오프라인 한국어 음성1과 기본 TTS 전환 경로에서 각각 발음·기기·엔진·재생 시간을 기록하고, 한 발화 3초 기준을 확인한다.
`split.km`은 페이스 유무와 남은 시간·거리의 실제 숫자를 채워 확인한다. 기준을 넘으면 문구를 줄인 뒤 다시 측정한다.
자동 테스트의 길이 경고는 실측 통과를 의미하지 않으며, 실측 전에는 Draft를 유지한다.

## 1. 자동 테스트 (JUnit5, fake clock)

| 시나리오 | 기대 결과 | 근거 |
| --- | --- | --- |
| `TRACK_400M_5LAPS` 재생 | 거리 2,000m ±3%, 1km split 2개 | SC-002, US1 |
| 시각을 +9시간 바꾼 뒤 재생 계속 | 경과 시간·점 순서 변화 없음 | FR-011 |
| `TUNNEL_60S` | `SIGNAL_LOST` 구간 1개, 그 사이 거리 0, 경로 끊김 | FR-007 |
| `SIGNAL_WAIT_30S` | 경과 시간 계속, 움직인 시간은 멈춤 동안 늘지 않음, `Pause` 0개, `STOPPED_EXCLUDED` 1개(2026-11-06 자동 일시정지 제거) | US5-3, FR-031 |
| `HILL_5PCT_1KM` | 매초 `liveGap` 값, 종료 `gapSplits`와 같은 식 | FR-006 |
| 종료 저장 실패 주입 | `run_sessions` FINISHING 유지, 재시도 뒤 outbox tracking 1건 | FR-004 |
| `LONG_RUN_6H` 재생 | 힙 상한 안, 중간 저장 p95 50ms 유지 | plan 성능 목표 |
| 걷기 4km/h 2분 | 일시정지 0회 | 003 FR-006 |
| (2026-11-12 개정 전 기준. 지금은 늘리기가 이동 시간을 이어 세고 버티기는 30초 넘게 쉬면 자동 종료, FR-038·FR-044) 20분 목표, 10분 이동·5분 휴식·10분 이동 | `maxContinuousMovingMs`=10분, `durationGoalAchieved=false`, `completed=false` | FR-038 |
| (2026-11-11 개정 전 기준. 지금은 목표를 채우면 `GOAL`로 자동 종료, FR-025) 25분 연속 → 휴식 | 달성 뒤 0·달성 표시 유지, `completed=true` 유지 | FR-002, FR-038 |
| 5km 거리 축, 5.01km 종료 | `completed=true`, 남은 거리 표시 | US1-3, FR-039 |
| `CADENCE_LOW_40PCT` | `cadenceValid=false`, 범위 안 비율·통과 계산 입력은 그대로 | US2-2, FR-013 |
| 휴대폰+워치, 워치 3분 끊김 | 그 구간 케이던스 빈 칸, 무효 계산에서 제외, 출처 WATCH만 | US2-4·5 |
| `SPRINT_THEN_EASY` 첫 1km | `pace.first_km` 1회, 008 `fatigue.overload` fake 요청 시 `pace.first_km_overload` | US3-1, FR-019 |
| 빠름 10초 → 범위 안 10초 | `pace.fast` → `pace.in_range`, 각각 판정 확정 후 5초 안 | US3-3·5, SC-003 |
| 느림 30초 유지 | 게이지 "느림", 음성 요청 0건 | US3-8, FR-018 |
| 008 안내 재생 중 `pace.fast` 확정, 8초 뒤 안내 끝 | `pace.fast`는 `Skipped(EXPIRED)`. 같은 상황에서 4초 뒤 범위 안으로 돌아오면 `Skipped(STALE)` | FR-020 |
| 1km 구간 안내가 008 안내 뒤로 밀림 | 재생 직전 남은 시간으로 다시 만든 문장 재생 | FR-020 |
| 25분 목표 달성 뒤 10분 더 달림 | `goal.completed` 1회 뒤 `pace.*`·`split.km` 요청 0건, `goalCompletedAt`=25분 지점 | FR-025 |
| 빠름 상태 90초 유지 | `pace.fast` 2회, 간격 60초 이상 | US3-6, FR-020 |
| `SWAY_1MIN` | `pace.sway` 1회, 문구 "일정한 속도로 달리세요" | US3-4 |
| 008·006 요청을 같은 tick에 주입 | 재생 순서 008 → 페이스 | Edge Case |
| `WEST_WIND_6MPS` 서쪽 100m / 동쪽 | 안내 1회 / 안내 없음. `HEADWIND` 구간은 저장하지 않음(2026-11-16 변경, FR-035) | US6-1·2 |
| 맞바람 4분 지속 | 안내 1회(3분 안 반복 없음), 3분 뒤 다시 1회 | US6-3 |
| 날씨 빈 기록 | 맞바람 계산 안 함 | US6-4 |
| 메트로놈 목표: 최근 5회 PHONE 기록 / 기록 없음 / 출처 다른 기록만 | 중앙값 / 170 / 170 | US4-1·2, FR-026 |
| 008 케이던스 하락: 꺼짐 / 사용자가 끔 | `TurnedOn` / `SuggestedOnly` | US4-4 |
| 모든 문구 `CoachPhraseRuleChecker` | 위반 0, 발화 수 = `voiceLogs` 수 | SC-008, FR-024 |

## 2. 에뮬레이터·instrumentation

에뮬레이터(API 28, 34, 37 이미지)의 Extended controls → Location → GPX 재생 또는 `FusedLocationProviderClient.setMockMode(true)` + `setMockLocation`으로 위 스트림을 넣는다. 걸음 센서는 fake `StepCounterSource`를 Hilt로 바꾼다.

1. 시작 → `adb shell input keyevent KEYCODE_POWER`로 화면 끔 → 10분 재생 → 화면 켬. 진행 중 알림이 계속 있고 거리·경과 시간이 끊김 없이 이어진다(US1-1).
2. 알림의 일시정지·재개 action → 시간·거리가 멈췄다 이어지고 `Pause(MANUAL)`(US1-4). 알림의 "종료" action → 바로 끝나지 않고 달리기 화면이 열림(FR-001).
3. 종료 버튼 짧게 누름 → 종료 안 됨, 1.5초 누름 → 009 결과 화면, Room `runs.endedAt` 채워짐, outbox에 tracking 1건(US1-5, FR-004).
4. 달리는 중 `adb shell am force-stop com.learnrun`으로 강제 종료한 뒤 앱 실행 → "이어서 달릴까요?" → 이어 가기. 잃은 기록 10초 이내, 같은 runId, `APP_GAP` 1개(US1-6, SC-007, FR-037).
5. 측정 모드에서 4번을 공백 15초로 → 이어서 측정, 공백 35초로 → 묻지 않고 종료, `trackingEndReason=APP_EXIT`, 이동 3분·300m 이상이면 003 유효(FR-005).
6. 달리는 중 설정에서 위치 권한 회수 → 앱 재실행 시 묻지 않고 종료, `PERMISSION_REVOKED`. 빠른 설정에서 위치 끔 → "위치를 확인할 수 없어 기록을 멈췄어요", `LOCATION_OFF`(FR-008).
7. 동작·피트니스 권한 거절 후 시작 → "이번에는 케이던스를 기록할 수 없어요" 1회, `cadenceSamples=[]`, 기록 정상(US2-3).
8. `adb shell dumpsys deviceidle force-idle` 상태로 10분 → 위치 점 간격 1초 유지.
9. `adb shell dumpsys battery set level 14` → 배터리 안내 1회(FR-009). 직접 일시정지 30분 유지(fake clock) → 종료 묻는 알림(US5-4). 30분 더 두면 자동 종료, `endedAt`=일시정지 시작 시각(US5-5).
10. 측정 모드, 안전 상한을 debug 값 1분으로 → 음성 안내 뒤 확인 없이 종료(US1-7, FR-025).

## 3. 실기기 현장 테스트

| 테스트 | 절차 | 통과 기준 | 근거 |
| --- | --- | --- | --- |
| 트랙 거리 | 400m 트랙 5바퀴, 화면 끔, 주머니 | 2,000m ±3%, 1km split 2개 저장 | SC-002, US1 독립 테스트 |
| 화면 끔 60분 | 배터리 100%·최적화 제외 상태로 60분 러닝, 화면 한 번도 켜지 않음, 이어폰 음악 재생 | 위치 점 최대 간격 10초 이하(신호 불량 구간 제외), 기록 끊김 0, 배터리 소모 15% 이하 | SC-001, SC-006 |
| GPS 끊김 | 지하보도·터널 100m 이상 통과 | `SIGNAL_LOST` 구간, 거리 튐 없음, 지도 경로 끊김 | FR-007 |
| 신호 대기 | 도심 5km, 신호 대기 포함 / 신호 없는 5km | 대기마다 `STOPPED_EXCLUDED` 구간 / 잘못 기록된 멈춤 1회 이하(2026-11-06 자동 일시정지 제거로 바꿈) | SC-004 |
| 케이던스 | 동작 권한 허용 20회 러닝 | 19회 이상(95%) `cadenceValid=true` | SC-005 |
| 음악 낮추기 | 음악 앱 재생 중 안내 | 안내 동안 음악 작아졌다 돌아옴, 메트로놈도 작아짐 | US3-7, US4-3, FR-021 |
| 전화 | 달리는 중 전화 받기 | 통화 중 안내 없음(`Skipped(IN_CALL)`), 기록 계속, 통화 뒤 안내 재개 | FR-023 |
| 이어폰 없음 | 이어폰 빼고 러닝 | 스피커로 안내 | FR-022 |
| 이어폰 끊김 | BT 이어폰으로 안내를 듣다 달리는 중 이어폰 전원 끄기 → 다시 켜기 | 다음 안내부터 스피커로, 다시 연결되면 이어폰으로 | FR-022 |
| 메트로놈 | 170SPM 10분 재생 녹음 | 비트 간격 352.9ms ±5ms, 누적 드리프트 없음 | US4 |
| 음성 효과 | 사용자 테스트: 같은 사람이 음성 켬/끔으로 각각 러닝 | 켬의 범위 안 시간 비율이 더 높음 | SC-009 |

배터리는 시작 전 `adb shell dumpsys batterystats --reset`, 끝난 뒤 `dumpsys batterystats`와 BatteryManager 잔량 차이로 기록한다. 기준을 넘으면 research 2절의 정지 중 저전력 전환을 켠 빌드로 다시 잰다.
