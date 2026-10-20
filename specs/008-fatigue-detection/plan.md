# Implementation Plan: 피로·과강도 감지와 상태 맞춤 코칭

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/008-fatigue-detection/spec.md`(2026-10-16 작성, 2026-10-19 004 정리 반영본)

## Summary

달리는 중 휴대폰이 받는 페이스·GAP·케이던스·일시정지·체크인과 워치 심박으로 피로·과강도 신호를 판정하고, 판정 결과에 맞춰 006 `VoiceGuidance`에 안내를 요청한다. 008은 006 `RunSessionReader.samples`(1Hz)를 구독해 5초 프레임으로 묶고, 휴대폰의 `core/domain` 순수 Kotlin 규칙 엔진이 5초마다 판정한다. 같은 엔진에 저장된 기록을 시간순으로 넣으면 달리는 중과 같은 결과가 나온다. 이 성질로 샘플 기록만으로 US1~US3을 검증하고, "워치만" 기록도 휴대폰으로 넘어온 뒤 같은 엔진으로 판정한다.

신호는 001 `RunRecord.fatigueSignals`에 쓰고, 실제로 재생된 안내는 006이 `voiceLogs`에 남긴다. 신호 이벤트는 `SharedFlow<FatigueSignal>`로 공개해 006 정책·007이 구독한다. 달리기가 끝나면 009 `FinalizeRunResultUseCase`가 부르는 `FatigueFinalizer.finish(runId)`가 디커플링·드리프트·과강도 누적 시간과 "판정하지 않은 이유"를 계산해 001 1.1.0 `Tracking.fatigueEvaluation`에 쓰고, 009 피로 구간 섹션과 고칠 점에 넘긴다. 초안 값은 버전이 붙은 판정 기준 세트(`shared/rules/fatigue-rules.json`)로 관리하고 기록마다 버전을 남긴다. 서버에 새 API는 없다.

## Technical Context

**Language/Version**: 001 [plan.md](../001-foundation/plan.md)를 따른다(Kotlin 2.2.20, JDK 21, Android minSdk 28). 판정 엔진은 Android 의존성 없는 순수 Kotlin이다.

**Primary Dependencies**: 001 공통 스택(Hilt, Coroutines/Flow, Room). 추가 라이브러리는 없다. `FatigueSession`은 006 `RunSessionReader`(samples·events·snapshot)와 007 `IntervalSegmentsReader.current`를 구독하고, 음성·메트로놈은 006 `VoiceGuidance`·`MetronomeRequests`로만 요청한다. 1분 창 페이스는 009 `MinutePaceSeries`, GAP은 006 `LiveGap`·`GapCalculator`를 쓴다. 문구 검사는 001 `CoachPhraseRuleChecker`를 쓴다.

**Storage**: 001 `RunRecord.fatigueSignals`(Room `run_signals`)와 001 계약 1.1.0 `Tracking.fatigueEvaluation`(기록 단위 판정 요약: 판정 여부·이유·기준 버전·디커플링·과강도 누적). `voiceLogs`는 006이 쓴다([data-model.md](data-model.md)).

**Testing**: JUnit5 순수 단위 테스트(프레임 조립·엔진·코칭 정책), 001 `SampleRunGenerator` + 008 추가 시나리오로 재생 테스트, Turbine으로 `FatigueSession` Flow 검증, fake `VoiceGuidance`의 재생 시각으로 SC-002(신호 → 실제 재생 10초) 측정, 코치 규칙 checker로 전체 문구 검사. SC-001 정확도는 팀 라벨 샘플 40개 평가 스크립트로 잰다([quickstart.md](quickstart.md)).

**Target Platform**: Android phone(001 범위). watch는 판정하지 않고 심박·케이던스만 보낸다(013).

**Project Type**: 001 monorepo의 `core/domain/fatigue` + `feature/fatigue`.

**Performance Goals**: 신호 판정 → 006 실제 재생 시작 10초 이내(SC-002). 5초 주기 평가 한 번에 1ms 수준(최근 10분 창만 유지)으로 배터리 영향이 없어야 한다.

**Constraints**: 오프라인에서 동작, 의료 판단 표현 금지(SC-003), 자동 일시정지·시작 후 3분 신호 0건(SC-007), 판정 기준 버전 고정·재판정 없음.

**Scale/Scope**: 4개 User Story, FR-001~031, SC-001~007. 2시간 기록까지 같은 성능으로 재생한다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 008·006·007·009·013 spec을 읽었다. Cushion 라이브러리 지정은 없다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 008 spec의 plan 단계다. 코드·Jira는 바꾸지 않는다. 2026-10-19 분석 결과로 spec 문구를 고쳤고 맞춘 내용은 [research.md](research.md) 13절에 남겼다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks` 확인. 통합 전 `origin/dev` 병합은 MR 단계에서 한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 지시를 따른다. 구현 MR 단위는 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·키는 English 식별자다. |
| 산출물 위치·범위 | PASS | PASS | `specs/008-fatigue-detection/` 안에만 썼다. 001 엔티티는 참조만 하고 다시 정의하지 않는다. |

`.specify/extensions.yml`이 없어 전후 hook은 없다. 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/008-fatigue-detection/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── live-coaching.md        # 006·007·009와 주고받는 달리는 중 입력·신호·안내 요청·마감
│   └── fatigue-section.md      # 009 피로 구간 섹션·고칠 점에 넘기는 값
├── tasks.md
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/
├── FatigueRuleSet.kt            # 판정 기준 세트(버전·초안 값), JSON에서 생성
├── FatigueInputs.kt             # LiveRunFrame, FatigueContext(체크인·지난 달리기·경험·나이)
├── FatigueContracts.kt          # FatigueSignalSource(events SharedFlow), FatigueFinalizer port, CoachingDecision
├── input/LiveFrameAssembler.kt  # 006 1Hz RunSample → 5초 LiveRunFrame
├── input/RecordFrameSource.kt   # 저장 기록 → 같은 5초 프레임(segments·pauses·intervals)
├── baseline/BaselineTracker.kt  # 시작 후 3분 제외, 다음 5분 초반 기준
├── window/MinuteMetricWindows.kt # 009 MinutePaceSeries 창에 케이던스·심박 평균을 붙임
├── detect/CadenceDropDetector.kt
├── detect/PaceInstabilityDetector.kt
├── detect/OverloadDetector.kt   # 심박 상한·끊김 30초·드문 샘플 제외
├── detect/PersistenceGate.kt    # 지속 시간·30초 급변 무시·민감 기준·GAP 없음 2배
├── FatigueEngine.kt             # step(frame) → SignalUpdate, 재생·실시간 공용
├── coaching/CoachingPolicy.kt   # 우선순위·90초 간격·3회 상한·걷기 권유·멈춤 1회
├── finalize/FatigueFinalCalculator.kt # 디커플링·드리프트·과강도 누적·미판정 사유(순수 함수)
├── FatiguePhrases.kt            # 008 phraseKey·섹션 문구 PhraseSource. 001 CoachPhraseSources.ALL에 등록
└── report/FatigueSectionMapper.kt # 009 섹션·고칠 점 값
android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/
├── FatigueSession.kt            # 006 RunSessionReader·007 IntervalSegmentsReader 구독, 5초 tick, VoiceGuidance 요청
├── FatigueSignalFeed.kt         # FatigueSignalSource 구현: events SharedFlow + observe StateFlow
├── FatigueContextLoader.kt      # 체크인·직전 체감·직전 통과·경험·생년
├── FatigueFinalizerImpl.kt      # 009가 부르는 finish(runId): 닫기·확정·저장, "워치만" 재생
├── HeartRateBackfillListener.kt # 013 심박 채움 뒤 심박 항목만 다시 계산
└── di/FatigueModule.kt
android/core/data/src/main/kotlin/com/learnrun/core/data/fatigue/
└── FatigueEvaluationRepository.kt # 001 1.1.0 tracking.fatigueEvaluation 읽기·쓰기
android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/
└── FatigueScenarios.kt          # US1~US4 재생 시나리오
android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/   # 엔진·정책 단위 테스트
android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/   # 세션·feed 테스트
shared/rules/fatigue-rules.json  # 초안 값 원본, phone 빌드 때 FatigueRuleSet 생성
```

**Structure Decision**: 규칙은 모두 `core/domain/fatigue`에 순수 함수·상태 객체로 두고, Android 생명주기·DI·저장 호출은 `feature/fatigue`가 맡는다. `feature/fatigue`는 `core/domain`에 있는 006 `RunSessionReader`·`VoiceGuidance`·`MetronomeRequests`, 007 `IntervalSegmentsReader`, 009 `MinutePaceSeries`만 알고 `feature/tracking`·`feature/interval`·`feature/report`를 직접 import하지 않는다([contracts/live-coaching.md](contracts/live-coaching.md)). 006 엔진은 `core/domain`의 `FatigueSignalSource.events`를 구독한다. 화면은 없다. 피로 구간 UI는 009 `feature/report`가 [contracts/fatigue-section.md](contracts/fatigue-section.md)의 모델을 그린다. 서버는 `tracking` 영역의 `fatigueSignals`·`voiceLogs`를 001 계약대로 저장·검증만 하고 판정하지 않는다.
