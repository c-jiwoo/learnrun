# Implementation Plan: 온보딩 — 목표·러닝 경험·주간 빈도

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/002-onboarding-goals/spec.md`. 공통 기술 선택과 엔티티는 [001 plan](../001-foundation/plan.md)을 따른다.

## Summary

가입 직후 러닝 경험 → 목표 종류·값 → 주간 빈도 → 선택적 러닝 알림의 네 단계를 받아 001 사용자 프로필을 채우고, 설정에서 목표·주간 빈도를 바꾸는 흐름(SE-01)을 만든다. 경험 다음에 묻던 맞춤 질문은 2026-11-16에 없앴다(S15P31E104-622).

- 단계마다 Room에 먼저 저장하고 001 outbox로 서버에 반영한다. 중간에 나가면 마지막 저장 단계의 다음 화면부터 이어 간다. 이를 위해 이 spec의 엔티티인 `OnboardingProgress`를 둔다.
- 경험별 기본 추천(축·주간 빈도)과 목표 값 범위·단위 검사는 `core/domain`의 순수 함수로 두고 서버에서도 같은 범위를 다시 검사한다.
- 축·목표 값은 사다리 유무와 관계없이 프로필을 바로 고친다(2026-10-21 개정). 주간 빈도는 스테이지가 생기기 전에는 바로, 생긴 뒤에는 001의 목표 변경 예약(`GoalChangeReservation`)으로 다음 주 월요일에 적용한다.
- 마지막 알림 단계는 012 `RunReminderPrompt`를 넣고 저장은 012 `NotificationSettingsRepository.save`가 한다. 체중은 011 `WeightRecordRepository.addManual(input, ONBOARDING|GOAL_CHANGE)`로 저장하며 011이 프로필 현재 체중도 같은 트랜잭션에서 바꾼다. Health Connect 체중은 013 `HealthWeightReader`로 읽는다. 각 구현이 없을 때는 fake로 모든 시나리오를 검증한다.
- 온보딩 완료는 DURATION·DISTANCE·RECORD·WEIGHT 목표를 모두 허용한다. WEIGHT는 프로필에 그대로 저장하고 스테이지에서는 목표 없는 이어 달리는 시간 사다리로 해석한다(2026-10-29, 003·004 `ProfileStageTarget`). WEIGHT로 완료하려면 앱이 현재 체중을 확인한다(`ONBOARDING_INCOMPLETE(currentWeightKg)`). 서버는 축 거절(`GOAL_AXIS_UNAVAILABLE`)만 없애고 체중 검사는 더하지 않는다.

## Technical Context

**Language/Version**: 001과 같다(앱 Kotlin 2.2.20, 서버 Java 21, Spring Boot 3.5.x).

**Primary Dependencies**: 001 공통 스택. 추가 라이브러리는 없다. 시간·요일 선택은 Material3 `TimePicker`, 숫자 입력은 Compose 기본 컴포넌트를 쓴다.

**Storage**: 프로필·목표 변경 예약은 001 표(`user_profiles`, `goal_change_reservations`)를 그대로 쓴다. 이 spec이 더하는 표는 Room·PostgreSQL `onboarding_progress` 하나다. 상세는 [data-model.md](data-model.md).

**Testing**: 001과 같다. 범위·단위 검사와 추천은 `core/domain` JUnit5 표 기반 테스트, 화면 흐름과 이어 가기는 Compose UI test + Room in-memory, 서버 범위 검사·예약 전이는 Testcontainers.

**Target Platform**: 001과 같다(phone only). watch에는 온보딩 화면이 없다.

**Project Type**: 001 monorepo의 `feature/onboarding` 모듈 + 서버 `onboarding` package.

**Performance Goals**: SC-001 온보딩 네 단계 3분 이내 완료율 90%. 화면 전환은 Room 저장 완료를 기다리되 네트워크를 기다리지 않는다.

**Constraints**: offline-first(spec Edge Case, 001 FR-019). 날짜 계산은 사용자 시간대 기준 다음 주 월요일(001 data-model §3). 식단·섭취 칼로리를 묻지 않고 의료·영양 진단 문구를 쓰지 않는다(FR-013). 초안 값은 한 곳(`OnboardingRules`)에 모은다.

**Scale/Scope**: 화면 6개(경험, 맞춤 질문(2026-11-16 삭제), 목표, 체중 입력(2026-10-30 철회), 주간 빈도, 설정 "목표·주간 빈도")와 012 알림 안내 composable을 넣는 마지막 단계, FR-001~026, SC-001~006.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 002 spec·checklist를 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 코드·Jira는 바꾸지 않는다. 2026-10-19 분석 반영으로 고친 spec 문구(FR-009·010·022·026)를 plan·research·tasks에 같이 맞췄다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks`. 통합 전 상위 최신 병합은 MR 단계에서 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 결정이며 구현 phase별 MR 규칙은 그대로다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum은 English 식별자를 유지했다. |
| 산출물 위치·범위 | PASS | PASS | `specs/002-onboarding-goals/` 안에만 썼다. 001 엔티티를 재정의하지 않고 참조한다. |
| 공통 계약 일치 | PASS | PASS | 프로필·예약은 001 계약 1.1.0을 그대로 쓴다(`Goal` 하위 필드 선택, research R4). 체중 저장은 011, 알림 저장은 012 계약을 쓰고 002가 같은 값을 따로 쓰지 않는다. |

적용 범위 내 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/002-onboarding-goals/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── onboarding-api.yaml
│   └── android-interfaces.md
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/
├── feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/
│   ├── OnboardingNavGraph.kt              # 단계 라우팅·이어 가기 진입점, 알림 단계 slot
│   ├── experience/                        # 러닝 경험 화면(맞춤 질문 화면은 2026-11-16 삭제)
│   ├── goal/                              # 목표 종류·값, 체중 입력 화면
│   ├── frequency/                         # 주간 빈도 −/+ 화면
│   ├── reminder/ReminderStepViewModel.kt  # 012 알림 안내 slot 결과(onDone/onSkip) 저장
│   └── settings/                          # 설정 "목표·주간 빈도"(예약 표시·취소, 예상 기록 추천)
├── feature/onboarding/src/test/ · src/androidTest/
├── app/src/main/kotlin/com/learnrun/app/
│   ├── navigation/LearnRunNavHost.kt      # 001 NavHost. 온보딩 graph, 알림 slot에 012 RunReminderPrompt, settings/goal route
│   ├── navigation/OnboardingGate.kt       # 미완료면 러닝 진입을 온보딩으로 돌림
│   └── settings/SettingsScreen.kt         # 001 설정 화면. "목표·주간 빈도" 항목
├── core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/
│   ├── OnboardingStep.kt / OnboardingProgress.kt
│   ├── OnboardingRules.kt                 # 초안 값 상수
│   ├── GoalInputValidator.kt              # FR-006~008·010·012
│   ├── DefaultRecommender.kt              # FR-004·015
│   ├── GoalChangePlanner.kt               # 즉시 적용 / 예약 분기, 다음 주 월요일
│   ├── OnboardingRepository.kt            # port
│   └── GoalSettingsRepository.kt          # port. 설정 변경 계획 적용
├── core/data/src/main/kotlin/com/learnrun/core/data/onboarding/
│   ├── OnboardingProgressEntity.kt / OnboardingProgressDao.kt
│   ├── OnboardingRepositoryImpl.kt        # Room + outbox, 단계 저장 트랜잭션(체중은 011 addManual 호출)
│   ├── GoalSettingsRepositoryImpl.kt      # patch·reserveChange·cancelChange·addManual(GOAL_CHANGE) 한 트랜잭션
│   └── remote/OnboardingApi.kt            # Retrofit
└── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/
    └── OnboardingFixtures.kt              # 단계별 중단·축별 입력 표본
server/
├── src/main/java/com/learnrun/onboarding/
│   ├── OnboardingController.java            # GET/PUT /me/onboarding
│   ├── OnboardingProgressService.java
│   ├── GoalInputPolicy.java                 # profile·예약 저장 전 범위 검사(profile·stage 서비스가 호출)
│   └── OnboardingProgressEntity.java / Repository.java
├── src/main/resources/db/migration/V21__onboarding_progress.sql
└── src/test/java/com/learnrun/onboarding/
```

**Structure Decision**: 화면과 ViewModel은 `feature/onboarding`에만 두고, 범위 검사·추천·예약 분기는 `core/domain/onboarding`의 순수 함수로 둬 서버 구현과 같은 표 기반 fixture로 검증한다. 프로필·예약 저장은 001 `ProfileRepository.patch`·`reserveChange`·`cancelChange`를 쓰되, 여러 표를 함께 쓰는 트랜잭션은 `core/data`의 `OnboardingRepositoryImpl`·`GoalSettingsRepositoryImpl` 안에서만 연다. feature 모듈은 `OnboardingRepository`·`GoalSettingsRepository` port만 호출한다. 온보딩 화면에서 `feature/engagement`·`feature/records`·`feature/watch`를 직접 import하지 않는다. 체중은 011 `WeightRecordRepository`, Health Connect 체중은 013 `HealthWeightReader` port를 `core/domain`에서 쓰고, 012 알림 안내는 `app` 모듈이 `OnboardingNavGraph`의 slot에 `RunReminderPrompt`를 넘겨 넣는다. 사용 계약은 [contracts/android-interfaces.md](contracts/android-interfaces.md)에 적는다. 온보딩 완료 후 권한 설명(001) → 배터리 안내(001) → 005 측정 모드 시작 화면으로 이동하는 것은 `LearnRunNavHost.kt`가 `OnboardingCompleted` 이벤트를 받아 처리한다.
