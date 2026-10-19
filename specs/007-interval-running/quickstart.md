# 007 검증 시나리오

자동 테스트 → 에뮬레이터 → 실기기 순으로 확인한다. "근거"의 US2-5는 User Story 2 인수 시나리오 5다.

## 준비

- debug 빌드(`fakeDebug`, 001). 001 fixture `INTERVAL`·`FATIGUE` 시나리오와 `IntervalSamples`를 쓴다.
- 샘플 사용자: (A) 경험 `CURRENT`, 스테이지 목표 7:00~7:30, 휴대폰만 (B) 경험 `NEW` (C) A와 같고 휴대폰+워치, 나이 30(최대 심박 190).
- 004 배치 없이 기록 유지 자리에서 인터벌을 고르는 경로로 시작한다(spec US1 독립 테스트).
- 006 fake 엔진(`FakeRunEngine`)은 1초 tick과 `wakeAtMovingMs` 예약 tick을 fake clock으로 준다.

## 1. 구성 (JUnit5 + Compose UI test)

| 시나리오 | 기대 결과 | 근거 |
| --- | --- | --- |
| 사용자 A, 005에서 종류 인터벌 선택 | 구역 펼침: 워밍업 5분, 빠르게 1분 + 천천히 2분 × 6, 쿨다운 3분, 빠른 목표 6:30~7:00, 회복 "천천히 또는 걷기" | US1-1·3, FR-002·004 |
| 사용자 B | "달리기 1분 + 걷기 2분 × 6" | US1-2, FR-003 |
| 사용자 C | 빠른 구간 152~171bpm(Z4), 회복 114~133bpm(Z2) | US1-4, FR-005 |
| 기록 도전 기본 회차 → 기록 유지 → 인터벌 → 기록 도전 | 인터벌 선택 가능 → 다시 기록 도전이면 구역 접힘·plan 버림(`build`는 `NOT_INTERVAL`), 일반 도전 목표 표시 | US1-6, FR-007 |
| 인터벌 예정 회차에서 기록 도전 선택 | 구성 미적용, 다음 단계 기본 목표, 시작 시 `kind=CHALLENGE` | US1-7 |
| 달리기 방식 워치만 입력 | `WATCH_ONLY_NOT_ALLOWED` | Edge Case |
| 시작 버튼 | `initialRecord`가 준 `intervals` 14개(실제 값 null)와 `intervalSummary` 구성 정보가 run 생성과 같은 트랜잭션에 저장, 첫 구간 워밍업 | US1-5, FR-006 |

## 2. 실행 (fake 엔진)

| 시나리오 | 기대 결과 | 근거 |
| --- | --- | --- |
| 워밍업 4:50 | `interval.pre_fast` "10초 뒤 빠르게 달려요" | US2-1, FR-008 |
| 5:00 | `interval.fast` "빠르게, 1분", `IntervalView` 빠른 구간·남은 1:00·1/6 | US2-2, FR-009 |
| 6:00 | `interval.recovery` 한 문장, 회복 구간 | US2-3 |
| 회복 구간에서 4km/h 걷기 | 일시정지 없음, 006 페이스 안내 요청 0건 | US2-4, SC-004, Edge Case |
| 빠른 구간 30초 느림 + 30초 범위 안 | 그 구간 `inRangeTimeRatio=0.5` | US2-5, FR-014 |
| 빠른 구간 20초 시점 수동 일시정지 40초 후 재개 | 남은 0:40부터 이어짐, 그 구간 `excluded=PAUSED` | US2-7, FR-011·018 |
| 같은 tick에 전환·008·페이스 요청 | 재생 순서 전환 → 008 → 페이스, 재생 중 페이스 안내는 끊김 | FR-013 |
| 워밍업·쿨다운 | 페이스 안내 요청 0건, 판정 null | FR-010·014 |
| 쿨다운 끝 | `interval.done` 1회, 이후 시간은 구간 밖, "목표를 채웠어요" 없음 | research 8절 |
| 끝난 빠른 구간 4개 중 2개에 `SIGNAL_LOST` | `judgeable=false`, `passed=null`, `completed` 유지 | FR-018, Edge Case |
| 자동 일시정지 꺼짐, 빠른 구간 중 멈춤 | 그 구간 `excludedReason=STOPPED_EXCLUDED` | FR-018 |
| 회복 3번째 구간 중 종료(끝난 구간 5/12) | `completed=false`, 진행 중 구간 `UNFINISHED`, 이후 구간 null | FR-012 |
| 끝난 구간 6/12에서 종료 | `completed=true` | FR-012 |
| 빠른 평균 0.70 / 0.69 | `passed=true` / `false` | FR-016 |
| 회복 평균 0.0, 빠른 평균 0.8 | `passed=true`, 회복 평균은 참고 표시 | FR-015 |
| 케이던스 무효 기록 | 달성률·통과 변화 없음 | Edge Case |
| 앱 강제 종료 후 이어 가기 | 같은 구간·남은 시간에서 재개(policyState), 공백 구간은 `APP_GAP` 제외 | 006 FR-005 |

## 3. 피로 조정 (008 fake 신호)

| 시나리오 | 기대 결과 | 근거 |
| --- | --- | --- |
| 빠른 구간 2 중 FATIGUE | 구간 2 목표 유지, 구간 3부터 6:50~7:20, `interval.adjust_easier`, `adjusted=true`, `originalTargetPace` 저장 | US4-1, FR-024 |
| 빠른 구간 중 OVERLOAD | 1초 안 구간 `CUT`, 회복 2분 시작, `interval.switch_recovery` | US4-2, FR-025, SC-005 |
| 조정 2회 뒤 세 번째 FATIGUE | 조정 없음, `interval.suggest_finish`, 종료 제안 카드, 계속 누르면 기록 이어짐 | US4-3, FR-026 |
| 조정 2회 뒤 OVERLOAD | 회복 전환 + 종료 제안 | FR-025·026 |
| 같은 신호 id 2번 | 한 번만 반영 | research 9절 |
| 결과 | 조정 구간은 조정 목표로 판정, `intervalSummary.adjustments`에 시각·사유·전후 목표 | US4-4, FR-027 |
| 모든 007 문구 `CoachPhraseRuleChecker` | 위반 0, 원인·질환 언급 없음 | FR-028 |

## 4. 결과 섹션 (Compose UI test)

| 시나리오 | 기대 결과 | 근거 |
| --- | --- | --- |
| 완료 샘플 | 빠른 6·회복 6 막대 순서대로, 빠른 평균·회복 평균·통과 | US3-1·2, FR-020 |
| 사용자 C 샘플 | 막대 옆 심박 달성률 | US3-3, FR-021 |
| 심박 일부 null → 013 보충 주입 | 페이스 먼저 표시, 보충 뒤 해당 구간 심박만 갱신, 통과 불변 | US3-4, FR-021 |
| 제외 구간 포함 | "판정 제외" 표시, 평균에서 빠짐 | US3-5, FR-022 |
| 통과 샘플 저장 후 004 처리 | 기록 유지 1회 인정, 현재 단계 그대로 | US3-6, FR-019 |
| 009 그래프 | 빠른·회복 띠 시작·끝이 `intervals`와 일치 | FR-023 |
| SC-003 검사 | 완료 샘플 100%에 구간 판정·평균·통과 저장 | SC-003 |

## 5. 에뮬레이터·실기기

1. 에뮬레이터 GPX 재생으로 26분 인터벌 전체 실행. 화면 끔 상태에서 구간 전환 안내 14회 이상이 `voiceLogs`에 남는다.
2. 실기기(Galaxy, 이어폰, 음악 재생) 인터벌 5회를 녹음한다. 전환 시각(`intervals.startedAt`)과 녹음상 발화 시작의 차이가 ±2초 안인 비율 95% 이상(SC-001). 못 넘으면 research 2절의 미리 합성 방식으로 다시 잰다.
3. 휴대폰+워치 실기기에서 워치 연결을 3분 끊었다가 다시 연결 → 페이스 판정 계속, 끊긴 구간 심박은 013 보충 뒤 채워짐(Edge Case).
4. 사용자 테스트: 시작 화면 구역을 본 직후 "오늘 몇 번 빠르게 달리나요?" 질문 정답률 80% 이상(SC-002). 처음 달려요 사용자 걷기·달리기 인터벌 완료율 80% 이상(SC-007). 결과 화면 인터벌 섹션 열람률 90% 이상(SC-006, 화면 이벤트 로그).
