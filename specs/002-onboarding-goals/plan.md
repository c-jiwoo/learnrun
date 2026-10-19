# Implementation Plan: 온보딩 — 목표·러닝 경험·주간 빈도

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/002-onboarding-goals/spec.md`. 공통 기술 선택과 엔티티는 [001 plan](../001-foundation/plan.md)을 따른다.

## Summary

가입 직후 러닝 경험 → 맞춤 질문 → 목표 종류·값 → 주간 빈도 → 선택적 달리기 알림의 다섯 단계를 받아 001 사용자 프로필을 채우고, 설정에서 목표·주간 빈도를 바꾸는 흐름(SE-01)을 만든다.

- 단계마다 Room에 먼저 저장하고 001 outbox로 서버에 반영한다. 중간에 나가면 마지막 저장 단계의 다음 화면부터 이어 간다. 이를 위해 이 spec의 엔티티인 `OnboardingProgress`를 둔다.
- 경험별 기본 추천(축·주간 빈도)과 목표 값 범위·단위 검사는 `core/domain`의 순수 함수로 두고 서버에서도 같은 범위를 다시 검사한다.
- 스테이지가 생기기 전(첫 사다리 확정 전)에는 프로필을 바로 고친다. 스테이지가 생긴 뒤에는 001의 목표 변경 예약(`GoalChangeReservation`)으로 다음 주 월요일에 적용한다.
- 알림 켜짐 여부는 012, 체중 기록은 011, Health Connect 체중은 013의 port를 통해 쓴다. 각 port가 없을 때는 fake로 모든 시나리오를 검증한다.

## Technical Context

**Language/Version**: 001과 같다(Kotlin 2.2.20, JDK 21, Spring Boot 3.5.x).

**Primary Dependencies**: 001 공통 스택. 추가 라이브러리는 없다. 시간·요일 선택은 Material3 `TimePicker`, 숫자 입력은 Compose 기본 컴포넌트를 쓴다.

**Storage**: 프로필·목표 변경 예약은 001 표(`user_profiles`, `goal_change_reservations`)를 그대로 쓴다. 이 spec이 더하는 표는 Room·PostgreSQL `onboarding_progress` 하나다. 상세는 [data-model.md](data-model.md).

**Testing**: 001과 같다. 범위·단위 검사와 추천은 `core/domain` JUnit5 표 기반 테스트, 화면 흐름과 이어 가기는 Compose UI test + Room in-memory, 서버 범위 검사·예약 전이는 Testcontainers.

**Target Platform**: 001과 같다(phone only). watch에는 온보딩 화면이 없다.

**Project Type**: 001 monorepo의 `feature/onboarding` 모듈 + 서버 `onboarding` package.

**Performance Goals**: SC-001 온보딩 네 단계 3분 이내 완료율 90%. 화면 전환은 Room 저장 완료를 기다리되 네트워크를 기다리지 않는다.

**Constraints**: offline-first(spec Edge Case, 001 FR-019). 날짜 계산은 사용자 시간대 기준 다음 주 월요일(001 data-model §3). 식단·섭취 칼로리를 묻지 않고 의료·영양 진단 문구를 쓰지 않는다(FR-013). 초안 값은 한 곳(`OnboardingRules`)에 모은다.

**Scale/Scope**: 화면 7개(경험, 맞춤 질문, 목표, 체중 입력, 주간 빈도, 알림 안내, 설정 "목표·주간 빈도"), FR-001~026, SC-001~006.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 002 spec·checklist를 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | plan 단계라 코드·tasks·Jira를 바꾸지 않는다. spec과 001 계약의 어긋남은 research에 기록하고 spec 원문은 고치지 않았다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks`. 통합 전 상위 최신 병합은 MR 단계에서 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 결정이며 구현 phase별 MR 규칙은 그대로다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum은 English 식별자를 유지했다. |
| 산출물 위치·범위 | PASS | PASS | `specs/002-onboarding-goals/` 안에만 썼다. 001 엔티티를 재정의하지 않고 참조한다. |
| 공통 계약 일치 | PASS | PASS | 프로필·예약은 001 계약을 그대로 쓰고, 001 `Goal` 필수 필드와 spec의 "비워 둘 수 있음"이 충돌하는 부분은 research R4에 001 개정 요청과 임시 동작으로 남겼다. |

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
├── contracts/
│   ├── onboarding-api.yaml
│   └── android-interfaces.md
└── checklists/requirements.md
```

`tasks.md`는 다음 `/speckit-tasks` 단계에서 만든다.

### Source Code (repository root)

```text
android/
├── feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/
│   ├── OnboardingNavGraph.kt              # 단계 라우팅·이어 가기 진입점
│   ├── experience/                        # 러닝 경험·맞춤 질문 화면
│   ├── goal/                              # 목표 종류·값, 체중 입력 화면
│   ├── frequency/                         # 주간 빈도 −/+ 화면
│   ├── reminder/                          # 선택적 달리기 알림 안내
│   └── settings/GoalSettingsScreen.kt     # 설정 "목표·주간 빈도"(예약 표시·취소)
├── feature/onboarding/src/test/ · src/androidTest/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/
│   ├── OnboardingStep.kt / OnboardingProgress.kt
│   ├── OnboardingRules.kt                 # 초안 값 상수
│   ├── GoalInputValidator.kt              # FR-006~008·010·012
│   ├── DefaultRecommender.kt              # FR-004·015
│   ├── GoalChangePlanner.kt               # 즉시 적용 / 예약 분기, 다음 주 월요일
│   └── OnboardingRepository.kt            # port
├── core/data/src/main/kotlin/com/learnrun/core/data/onboarding/
│   ├── OnboardingProgressEntity.kt / OnboardingProgressDao.kt
│   ├── OnboardingRepositoryImpl.kt        # Room + outbox
│   └── remote/OnboardingApi.kt            # Retrofit
└── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/
    └── OnboardingFixtures.kt              # 단계별 중단·축별 입력 표본
server/
├── src/main/kotlin/com/learnrun/onboarding/
│   ├── OnboardingController.kt            # GET/PUT /me/onboarding
│   ├── OnboardingProgressService.kt
│   ├── GoalInputPolicy.kt                 # profile·예약 저장 전 범위 검사(profile·stage 서비스가 호출)
│   └── OnboardingProgressEntity.kt / Repository.kt
├── src/main/resources/db/migration/V002_1__onboarding_progress.sql
└── src/test/kotlin/com/learnrun/onboarding/
```

**Structure Decision**: 화면과 ViewModel은 `feature/onboarding`에만 두고, 범위 검사·추천·예약 분기는 `core/domain/onboarding`의 순수 함수로 둬 서버 구현과 같은 표 기반 fixture로 검증한다. 프로필·예약 저장은 001 `ProfileRepository.patch`·`reserveChange`·`cancelChange`를 그대로 호출한다. 온보딩 화면에서 `feature/engagement`·`feature/records`·`feature/watch`를 직접 import하지 않고 `core/domain`의 port(`ReminderSettingsPort`, `WeightRecordPort`, `HealthWeightReader`)만 쓴다. 이 port들의 소유자는 각각 012·011·013이며 002는 사용 계약만 [contracts/android-interfaces.md](contracts/android-interfaces.md)에 적는다. 온보딩 완료 후 권한 설명(001) → 배터리 안내(001) → 005 측정 모드 시작 화면으로 이동하는 것은 `app` nav graph가 `OnboardingCompleted` 이벤트를 받아 처리한다.
