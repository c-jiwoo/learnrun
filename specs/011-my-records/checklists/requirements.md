# Specification Quality Checklist: 나의 기록

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-10-16
**Updated**: 2026-10-19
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

## Feature-specific Review

- [x] Preserve existing FR-001 through FR-033 IDs and append FR-034 through FR-039 for record details, follow-up input, and synchronization.
- [x] Separate weekly progress from difficulty and define how lower-stage, interval, additional, and assessment runs are counted.
- [x] Define the seven-day window, moving time, aggregate pace, cadence weighting, missing values, and complete 1km splits.
- [x] Cover historical goals, stages, calendar membership, calories, delayed uploads, and duplicate records.
- [x] Link later RPE input, delayed AI feedback, XP, and streak displays to their owning specifications.
- [x] Define monthly 4×4 album pages, month navigation, more than 16 running days, and multiple runs per day (DEC-011-01).
- [x] Separate measured finish times from estimated assessment results (DEC-011-02).
- [x] Separate assessment duration from challenge moving time; compare assessment durations only within the same stored measurement configuration (DEC-011-04).
- [x] Cover rest and resume, mixed walk/run assessments, single-point histories, missing measurement metadata, and unchanged score, promotion, and XP rules.
- [x] Define optional learning consent, collection start, reconsent, withdrawal, follow-up updates, deletion, and retention expiry (DEC-011-03).
- [x] Define original weight records, daily representative values, manual input, sources, missing values, and historical calorie preservation.
- [x] Correct the comparison example and define zero distance, equal distance, fallback selection, and rounding.
- [x] Provide success criteria and review inputs with expected results.
- [x] Record user decisions for album grouping, estimated results, and learning collection scope.
- [x] Update the directly related 001 record contract, 009 calorie rules, and 013 weight display scenario.
- [x] Integrate the dev versions containing MRs !4 and !7, retain the 001 consent and record contracts, and recheck the rules read by 011.
- [x] Align 001 stage terminology and the confirmed next-run reassessment timing in 002/003/004/005; preserve historical records and reached-stage numbering.
- [x] Integrate MR !9: keep 004 as the weekly-count source, use the stored promotion flag for XP bonuses, preserve the seven-day late-record rule and distinguish recommendation responses from actual choices.
- [x] Preserve existing MET/65kg estimation and draft comparison/weight-guidance values; record the two-year retention decision and sensitive-data learning consent requirements without adding new calculation or reward policies.

- [x] Apply uninterrupted completion only to the time axis and retain total moving time and the existing assessment/interval rules (DEC-011-06).

## Notes

- !9 병합본 `12aefef`를 반영하고 원복 후 남긴 변경을 다시 대조했다. 단순 텍스트 충돌뿐 아니라 요구사항 번호·판정 원본·추천 응답·실제 선택·지연 전송·보상 조건을 확인했다. 앱·실기기 시험 결과를 뜻하지 않는다.
- !9의 006 FR-037은 기록 식별·시작 조건 계약으로 보존했다. 우리 쪽 이어 달리는 시간 달성 기준은 FR-038로 옮겼고 001·004·009·011·013의 참조를 맞췄다. 연속 기준은 해당 축에만 적용하며 다른 목표·전체 이동 시간·003 측정·007 인터벌 규칙은 유지한다.
- 재측정은 사용자 확정대로 선택 후 다음 스테이지 달리기 출발부터 적용한다. !9에 남은 다음 주 월요일 초안과 구분해 001·002·003·004·005를 맞췄다. 일반 목표·주간 빈도 변경 시점은 !9의 기존 규칙을 보존한다.
- 주간 완료 수는 004 값 하나를 011·012가 함께 읽는다. 완료 XP와 승급 반영 통과 보너스, 7일 이내 지연 기록의 연속 기록 복구, 알림 초기 꺼짐·사용자 설정·발송 생략은 !9 정책을 유지한다. 추천 응답을 다음 달리기 예약이나 자동 선택으로 바꾸지 않는다. 학습 기록도 009의 응답과 FR-039로 연결한 다음 기록의 실제 시작 선택을 구분한다.
- 009의 목표 거리 실측 기록·기록 줄이기 통과 조건과 011의 계산 중 표시를 보존했다. 범위 안 시간 비율과 통과·승급·XP를 같은 값으로 취급하지 않는다. 점수·별은 009에서 없앴다. 워치의 받은 선택·사다리 정보·고정 시작 조건도 함께 보존한다.
- 앞서 원복한 상세 MET 알고리즘·중복 칼로리 설명·다른 명세의 점검 설명은 다시 넣지 않았다. 기존 65kg 추정과 삭제 규칙을 유지하고 보관 기간만 최대 2년으로 확정했다. P2·P3 기능과 거리 비교 표는 유지하며 기본 품질 항목은 영어, 이 Notes는 한국어로 둔다.

- 문서 검증: !9 병합본 포함, 충돌 표시·중복 FR/SC 번호 없음, 기존 계약 37개 항목 보존, 명세 간 FR 참조 71개와 상대 링크를 확인했다. `git diff --check`를 통과했으며 실제 앱·실기기 시험은 수행하지 않았다.
