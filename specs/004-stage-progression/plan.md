# Implementation Plan: 스테이지 진행과 러닝 선택

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/004-stage-progression/spec.md`(2026-10-19 개정까지)와 001 FOUNDATION 결정([plan](../001-foundation/plan.md), [research](../001-foundation/research.md), [data-model](../001-foundation/data-model.md), [contracts](../001-foundation/contracts/))

## Summary

004는 001의 스테이지 상태를 바꾸는 유일한 기능이다. 사다리 계산, 주간 기본 배치, 이번 러닝의 종류·스테이지 선택 범위, 판정 반영(승급·완료 수), 사다리 교체 적용을 `core/domain/stage`의 순수 Kotlin 규칙 엔진으로 만들고 phone·watch가 같은 코드를 쓴다. 화면(`feature/stage`)은 Room만 관찰한다.

핵심 설계는 세 가지다.

1. **사다리는 머리 정보만 저장하고 스테이지 목표는 계산한다.** 시작 스테이지 번호·목표·페이스 범위와 `ruleVersion`을 고정한 `StageLadder`에서 스테이지 n 목표를 함수로 만든다. 초안 증가분이 바뀌어도 기존 사다리는 자기 버전으로 재현한다(FR-026).
2. **월요일 경계는 예약 작업 없이 늦게 평가한다.** 주 전환과 주간 빈도 예약 적용을 주입한 `Clock`으로 화면 진입·출발·판정 시점에 계산한다. 같은 입력이면 어느 기기에서 계산해도 결과가 같다. 축·목표 값은 다음 조회·출발 준비에서 사다리에 반영하며, 월요일까지 미루지 않는다.
3. **판정 반영은 runId 기준으로 한 번만 한다.** 009의 `report`와 006·007의 완료 결과가 Room에 들어오면 `JudgementApplier`가 판정·승급·완료 수를 한 로컬 트랜잭션으로 기록하고 001 outbox로 올린다.

서버에는 사다리와 주간 러닝 안내의 복원·검증용 endpoint 4개만 더한다([contracts/stage-api.yaml](contracts/stage-api.yaml)). 판정과 스테이지 상태 자체는 001의 `runs:sync`(judgement 영역)와 `foundation:sync`를 그대로 쓴다.

## Technical Context

**Language/Version**: 001과 같다(앱 Kotlin 2.2.20, 서버 Java 21, Spring Boot 3.5.x, PostgreSQL 16). 추가 언어·런타임 없음.

**Primary Dependencies**: 001 공통 스택만 쓴다. 004 전용 라이브러리는 없다. 날짜 계산은 `java.time`(`TemporalAdjusters.previousOrSame(MONDAY)`), 결정적 사다리 id는 UUIDv5(name-based, SHA-1)로 만든다.

**Storage**: 001 `stage_states`·`ladder_reservations`·`ladder_replacement_history`·`goal_change_reservations`·`runs.judgement`·`Tracking.completed`(계약 1.1.0)를 쓴다. 004 소유 표는 Room 4개(`stage_ladders`, `weekly_run_guides`, `weekly_run_guide_runs`, 로컬 전용 `stage_rule_cursor`)와 PostgreSQL 2개(`stage_ladders`, run 목록을 uuid[] 열로 둔 `weekly_run_guides`)다. 상세는 [data-model.md](data-model.md).

**Testing**: 001 도구 그대로. 추가로 phone `core/domain`과 서버 `stage` 패키지가 같은 golden case 파일(`shared/stage/stage-rule-cases.json`)을 읽어 같은 결과를 내는지 양쪽 단위 테스트에서 검사한다. 시나리오 재현(FR-026, SC-005)은 이벤트 목록 → 최종 상태를 비교하는 property 테스트로 검증한다.

**Target Platform**: phone(minSdk 28)·watch(Wear OS 3+)·서버. watch는 규칙 엔진을 "넘겨받은 선택 검증"에만 쓰고 스테이지 상태를 바꾸지 않는다(013 FR-036).

**Project Type**: 001의 Android phone·watch + REST API monorepo.

**004 전용 기술 요소**:
- `StageRuleEngine`(001 port)의 구현과 하위 순수 함수: `LadderCalculator`, `WeeklyPlanner`, `SelectionPolicy`, `CompletionRule`, `JudgementRule`, `LadderReplacementRule`. 003이 읽는 `LadderRules`(증가분·범위·다음 스테이지 목표)와 FR-033 예약 유지 판단 `LadderReplacementRule.checkReservation`도 004가 제공한다.
- 월요일 경계: `WeekCalendar`(core/domain, 순수 함수)가 사용자 현재 시간대로 이번 주 월요일을 계산한다. 화면이 열려 있으면 core/data `ClockTicker.observeNow()`가 다음 자정과 `ACTION_TIME_CHANGED`·`ACTION_TIMEZONE_CHANGED`에서 다시 방출한다. WorkManager·AlarmManager 예약은 쓰지 않는다.
- 판정 감시: `JudgementApplier`가 Room의 `judgementStatus = PENDING`이고 종료된 run을 Flow로 관찰한다. 앱 시작·sync 수신 직후에도 한 번 훑는다.
- 서버 `com.learnrun.stage`: 같은 규칙을 Java로 따로 구현해 client가 보낸 승급·사다리·완료 수를 검증한다. Android 모듈을 가져오지 않는다(001 구조 결정).

**Performance Goals**: SC-001 한 화면 표시는 Room 조회만으로 그리며 첫 프레임 300ms 이내(내부 목표). 판정 반영은 report 저장 뒤 1초 이내에 화면에 반영(SC-003 체감용 내부 목표). SC-005 재적용 일치율 100%, SC-006 4주 승급률 60%는 사용자 데이터로 측정한다.

**Constraints**: offline-first(001 FR-019). 현재 스테이지는 절대 내려가지 않는다(FR-013, FR-031). 시작 조건은 출발 후 불변(001 FR-025). 사다리 교체 후 이전 기록·XP·연속 기록 재계산 금지(FR-017). 초안 수치는 [research.md](research.md)의 기본값을 `StageRuleConfig`에 모으고 `ruleVersion`으로 고정한다.

**Scale/Scope**: User Story 5개, FR-001~034, SC-001~007. 화면은 스테이지 홈(잠금 상태는 003 `StageLockedContent` slot)과 005 시작 화면에 넣는 선택 영역 컴포넌트다.

## Constitution Check

헌법 1.0.0 기준. 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan 산출물, 004 spec·checklist와 연관 spec(002·003·006·007·009·012·013) 해당 절을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 004 spec의 plan이다. 2026-10-19 분석 반영으로 spec FR-002·FR-008·FR-010·FR-016 문구를 고쳤고, 남은 불일치는 [research.md](research.md) 마지막 절에 남겼다. Jira는 건드리지 않았다. |
| III. 브랜치·통합 | PASS | PASS | 001과 같은 `docs/S15P31E104-73`에서 작업한다. git 쓰기 명령은 실행하지 않았다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR 결정(001 research §10)을 따른다. 구현 phase 규칙은 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 본문은 한국어, 타입·경로·식별자는 영어로 둔다. |
| 산출물 위치·범위 | PASS | PASS | `specs/004-stage-progression/` 안에만 썼다. 001 엔티티는 재정의하지 않고 참조한다. |
| 001 공통 계약 준수 | PASS | PASS | StageState·RunStartSnapshot·Judgement·LadderReservation은 001 정의(계약 1.1.0)를 쓰고, 004 소유 표(Room 4개, PostgreSQL 2개)와 endpoint 4개만 더했다. 001 계약과 맞지 않는 부분은 개정 필요 항목으로 분리했다. |

적용 범위 안 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/004-stage-progression/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── stage-api.yaml           # 사다리·주간 안내 복원/동기화 REST
│   └── stage-interfaces.md      # 005·009·011·012·013이 쓰는 Android 계약
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/stage/
│   ├── StageRuleConfig.kt           # 초안 수치·ruleVersion
│   ├── StageRuleEngineImpl.kt       # 001 StageRuleEngine 구현(prepare, applyJudgement, createInitialLadder(reservation, choice, weeklyFrequency, clock): InitialLadder)
│   ├── LadderCalculator.kt          # 스테이지 n 목표·페이스·최고 스테이지
│   ├── DefaultLadderRules.kt        # 003 `LadderRules` 구현. 003이 읽는 증가분·범위·다음 스테이지 목표
│   ├── LadderReplacementRule.kt     # 재측정·목표 변경 교체, 예약 유지 판단(FR-033), 시작 번호(FR-034)
│   ├── WeekCalendar.kt              # 월요일 경계, 소속 주(순수 함수)
│   ├── WeeklyPlanner.kt             # 러닝별 기본 종류·인터벌 배치
│   ├── SelectionPolicy.kt           # 종류·스테이지 선택 범위, 선택 해석
│   ├── CompletionRule.kt            # Tracking.completed 우선, 없으면 일반 축 계산·007 저장 요약 읽기
│   ├── JudgementRule.kt             # 판정 상태·승급·인정
│   ├── WeeklyProgressReader.kt      # 012가 읽는 주간 진행 port(구현은 core/data)
│   ├── NextRunKindReader.kt         # 012가 읽는 다음 러닝 기본 종류 port
│   ├── usecase/ResolveRunSelection.kt  # 005·013이 쓰는 선택 해석(순수 함수)
│   └── model/                       # StageLadder, LadderStep, WeeklyRunGuide, TodayRunPlan, RunSelection …
├── core/domain/src/test/kotlin/com/learnrun/core/domain/stage/   # golden case·property 테스트
├── core/data/src/main/kotlin/com/learnrun/core/data/repository/
│   └── StageRepositoryImpl.kt       # 001 소유. 004는 prepareStart·finalizeJudgement 규칙 연결을 더한다(selectLadder는 001 구현)
├── core/data/src/main/kotlin/com/learnrun/core/data/stage/
│   ├── usecase/ObserveTodayRunPlan.kt  # 005·013이 쓰는 오늘의 러닝 관찰(Room)
│   ├── WeeklyProgressReaderImpl.kt  # WeeklyProgressReader·NextRunKindReader 구현
│   ├── ClockTicker.kt               # observeNow(): 자정·시간 변경 broadcast
│   ├── WeeklyRunGuideRepositoryImpl.kt
│   ├── JudgementApplier.kt          # PENDING run 감시 → 판정 반영
│   ├── room/                        # StageLadderEntity·WeeklyRunGuideEntity·StageRuleCursorEntity·DAO·migration
│   └── remote/StageApi.kt           # stage-api.yaml Retrofit
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/   # 004 추가 시나리오
└── feature/stage/src/main/kotlin/com/learnrun/feature/stage/
    ├── home/                        # StageHomeScreen·ViewModel(주간/다음 러닝, 잠금은 lockedContent slot, 012 보상은 topBarContent·bottomCardContent slot)
    ├── selection/                   # RunSelectionPanel(app 모듈이 005 시작 화면 slot에 꽂음)
    └── usecase/                     # MarkLowerStageSuggested(004 화면 전용)
server/src/main/java/com/learnrun/stage/
├── ladder/                          # StageLadderController·Service·Repository
├── weekly/                          # WeeklyRunGuideController·Service·Repository
└── rule/                            # 서버 측 규칙 구현(승급·시작 번호·완료 수 검증)
server/src/main/resources/db/migration/
├── V4_1__create_stage_ladders.sql
└── V4_2__create_weekly_run_guides.sql
server/src/test/java/com/learnrun/stage/   # golden case·Testcontainers·계약 테스트
shared/stage/stage-rule-cases.json           # phone·server 공용 golden case
```

**Structure Decision**: 규칙은 `core/domain/stage`에만 둔다. 다른 spec이 쓰는 use case(`ObserveTodayRunPlan`, `ResolveRunSelection`)와 주간 진행 port는 core에 두고, feature/stage에는 004 화면 전용 use case만 둔다. 서버는 같은 golden case로 의미 일치를 검증하며 Android 코드를 가져오지 않는다(001). 첫 사다리는 003이 부르는 001 `StageRepository.selectLadder`가 004 `StageRuleEngine.createInitialLadder`(사다리·도전 목표·첫 주 guide)를 불러 저장하고, 교체 사다리는 `LadderReplacementRule`로 만든다. 003은 `LadderRules`와 `LadderReplacementRule.checkReservation`을 읽는다. 005는 `ObserveTodayRunPlan`·`RunSelectionPanel`·`StageRepository.prepareStart`만 쓰며, 워치만 전달 때도 `prepareStart`를 불러 재측정 교체를 적용한다. `feature/stage`는 다른 feature 모듈을 참조하지 않는다. 잠금 화면은 003 `StageLockedContent`를, 측정 시작·출발 이동은 005 route를 app 모듈 `LearnRunNavHost`가 slot·콜백으로 넣는다(stage-interfaces §7). Flyway 파일 번호는 001이 정할 migration 번호 규칙을 따르며 위 이름은 자리 표시다.
