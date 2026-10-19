# Implementation Plan: 첫 측정과 시작 스테이지

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/003-first-assessment/spec.md`. 공통 기술 선택과 엔티티는 [001 plan](../001-foundation/plan.md)을 따른다.

## Summary

온보딩을 마친 사용자의 첫 측정·재측정을 규칙으로 정의하고, 측정값으로 사용자별 사다리의 첫 단계 목표를 추천·선택하게 한다.

- 측정 준비(GPS·달리기 방식)는 005 측정 모드 시작 화면, 위치·거리 추적은 006이 맡는다. 003은 그 위에 얹는 순수 규칙을 `core/domain/assessment`에 둔다. 측정 계획(구성·종료 목표·안전 상한·음성 일정), 종료 판정, 측정값·유효성 계산, 첫 단계 추천이다.
- 측정값 계산은 001 `RunRecord`만 입력으로 받는 결정적 함수다. 006 없이 001 `SampleRunGenerator`의 `FIRST_VALID`·`INVALID_ASSESSMENT`와 003 fixture로 모든 시나리오를 검증한다(FR-010, SC-002).
- 결과는 001 `MeasurementResult`와 `LadderReservation`에 저장한다. 첫 측정은 선택 즉시 `StageRepository.selectLadder`로 첫 `StageState`를 만들고, 재측정은 예약만 하고 다음 스테이지 달리기 출발 때 004가 적용한다.
- 화면은 측정 결과(체감 강도·무효 안내)와 사다리 제안 화면, 005에 넣는 첫 측정 안내 카드, 004 홈에 넣는 잠금 화면 내용이다. 서버 REST는 001 계약으로 충분해 새로 만들지 않는다.

## Technical Context

**Language/Version**: 001과 같다(Kotlin 2.2.20, JDK 21, Spring Boot 3.5.x).

**Primary Dependencies**: 001 공통 스택. 추가 라이브러리는 없다. 음성 안내는 006의 TTS 엔진에 phrase key를 넘긴다.

**Storage**: 001 표(`runs`, `measurement_results`, `ladder_reservations`, `stage_states`)만 쓴다. 이 spec 고유의 영속 표는 없다. 측정 진행 중 상태는 006의 중간 저장을 따른다. 상세는 [data-model.md](data-model.md).

**Testing**: 001과 같다. 계산·판정·추천은 `core/domain` JUnit5 golden fixture 테스트(같은 입력 → 같은 출력), 예약 전이는 Room in-memory, 화면은 Compose UI test, 서버의 측정 결과 검증은 Testcontainers.

**Target Platform**: phone. 측정은 휴대폰만·휴대폰+워치에서만 하고 워치 단독은 막는다(FR-007, 005 FR-011·015).

**Project Type**: 001 monorepo의 `feature/assessment` 모듈 + 서버 `assessment` package(검증만).

**Performance Goals**: 종료 판정은 006 위치 갱신마다 O(1)로 평가한다. 목표 도달·안전 상한·20초 멈춤 종료는 조건 충족 후 1초 안에 음성과 함께 끝낸다. SC-003 체감 강도·시작 강도 선택 1분 이내 95%.

**Constraints**: 측정 시작 시 축·목표 값·안전 상한을 확정하고 측정 중에는 바꾸지 않는다(FR-002). 무효 측정으로 stage를 만들거나 바꾸지 않는다. 선택 전 자동 적용 금지(FR-019). 음성 문구는 001 코치 규칙 검사를 통과해야 한다. 초안 값은 `AssessmentRules` 한 곳에 둔다.

**Scale/Scope**: 화면 3개(결과·체감 강도, 사다리 제안, 무효 안내)와 다른 spec 화면에 넣는 컴포넌트 2개(첫 측정 안내 카드, 잠금 화면), FR-001~021, SC-001~006.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 003 spec·checklist와 002·004·005·006 관련 요구사항을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | plan 단계라 코드·tasks·Jira를 바꾸지 않는다. spec 사이 어긋남은 research에 기록하고 spec 원문은 고치지 않았다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks`. 통합 전 상위 최신 병합은 MR 단계에서 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 결정이며 구현 phase별 MR 규칙은 그대로다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum은 English 식별자를 유지했다. |
| 산출물 위치·범위 | PASS | PASS | `specs/003-first-assessment/` 안에만 썼다. 001 `MeasurementResult`·`LadderReservation`을 재정의하지 않고 채우는 규칙만 적었다. |
| 공통 계약 일치 | PASS | PASS | 측정 종료 목표가 없는 축의 `GoalSnapshot.goal` 표현은 001 개정 요청과 임시 표현을 research R3에 남겼다. 사다리 증가분·범위는 004 소유로 참조만 한다. |

적용 범위 내 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/003-first-assessment/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── README.md
│   └── android-interfaces.md
└── checklists/requirements.md
```

`tasks.md`는 다음 `/speckit-tasks` 단계에서 만든다.

### Source Code (repository root)

```text
android/
├── feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/
│   ├── AssessmentNavGraph.kt               # 결과 → 체감 강도 → 제안, "실력 재기" 진입
│   ├── guide/FirstAssessmentGuideCard.kt    # 005 측정 모드 시작 화면 상단 카드
│   ├── locked/StageLockedContent.kt         # 004 홈의 첫 측정 전 잠금 내용
│   ├── hud/AssessmentHudState.kt            # 006 추적 화면에 넘기는 남은 목표·구간 상태
│   ├── result/                              # 측정값·체감 강도·무효 안내 화면
│   └── recommend/                           # 첫 측정 시작 강도 / 재측정 새로 짜기·유지 화면
├── feature/assessment/src/test/ · src/androidTest/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/
│   ├── AssessmentRules.kt                   # 초안 값 상수
│   ├── AssessmentPlanFactory.kt             # 구성·종료 목표·안전 상한·음성 일정
│   ├── AssessmentEndPolicy.kt               # 진행 중 종료 판정
│   ├── MeasurementCalculator.kt             # 버틴 시간·거리·편한 페이스·유효성
│   ├── LadderRecommender.kt                 # 첫 단계 목표·이유·페이스 범위
│   ├── ReservationPolicy.kt                 # 예약 전이·취소 판단
│   ├── InvalidStreakAdvisor.kt              # 3회 연속 무효 안내
│   └── AssessmentRepository.kt              # port
├── core/data/src/main/kotlin/com/learnrun/core/data/assessment/
│   └── AssessmentRepositoryImpl.kt          # 001 StageRepository·RunRepository 위에서 저장
└── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/
    └── AssessmentFixtures.kt                # 종료 사유·무효 사유·축별 추천 golden 표본
server/
├── src/main/kotlin/com/learnrun/assessment/
│   └── MeasurementValidationPolicy.kt       # foundation:sync에서 측정 결과·예약 구조 검증
└── src/test/kotlin/com/learnrun/assessment/
```

마이그레이션은 없다. 표는 001 마이그레이션이 만든다.

**Structure Decision**: 규칙은 모두 `core/domain/assessment`의 순수 함수로 두고 `Clock`·`IdGenerator`를 주입받는다. 006은 `AssessmentEndPolicy`를 위치 갱신마다 호출하고, 003은 006·005 코드를 import하지 않는다. 사다리 증가분·범위(`LadderRules`)는 004가 `core/domain/stage`에 두고 003은 읽기만 한다. 저장은 001 `StageRepository.saveAssessment`·`selectLadder`를 통해 Room 트랜잭션 + outbox로 하고, 서버 반영은 001 `POST /me/foundation:sync`를 그대로 쓴다. 서버는 추천 값을 다시 계산하지 않고 구조·상태 전이만 검증하며, 의미 일치는 client golden fixture를 서버 테스트에서 재생해 확인한다.
