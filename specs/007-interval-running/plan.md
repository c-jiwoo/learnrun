> 폐기(2026-11-05): 007 인터벌 러닝은 앱·워치·서버에서 제거한다. 아래 내용은 이전 설계 참고용이며 구현 기준으로 쓰지 않는다. 현재 기준은 [폐기 결정](spec.md)을 따른다.

# Implementation Plan: 인터벌 러닝

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/007-interval-running/spec.md`(점수·별 삭제, 통과는 빠른 구간 평균 달성률 70%, 인터벌 구성은 005 시작 화면 안의 구역)

## Summary

007은 006 러닝 엔진 위에서 도는 인터벌 정책이다. 시작 전에는 004가 정한 종류·선택 스테이지와 001 프로필·스테이지 값으로 구간 구성(워밍업 5분, 1분 빠르게 + 2분 천천히 6회, 쿨다운 3분)을 만들어 005 시작 화면의 인터벌 구역에 보여 준다. 달리는 중에는 006의 `RunPolicy` 확장점으로 이동 시간 기준 구간 타이머를 돌리고, 구간마다 목표 페이스 범위를 006 페이스 안내에 넘기고, 전환 10초 전 예고와 전환 안내를 006 음성 큐에 요청한다. 008 피로·과강도 신호로 다음 빠른 구간 목표를 늦추거나 바로 회복 구간으로 바꾼다. 끝나면 구간별 목표 범위 머문 시간 비율, 빠른·회복 평균 달성률, 완료·통과를 계산해 001 `intervals`와 인터벌 요약으로 남기고, 009 결과 화면의 인터벌 섹션에 보여 준다.

구성·판정 규칙은 순수 Kotlin(`core/domain/interval`)으로 두어 샘플만으로 재계산할 수 있게 한다. 화면 조각(005 구역, 006 패널, 009 섹션)은 `feature/interval`에 두고 앱이 각 화면의 slot에 꽂는다.

## Technical Context

**Language/Version**: 001 결정 그대로. [001 plan](../001-foundation/plan.md) 참고.

**Primary Dependencies**: 001 공통 스택. 실행은 006 [run-session.md](../006-run-tracking-coach/contracts/run-session.md)의 `RunPolicy`(시작 저장 `initialRecord` 포함)·`RunSessionReader`, 음성은 006 [voice-guidance.md](../006-run-tracking-coach/contracts/voice-guidance.md), 피로 신호는 008의 실시간 신호(008 FR-026)를 006 엔진이 구독해 `onExternalSignal`로 넘겨 준 값, 최대 심박·심박 구간은 013(FR-031)의 값을 쓴다. 새 라이브러리는 없다.

**Storage**: 001 Room `run_intervals`(= `RunRecord.intervals`)에 구간 계획과 결과를 쓴다. 구성 종류·출처·판정 요약·조정 내역은 001 계약 1.1.0 필드 `tracking.intervalSummary`(Room `run_interval_summaries`·`run_interval_adjustments`)에 둔다([data-model.md](data-model.md)). 계획 `intervals`와 `intervalSummary` 구성 정보는 시작 때 `IntervalPolicy.initialRecord`가 돌려주고 006이 run 생성과 같은 트랜잭션에 저장한다. 달리는 중 구간 위치는 006 `run_sessions.policyState`에 저장해 복구한다.

**Testing**: 001 테스트 스택. 구성·판정은 JUnit5 표 기반 테스트, 정책은 006 fake 엔진 tick으로 coroutines-test, 화면 조각은 Compose UI test, 전환 시각은 에뮬레이터 GPX 재생과 실기기 녹음([quickstart.md](quickstart.md)).

**Target Platform**: Android phone. 인터벌은 휴대폰만·휴대폰+워치에서만 한다. 워치만은 005·013에서 막는다.

**Project Type**: 001 monorepo의 `android/core/domain/interval` + `android/feature/interval`. 서버 엔드포인트 추가 없음.

**Performance Goals**:
- 구간 전환 안내가 전환 시각 ±2초 안에 재생되는 비율 95% 이상(SC-001). 정책이 `wakeAtMovingMs`로 전환 시점을 엔진에 예약하고, 전환 안내는 006 큐에서 낮은 우선순위 발화를 끊는다.
- 과강도 신호 수신 뒤 회복 구간 전환 1초 이내(SC-005의 10초 중 008 판정 시간을 뺀 몫)
- 정책 `onTick` 1회 1ms 이하(1초 tick + 예약 tick)
- 구간 판정·요약 계산은 종료 시 100ms 이하, 심박 보충 재계산도 같은 함수 사용

**Constraints**: 006 엔진 규칙(위치·자동 일시정지·음성·음악 낮추기)을 그대로 쓴다. 통과는 빠른 구간 평균 달성률만으로 정하고 점수·별은 두지 않는다. 심박 달성률·케이던스 무효는 통과에 영향을 주지 않는다. 인터벌 자체 통과는 스테이지 승급에 쓰지 않는다(FR-019, 004 FR-025). 인터벌 전체의 `inRangeTimeRatio`는 null이다(001).

**Scale/Scope**: User Story 4개, FR-001~028, SC-001~007. 기본 구성 14구간(워밍업 1, 빠른 6, 회복 6, 쿨다운 1), 총 26분. 사용자가 구성을 바꾸는 기능은 범위 밖이다.

## Constitution Check

헌법 1.0.0 기준. 조사 전·설계 후 모두 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan 산출물, 007 spec과 관련 spec(004·005·006·008·009·013)을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 007 spec의 plan 단계다. 코드·Jira는 바꾸지 않는다. spec 간 어긋남은 research에 임시 기본값으로 두고 보고했다. |
| III. 브랜치·통합 | PASS | PASS | 작업 브랜치 `docs/S15P31E104-73`. 통합 전 `origin/dev` 병합은 MR 단계에서 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 지시를 따른다. 구현 MR 규칙은 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 식별자는 영어로 쓴다. |
| 산출물 위치·범위 | PASS | PASS | `specs/007-interval-running/` 안에만 썼다. 001 계약 1.1.0 필드를 참조하고 001 파일은 고치지 않았다([006 run-record-output.md](../006-run-tracking-coach/contracts/run-record-output.md)). |
| 001·006 결정 재사용 | PASS | PASS | 스택·저장·엔진·음성 큐를 다시 정하지 않고 확장점만 구현한다. |

위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/007-interval-running/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── interval-plan.md      # 004·005 입력, 005 구역, 006 시작 요청
│   └── interval-result.md    # 구간 결과·요약 출력 (004·008·009·012·013 사용)
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/interval/
│   ├── IntervalPlan.kt              # 구성·구간 타입
│   ├── IntervalPlanner.kt           # 기본·걷기달리기 구성, 목표 페이스·심박 구간
│   ├── IntervalPolicy.kt            # 006 RunPolicy 구현(initialRecord·구간 타이머·안내·조정)
│   ├── IntervalSegmentsReader.kt    # 현재 구간 StateFlow 인터페이스(008이 구독)
│   ├── IntervalPhrases.kt           # 007 문구 키를 001 PhraseRegistry에 등록
│   ├── SegmentJudge.kt              # 구간별 범위 비율·판정 제외
│   ├── IntervalSummaryCalculator.kt # 평균 달성률·완료·통과
│   └── IntervalRuleConfig.kt        # 초안 값 묶음, ruleVersion interval-1
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/interval/
│   └── IntervalSamples.kt           # 구간 샘플 기록·008 신호 주입
└── feature/interval/src/
    ├── main/kotlin/com/learnrun/feature/interval/
    │   ├── plan/IntervalPlanSection.kt      # 005 시작 화면 인터벌 구역 slot에 들어가는 구성 표시
    │   ├── run/IntervalRunPanel.kt          # 006 러닝 화면 구간 표시
    │   ├── run/IntervalSegmentsTracker.kt   # IntervalSegmentsReader 구현(006 snapshot의 IntervalView로 갱신)
    │   ├── result/IntervalResultSection.kt  # 009 결과 화면 인터벌 섹션
    │   ├── IntervalHeartRateRecalculator.kt # 013 심박 보충 뒤 재계산
    │   └── di/IntervalModule.kt             # RunPolicy @IntoMap(INTERVAL)
    ├── test/
    └── androidTest/
```

**Structure Decision**: `feature/interval`은 다른 feature 모듈에 의존하지 않는다. 005·006·009 화면은 각각 slot 파라미터를 두고 `app` 모듈 내비게이션이 `IntervalPlanSection`·`IntervalRunPanel`·`IntervalResultSection`을 꽂는다. 007은 `IntervalPlanner`·`IntervalPolicy`·화면 조각을 제공하고, 시작 버튼 연결(005 ViewModel이 plan을 만들고 `RunStartRequest`에 `IntervalPlan`·`INTERVAL` 정책을 넣는 일)은 005가 한다. 실제 006 엔진과 묶는 통합 테스트는 `app` 모듈 androidTest에 둔다. 008은 `IntervalSegmentsReader.current`를 구독해 구간 경계를 얻고, 006은 경계를 따로 밀어 주지 않는다. 엔진은 Hilt `Map<RunPolicyKey, RunPolicy>`에서 `INTERVAL` 정책을 찾는다. 판정은 `core/domain`이라 009 서버 재계산이 필요해지면 같은 규칙을 fixture로 맞춘다.
