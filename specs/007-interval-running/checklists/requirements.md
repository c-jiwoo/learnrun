> 폐기(2026-11-05): 007 인터벌 러닝은 앱·워치·서버에서 제거한다. 아래 내용은 이전 설계 참고용이며 구현 기준으로 쓰지 않는다. 현재 기준은 [폐기 결정](../spec.md)을 따른다.

# Specification Quality Checklist: 인터벌 러닝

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

- Items marked incomplete require spec updates before `/speckit-clarify` or `/speckit-plan`
- /speckit-clarify에서 확인할 만한 초안: (1) 기본 구성(워밍업 5분, 1분+2분 6회, 쿨다운 3분)과 빠른 구간 목표 폭(30초/km 빠르게), (2) 완료 기준과 판정 제외 상한인 50%, (3) 심박 달성률을 페이스 달성률·통과에 넣지 않고 참고값으로만 둘지.
- [x] 004와 동일하게 기본 배치와 관계없이 기록 유지 선택 시 인터벌을 허용하고, 기록 도전 선택 상태에서는 인터벌을 적용하지 않는다.
- [x] 기록 도전이 기본인 러닝에서 기록 유지로 변경한 뒤 인터벌을 선택하는 사례와, 다시 기록 도전으로 변경하면 인터벌을 해제하는 사례를 명시했다.
- [x] 인터벌 취소 후 일반 기록 도전으로 전환하는 시작 전 선택을 시나리오와 FR-007에 명시했다.
- [x] 완료 시 기록 유지 1회 인정과 XP·연속 기록 대상 포함을 유지하고, 인터벌 자체 통과는 승급이 아님을 FR-019에 명시했다.
