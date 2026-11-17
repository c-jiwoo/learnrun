# Implementation Plan: AI 한 줄 피드백

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/010-ai-feedback/spec.md`. 공통 기술·엔티티·동의 모델은 [001 plan](../001-foundation/plan.md)을 따른다.

## Summary

러닝 기록의 `report` 영역(009)이 서버에 반영되면 커밋 뒤 이벤트를 받아 새 트랜잭션에서 피드백 요청 행을 runId당 하나 만든다. 비동기 worker가 동의를 다시 확인한 뒤 허용 항목만 담은 `FeedbackInput`을 `FeedbackProvider` port로 보낸다. 운영 provider는 GMS adapter(OpenAI Responses API 형식, research R10), 개발·테스트는 fake provider다. 돌아온 문장은 길이·한국어·코치 규칙(001 FR-023/024)·입력에 없는 숫자·009 고칠 점/추천과의 행동 일치를 서버가 검사하고, 하나라도 어긋나면 버린 뒤 상태만 남긴다. 앱은 결과 화면이 떠 있는 동안 짧은 polling으로 결과를 받아 Room에 저장하고, 009 결과 화면의 AI 자리와 011 상세가 Room을 읽는다. 측정(003) run은 결과 화면에 AI 자리가 없어 결과 화면 polling·진입 기록을 만들지 않고 011 상세에서만 문장을 보여 준다(spec Clarifications 2026-10-30, research R7). 결과 화면에 들어온 뒤 15초 안에 받은 문장만 결과 화면에 보이고(기다리는 동안 고정 높이 로딩 표시, 15초가 지나거나 실패하면 오류 문구 없이 자리를 접음), 늦은 문장은 011에서만 보인다. 동의를 철회하면 24시간 안에 그 사용자의 입력 요약·응답 원문을 지운다(spec Clarifications 2026-10-22). 결과 화면 진입·노출 시각은 outbox로 올려 SC-001(진입부터 문장 표시까지)을 서버에서 계산한다. "도움이 됐어요" 버튼과 SC-007은 2026-11-17에 없앴다(research R13 변경).

## Technical Context

**Language/Version**: 001과 같다. 앱 Kotlin + Jetpack Compose, 서버 Java 21 + Spring Boot 3.5.x(Lombok, DTO는 `record`).

**Primary Dependencies**: 001 스택 그대로. `FeedbackProvider` port는 001 계약 1.1.0이 선언만 하고 시그니처(`ProviderOutcome generate(ProviderRequest request)`, 동기 호출)는 [contracts/feedback-provider.md](contracts/feedback-provider.md)를 따른다. 구현(GMS adapter·`FakeFeedbackProvider`), 동의 판정 `ConsentGate`, provider 선택 설정 키 `feedback.provider`는 010이 만들고 001은 만들지 않는다. GMS adapter는 JDK HttpClient를 직접 사용한다. 응답 본문 수신까지 한 future로 기다리고 hard timeout 때 취소하기 위해 별도 RestClient 래퍼를 두지 않는다. 동시 실행·호출 간격 대기도 같은 시간 예산에 포함한다. 비동기 처리는 별도 broker 없이 PostgreSQL 작업 표 + `@Scheduled` poller + after-commit 즉시 실행이다. 앱은 001의 Retrofit·Room·WorkManager outbox를 쓴다. 서버 문장 검사는 `shared/coach/coach-rules.json`을 읽는 `CoachRuleCheck`가 담당한다. 앱 `CoachPhraseRuleChecker`와 별도 구현이다. 두 구현은 통합하지 않고 같은 규칙 원본과 공용 사례 `shared/coach/coach-phrase-cases.json`으로 판정 일치를 확인한다(S15P31E104-280, research R6 결정 참고).

**Storage**: PostgreSQL `feedback_requests`(운영 기록, 90일 뒤 또는 동의 철회 후 24시간 안에 입력 요약·응답 원문 삭제), `feedback_results`(사용자에게 보이는 문장·상태, 기록과 함께 보관), `feedback_reactions`, `feedback_review_samples`, `feedback_settings`(일시 중지 플래그). 앱 Room `feedback_results`, `feedback_reactions` + 001 outbox. 상세는 [data-model.md](data-model.md).

**Testing**: 001 테스트 스택. `FakeFeedbackProvider`로 정상·지연·오류·검사 탈락 응답을 재현한다. `FeedbackInput` 직렬화 결과의 key 목록을 허용 목록과 비교하는 계약 테스트, 출력 검사기 표본 테스트, Testcontainers로 runId 유일성·동시 trigger·worker lease 복구를 검증한다.

**Target Platform**: 서버 Linux/JDK 21. 앱은 001과 같다(phone만, watch는 피드백을 표시하지 않는다).

**Project Type**: Android phone + REST API. `feature/feedback`은 009·011 화면에 끼우는 AI 자리 컴포넌트와 polling·반응 처리만 갖고 화면 자체는 009·011이 소유한다.

**Performance Goals**: SC-001 동의 사용자의 90% 이상이 결과 화면 진입부터 15초 안에 문장을 본다. 이 지표는 앱이 남긴 `resultOpenedAt`과 `shownOnResultAt`의 차이로 잰다. 결과 화면 표시 여부(`displayOnResult`)는 이와 별개로 서버가 첫 외부 요청 시각부터 생성 완료까지 15초 이내인지로 한 번 정한다([research.md](research.md) R7). 서버 반영 지연과 worker 대기는 원인 분석용 보조 지표로 따로 본다. worker 대기 시간 p95 1초 이내.

**Constraints**: 외부 LLM 호출은 서버에서만(001 research 7). 동의는 run 시작 snapshot의 `aiConsentId` + 서버 이력 + 현재 문구 버전으로 판정하고 GMS 전송 직전에 한 번 더 확인한다. FR-007/001 FR-017에 따라 좌표·경로·이름·닉네임·연락처·계정 식별자·날짜를 담을 필드를 `FeedbackInput`에 두지 않는다. 시각은 러닝 시작 기준 offset으로만 보낸다. 실제 GMS 호출은 모델·endpoint·rate limit·보관 정책·국외 처리 확인 전까지 꺼 둔다([research.md](research.md) R10).

**Scale/Scope**: User Story 4개, FR-001~024, SC-001~008. 단일 서버·단일 DB에서 worker 동시 실행 수와 초당 호출 수를 설정으로 제한한다. 시점 비교 코칭, 음성 재생, 자체 모델은 범위 밖이다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan 산출물, 010 spec·checklist, 연관 001·008·009·011 spec을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 010 spec의 plan 단계다. 코드·Jira는 변경하지 않는다. spec 해석이 필요한 곳은 research에 결정으로 남기고, 분석에서 어긋난 spec 문구(FR-015 재시도 대상, SC-001 측정 구간, US3-1)는 spec에 반영했다. |
| III. 브랜치·통합 | PASS | PASS | 001과 같은 작업 브랜치 `docs/S15P31E104-73`에서 문서만 추가한다. git 쓰기는 하지 않는다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR 지시(001 research 10)를 따른다. 구현 phase별 규칙은 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum은 English 식별자. |
| 산출물 위치·범위 | PASS | PASS | `specs/010-ai-feedback/` 안에만 썼다. 001 schema는 상대 `$ref`로 재사용하고 다시 정의하지 않았다. |
| 공통 계약·검증 | PASS | PASS | 동의·RunRecord(001 계약 1.1.0의 `Report.improvement`, `Tracking.fatigueEvaluation`, `CheckIn.painAreas`)·코치 규칙은 001을 참조한다. `FeedbackProvider`는 001이 port만 선언하고 시그니처·구현은 010이 정한다. 초안 값과 확인 필요 항목은 research에 임시 기본값을 두었다. |

## Project Structure

### Documentation (this feature)

```text
specs/010-ai-feedback/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── openapi.yaml               # 앱·운영자 endpoint
│   ├── feedback-provider.md       # provider 중립 port 계약(GMS adapter 포함)
│   └── android-interfaces.md      # 009·011이 쓰는 Android 계약
└── checklists/requirements.md
```

### Source Code (repository root)

001의 monorepo 설계 안에서 010이 추가하는 경로다. 이번 작업에서는 생성하지 않는다.

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/feedback/
│   ├── FeedbackRepository.kt        # 001 port 확장: observe·request·startResultPolling·markResultOpened·markShownOnResult·markHelpful·syncChanges
│   └── FeedbackView.kt              # 상태·문장·displayOnResult
├── core/data/src/main/kotlin/com/learnrun/core/data/feedback/
│   ├── FeedbackDao.kt / FeedbackEntity.kt / FeedbackReactionEntity.kt
│   ├── FeedbackApi.kt               # Retrofit
│   ├── FeedbackPoller.kt            # 결과 화면용 짧은 polling
│   └── DefaultFeedbackRepository.kt
├── core/fixtures/.../feedback/FakeFeedbackApi.kt
└── feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/
    ├── AiFeedbackSlot.kt            # 009 결과 화면 자리(문장·동의 안내). "도움이 됐어요"는 2026-11-17 삭제
    ├── AiFeedbackDetailSection.kt   # 011 상세 자리
    └── AiFeedbackSlotViewModel.kt
server/src/main/java/com/learnrun/feedback/
├── api/                             # /me/runs/{runId}/feedback, /me/feedback
├── admin/                           # 표본 추출·감춤·일시 중지
├── application/
│   ├── FeedbackTrigger.java           # report 커밋 뒤 새 트랜잭션에서 요청 행 생성
│   ├── FeedbackWorker.java            # lease·재시도·deadline
│   └── ConsentGate.java               # 001 consent 이력으로 판정(010 소유)
├── input/FeedbackInputAssembler.java  # 허용 항목만 조립
├── prompt/PromptTemplateRegistry.java
├── validation/                      # Length·Language·CoachRule·Number·Action 검사
├── port/FeedbackProvider.java         # 001이 선언(시그니처는 contracts/feedback-provider.md). 010은 다시 만들지 않는다
├── adapter/FeedbackProviderConfig.java # `feedback.provider` 선택
├── adapter/gms/GmsFeedbackProvider.java
├── adapter/fake/FakeFeedbackProvider.java
└── retention/FeedbackRetentionJob.java
server/src/main/resources/
├── feedback/prompts/feedback-v1/{system.txt,user.txt}
├── feedback/action-lexicon-v1.json
├── feedback/input-items-v1.json     # 동의 문구와 맞추는 입력 항목 목록
└── db/migration/V24__feedback.sql
server/src/test/java/com/learnrun/feedback/   # 단위·Testcontainers·계약
```

**Structure Decision**: 피드백 생성·검사·보관은 전부 서버 `feedback` package에 둔다. 앱은 runId로 상태를 조회하고 반응만 올린다. 화면 배치는 009·011이 소유하고 010은 끼워 넣는 컴포넌트와 Room 데이터를 제공한다. 서버 없이(fakeDebug) 개발할 때는 `FakeFeedbackApi`가 같은 상태 전이를 흉내 낸다. 실제 동의 집행·입력 제한·GMS 호출은 서버가 있어야 검증된다.

## Complexity Tracking

헌법 위반이 없어 비워 둔다.
