# 004 검증 가이드

구현 후 spec의 인수 시나리오와 SC를 확인하는 순서다. 환경 준비(JDK 21, Android SDK 37, Docker)는 001 quickstart를 따른다. 시각은 fixture의 고정 Clock(`2026-10-19T09:00+09:00`, 월요일)을 기준으로 한다.

## 1. 규칙 엔진 단위 검증 (서버 없이)

```bash
cd android
./gradlew :core:domain:test --tests "com.learnrun.core.domain.stage.*"
```

기대 결과: 모두 통과. 아래 케이스가 `shared/stage/stage-rule-cases.json`에 들어 있어야 한다.

| 케이스 | 기대 | 근거 |
| --- | --- | --- |
| 시간 축 스테이지 5 20분 → 도전 목표 | 22분 | US2-1, FR-007 |
| 거리 3.0km → 도전 목표 | 3.3km | US2-2 |
| 체중 목표로 사다리 생성 시도 | 생성 거절 | FR-007, FR-010 |
| 프로필 WEIGHT(목표 체중 63kg) → 스테이지 목표 | `ProfileStageTarget` = DURATION·goal null. 목표 30분 DURATION 사다리에서 바꾸면 목표 없는 시간 사다리로 GOAL_CHANGE 교체, 목표 없는 DURATION 사다리에서는 교체 없음. 서버는 같은 매핑으로 `PROFILE_GOAL_SNAPSHOT`을 비교 | 2026-10-29 결정, T093·T094 |
| 기록 줄이기 5km 32분 → 도전 목표 | 31분, 페이스 중심 6:12/km, 폭 유지 | US2-3, FR-007 |
| 첫 사다리 스테이지 1~30 | 스테이지 30은 도전 목표 없음, 스테이지 31 조회 결과 없음 | FR-010 |
| 최고 스테이지 도달 뒤 재측정 선택 | "실력 재기" → 유효한 재측정 → "새로 짜기" 선택 → 다음 스테이지 러닝부터 새 사다리 스테이지 31. 유지 선택이면 기존 사다리 그대로 | FR-003, FR-010, FR-034 |
| 119분 스테이지 → 다음 | 120분, 그다음 없음(`maxStageNumber`) | FR-010 |
| 주 3회 기본 배치 | 유지/유지/도전 | US1-2, FR-002 |
| 주 3회 안내 | 인터벌 자동 배치 없음, 유지/유지/도전 | US5-1, FR-022 |
| 현재 6 선택 범위 | 1..6, 기본 6, 도전 7 | US3-1, US3-5 |
| 현재 = 사다리 시작 스테이지 | 낮은 스테이지 없음, 유지 또는 도전 | US3-6 |
| 현재 6, INTERVAL·스테이지 5 선택 | 선택 스테이지 5, 스테이지 5 페이스 범위, 현재 6 유지 | FR-028 |
| 009 도전 추천 없음·추천 제외 | 도전 선택 가능 | US2-8, FR-018 |
| 주 3회의 네 번째 러닝 | 기본 종류 기록 유지 | FR-002 |
| 기록 유지로 다음 스테이지 수준 기록 | 승급 없음 | US2-7, FR-021 |
| 기록 줄이기 도전 비율 80%·실측 31:20(목표 31:00), report.passed=false | FAILED, 현재 5 유지 | US2-9 |
| 같은 run 판정 두 번 | 두 번째는 변화 없음 | FR-026 |
| 같은 대상(6) 도전 두 개 통과 | 6까지만 승급 | Edge Cases |
| 교체 시작 번호: 현재 8, 스테이지 9 도전 실패 후 교체 | 새 사다리 스테이지 9 | 충돌 검증 사례 |
| 시간→거리 축 변경(최근 통과 22분·3.1km, 현재 6) | 다음 조회·출발 준비에서 스테이지 7 3.1km, 003 비율 미적용 | FR-008, 충돌 검증 사례 |
| 재측정 예약 후 축 변경 | 예약 CANCELLED, 재선택 안내 | FR-033 |
| 재측정 예약 후 주간 빈도만 변경 | 예약 유지 | FR-033 |
| 최고 스테이지 StageState | `challengeGoal = null` | FR-010 |

재현성(SC-005):

```bash
./gradlew :core:domain:test --tests "*StageReplayPropertyTest*"
```

기대 결과: 무작위 이벤트 열(seed 고정 1,000개)을 두 번 적용한 최종 상태가 100% 같고, 같은 판정을 끼워 넣어도 current가 더 오르지 않는다.

## 2. 서버 규칙 일치

```bash
cd server
./gradlew test --tests "com.learnrun.stage.*"
```

기대 결과: 같은 golden case 파일로 서버 규칙이 phone과 같은 결과를 낸다. Testcontainers에서 아래를 확인한다.

- `POST /me/stage-ladders:sync`에 같은 id·같은 내용 → `DUPLICATE`, 다른 내용 → `CONFLICT`.
- 교체 사다리 `firstStageNumber`가 직전 current + 1이 아니면 422 `STAGE_RULE_VIOLATION`.
- `POST /me/weekly-run-guides:sync`에 다른 기기 runId 집합 두 번 → 합집합, `completedRuns` = 집합 크기.
- 서버에 없는 run을 넣으면 해당 항목 `REJECTED`(`RUN_NOT_SYNCED`).
- 계약 검사: 응답이 [contracts/stage-api.yaml](contracts/stage-api.yaml)과 일치.

## 3. 화면 시나리오 (debug 앱, fakeDebug)

```bash
cd android
./gradlew :app:installFakeDebug
```

debug 메뉴의 샘플 주입에서 시나리오를 고른다([stage-interfaces.md §8](contracts/stage-interfaces.md)).

| 순서 | 조작 | 기대 결과 | 근거 |
| --- | --- | --- | --- |
| 1 | `FIRST_VALID` 주입 전, 스테이지 탭 | 잠금 화면, "첫 측정 후 내 수준과 목표에 맞게 스테이지를 구성합니다", 측정 시작 버튼 → 005 측정 모드 시작 화면. 기록·설정 탭은 열린다 | US1-6, FR-004 |
| 2 | `STAGE_WEEK_3X_FRESH` | 현재 스테이지 5, 축, 0/3, 다음 기록 유지와 목표가 한 화면. 유닛 표시 없음 | US1-1, SC-001 |
| 3 | 시작 화면에서 첫 러닝을 기록 도전으로 변경 | 스테이지 6 기본 목표 표시, 선택 막힘 없음 | US1-3, SC-002 |
| 4 | `STAGE_SECOND_RUN_CHALLENGE_PASS` | 스테이지 6, 2/3, 세 번째 기본 도전은 스테이지 7 목표, 유지로 바꾸면 스테이지 6 목표 | US2-4, SC-003 |
| 5 | 4번 뒤 기록 도전 하나 더 통과 주입 | 스테이지 7. 주당 제한 없음 | US2-6 |
| 6 | `STAGE_LOWER_SELECTION` | 기록 스테이지 5 목표, 현재 6, 다음 기본 선택 6 | US3-2·4, SC-007 |
| 7 | 네 번째 러닝 도전 통과 주입(주 3회) | 즉시 승급, 4/3 | US4 Independent Test |
| 8 | `FIRST_VALID` 재측정 결과 주입 | 측정은 완료 수·승급에 없음 | US4-4, FR-017 |
| 9 | `STAGE_RECORD_PENDING` | 스테이지·결과 화면에 "판정 중", 시작 화면 선택 가능, 현재 스테이지 유지 | Edge Cases, FR-031 |
| 10 | 9번 뒤 통과 report 주입 | 승급, 아직 시작 안 한 러닝만 새 목표 | FR-030 |
| 11 | `STAGE_INTERVAL_SELECTED`, 첫 러닝 인터벌 → 기록 도전 전환 | 인터벌 구성 해제, 다음 스테이지 목표, 다른 러닝에 인터벌 추가 안 됨 | US5-2, FR-023 |
| 12 | 마지막 러닝을 기록 유지로 변경 | 인터벌 선택 가능, 다시 도전으로 바꾸면 해제 | US5-6 |
| 13 | 인터벌 완료 주입 | 유지 1회 인정, 승급 없음 | US5-5, FR-025 |
| 14 | `STAGE_MAX_DURATION` 또는 `STAGE_MAX_LADDER` | 도전 자리에 최고 스테이지 도달 안내와 "실력 재기" 진입, 유지·낮은 스테이지·인터벌 가능 | FR-010 |
| 15 | 현재 > 시작 스테이지, reachedAt 기준 3주 경과 후 네 번째 주 진입 | "오늘은 낮은 스테이지로 달려 볼까요?" 한 번, 현재 스테이지 그대로 | US4-5, FR-014 |

## 4. 월요일·시간대 경계

debug 메뉴의 Clock 조작으로 확인한다.

| 조작 | 기대 결과 | 근거 |
| --- | --- | --- |
| 2/3 상태에서 시각을 다음 월요일 00:00으로 | 0/N, 현재 스테이지 그대로 | US1-5, FR-005 |
| 일요일 23:50 출발·월요일 00:20 종료한 도전 통과 | 지난주 완료 수에 포함, 승급은 판정 시각에 적용 | Edge Cases |
| 주간 빈도 3→4 변경 수요일 | 이번 주 N=3 유지, 다음 월요일 N=4 | Edge Cases |
| 시간대를 Asia/Seoul → America/Los_Angeles로 변경 | 저장된 run의 소속 주 그대로, 이번 주 계산만 새 시간대 | FR-027 |
| `STAGE_GOAL_CHANGE_IMMEDIATE` | 설정 변경 후 다음 화면 조회 때 새 사다리 스테이지 7 3.1km, 교체 이력 사유 GOAL_CHANGE | FR-003, FR-008, FR-034 |
| RESERVED 재측정 예약 상태에서 005가 "워치만"으로 전달 | `prepareStart(mode = WATCH)`가 교체를 적용하고 새 사다리 목표를 워치로 보냄, 같은 draft 재전달은 한 번만 적용 | FR-003, FR-032 |

## 5. 성과 지표

- SC-003·SC-004·SC-007: 3·4절 시나리오의 기대 결과 위반 0건.
- SC-006(4주 승급률 60%): 운영 데이터에서 `stage_states.reachedAt`과 첫 사다리 `appliedAt`을 비교하는 집계로 측정한다. 앱 테스트로 검증하지 않는다.
