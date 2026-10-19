# Specification Quality Checklist: 꾸준히 이어 가기 — 연속 기록·XP·알림

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-10-16
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- 2026-10-19 SC-005 변경 검증: 유닛 시작 기준을 제거하고, 4주 연속 주간 목표 달성자 중 70% 이상이 바로 다음 주에도 인정된 스테이지 달리기를 1회 이상 완료하는지로 측정한다. 004의 유닛 없는 구조에 맞추고 측정 기간과 완료 기준을 명시했다.
- 2026-10-19 문서 연결 검증: FR-022에 002 온보딩에서 저장한 알림 설정을 그대로 사용하도록 명시했다. 온보딩 진입 흐름은 002, 실제 발송 조건은 012에서 관리한다.
- Items marked incomplete require spec updates before `/speckit-clarify` or `/speckit-plan`
- 검증 결과: 2026-10-16 기준 모든 항목 통과. 스테이지 달리기 인정 여부와 오늘의 달리기 종류는 004에서 읽기만 한다.
- 2026-10-19 알림 정책 변경 검증: 초기 꺼짐, 온보딩 마지막의 선택 안내·건너뛰기, 시간·요일 직접 선택과 "매일", 당일 달리기·이번 주 목표 달성 시 생략, 다음 주 발송 재개, 실제 발송 때만 돌아보기 포함을 US3·US4·FR-013·FR-015·FR-016·FR-020·FR-021·SC-003에 반영했다. 주간 빈도별 기본 요일과 별도의 달리기 요일 동기화는 두지 않는다. 다른 종류의 알림은 각 스펙의 정책을 따른다.
- 2026-10-19 XP 정책 변경 검증: 주간 목표를 초과해도 종류별 완료 조건을 충족하면 XP를 지급하도록 User Story 1, Edge Cases, FR-001·FR-002, SC-001을 맞췄다. 추가 달리기의 완료·미완료 시나리오를 추가했고 스테이지 인정·진행과 연속 기록 판정 규칙은 유지했다.
- `/speckit-clarify`에서 확인할 만한 가정:
  - 연속 기록 단위를 주 단위로 둔 초안(EN-01 미정)이 팀 결정과 같은지. 하루 단위면 FR-006~FR-009 개정.
  - XP 표(기록 유지 10, 통과 보너스 10, 윗 스테이지 통과 보너스 20, 첫 측정 10)의 숫자.
  - 알림을 놓치면 그날 다시 보내지 않는 "하루 한 번" 해석이 맞는지.
