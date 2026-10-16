# Specification Quality Checklist: 스테이지·유닛 진행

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

- 기능 명세의 범위(시간 1~2분, 거리 0.2~0.5km, 기록 1~2분) 안에서 증가분 초안 값을 골랐고, 체중 줄이기 축의 증가 규칙·인터벌 비율·윗 스테이지 도전 기준·"다시 하기" 해석은 명세에 없어 초안으로 정해 Assumptions에 적었다. 점수·통과(009)와 XP(012)는 읽기만 하고 다시 계산하지 않는다(FR-011, FR-016).
- `/speckit-clarify`에서 먼저 확인할 것: (1) 윗 스테이지 도전의 대상이 "다음 주 스테이지보다 한 칸 위"(N+2)가 맞는지, 통과 시 어느 단계로 올리는지(FR-020·FR-021), (2) "다시 하기"가 같은 주 안의 재도전까지 뜻하는지(FR-015), (3) 첫 스테이지 주를 확정한 날이 속한 주로 시작할지 다음 주 월요일로 할지(FR-005).
