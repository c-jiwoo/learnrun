# Implementation Plan: AI 러닝 리포트 — 러닝 리포트와 주간 리포트

**Branch**: `018-ai-report/spec` | **Date**: 2026-11-05 | **Spec**: [spec.md](spec.md)

**Input**: `specs/018-ai-report/spec.md`. 공통 기술·동의 모델은 [001 plan](../001-foundation/plan.md), 피드백 생성 구조는 [010 plan](../010-ai-feedback/plan.md)을 따른다.

## Summary

010의 피드백 생성 경로(trigger → worker → `FeedbackProvider` → 검사 → `feedback_results`)는 그대로 두고 출력 형식만 바꾼다. 새 템플릿 `report-v1`이 "잘한 점 / 아쉬운 점 / 다음엔" 세 칸 JSON을 받고, 결과 행에 형식 버전(`SENTENCES_V1`|`SECTIONS_V1`)과 `sections`를 남긴다. 형식은 외부 호출 시점의 활성 템플릿으로 정하므로 배포 전 문장형 결과는 그대로 보이고, 배포 뒤 처리되는 요청은 세 칸이 된다. 검사는 010 검사기를 칸마다 걸고 칸 구성·한 문장·90자·"아쉬운 점" 모순·"잘한 점" 사실 검사를 더한다. 앱은 009 AI 카드와 011 상세에서 형식 버전을 보고 칸형·문장형을 그린다.

주간 리포트는 `com.learnrun.feedback.weekly`에 새로 둔다. 10분 주기 scheduler가 사용자 시간대(최근 run의 `zone_id`, 2026-11-05 확정) 기준 월요일 03:00부터 지난주 리포트 행을 사용자·주당 하나 만들고, 서버가 한 주 요약과 짚어보기 run을 계산해 저장한다. 동의가 유효하면 별도 worker가 허용 항목만 담은 `WeeklyReportInput`을 같은 GMS provider(별도 limiter bean)로 보내고, 섹션 구성·숫자 일치·비교·심박·계획 검사를 통과한 AI 글만 붙인다. 실패해도 수치 요약과 카드는 남는다. 매일 03:00 확인으로 주가 끝난 뒤 7일 안에 늦게 들어온 run이 있으면 한 번 다시 만들고, 리포트가 없던 주에 늦게 들어온 run은 다음 tick에 처음 만든다. 09:00 뒤에 만든 리포트의 AI 시도 마감은 만든 뒤 30분이다. 알림은 공용 push 경로(`FcmSender`·`PushMessage`)로 사용자 시간대 09:00(늦으면 즉시, 21:00 이후는 생략)에 한 번 보낸다. 설정은 001 프로필 선택 필드 `weeklyReportNotificationReceive`(001 공통 계약 1.5.0)다. 앱은 011에 주간 리포트 목록·상세를 두고 푸시 탭으로 상세를 연다.

**US7 추천 이유(2026-11-09 추가)**: 새 템플릿 `report-v2`가 세 칸 JSON에 `recommendationReason` 한 문장을 같이 받는다(요청 수 그대로). 입력에는 009 억제 사유 목록과 도전 기준 비율만 더한다(`input-items-v2`, 동의 문구 버전 유지). 이유는 세 칸 뒤 `RecommendationReasonValidator`로 따로 검사해 탈락해도 세 칸은 남긴다. 결과 행에 이유·이유 상태·이유를 만들 때 본 추천(`recommendation_basis`)을 남기고, 앱은 지금 추천과 같을 때만 009 추천 문구 아래 한 줄로 그린다. 결과 수준 안내(009 FR-044)는 T117~T121에서 `report-v3`로 더했다(입력 `input-items-v3`의 `levelGuidance`, 결과 basis의 `levelStageNumber`, Room 26, research R23). 목표를 못 채운 실패 러닝의 "아쉬운 점"은 T122~T124에서 `report-v4`·`validator-v5`로 고쳤다(research R24). 상세는 [research.md](research.md) R18~R22.

## Technical Context

**Language/Version**: 001·010과 같다. 앱 Kotlin + Jetpack Compose, 서버 Java 21 + Spring Boot 3.5.x(Lombok, DTO는 `record`).

**Primary Dependencies**: 010 `FeedbackProvider` port·`GmsFeedbackProvider`(OpenAI Responses API, `POST https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses`, dev 서버 모델 `gpt-6-luna`)·`FakeFeedbackProvider`·`ConsentGate`·검사기(`LanguageCheck`·`CoachRuleCheck`·`PainCauseCheck`·`NumberCheck`·`ActionCheck`). 공용 push 패키지의 `FcmSender`·`PushDeviceService`·`FirebaseFcmTransport`. 001 프로필 patch·outbox·`SyncCoordinator`. port 변경은 [contracts/feedback-provider.md](contracts/feedback-provider.md).

**Storage**: PostgreSQL V42 한 파일 — `feedback_results`에 `format_version`·`sections`, 새 표 `weekly_reports`·`weekly_report_requests`·`weekly_report_review_links`, `feedback_settings.weekly_generation_enabled`, 표본 `kind`, `user_profiles.weekly_report_notification_receive`. 앱 Room 20 → 21(AutoMigration). 상세는 [data-model.md](data-model.md).

**Testing**: 서버 JUnit + embedded PostgreSQL(010 통합 테스트와 같은 방식) + fake provider. 계약 테스트(주간 입력 key 집합·금지 패턴 0건), 검사기 표본 테스트, scheduler·worker·notifier 시계 고정 테스트. 앱 JVM 단위 테스트와 Robolectric Compose 테스트(`@Config(sdk = [36])`), core/data `testFake`·MockWebServer.

**Target Platform**: 서버 Linux/JDK 21. 앱 phone만(워치는 리포트를 표시하지 않는다).

**Project Type**: Android phone + REST API. 화면은 009(결과 AI 카드)·011(기록 상세·주간 리포트 목록/상세)·설정(app 모듈)이 소유하고, 018은 컴포넌트·데이터·서버를 더한다.

**Performance Goals**: SC-001 세 칸 리포트 결과 화면 진입부터 15초 안 90% 이상. 서버 생성 p90 10초 이내를 운영 전 조건으로 둔다. SC-002 주간 리포트 대상자 95%가 사용자 시간대 09:00까지 리포트(최소 수치 요약)를 본다.

**Constraints**: 외부 LLM 호출은 서버에서만. 주간 입력에 날짜·요일·run id·좌표·이름·닉네임·연락처·계정 식별자를 담을 필드가 없다. 동의 문구 버전은 올리지 않는다(FR-023). 외부 호출 직전 동의 재확인. 010 결과 화면 경로의 GMS limiter와 주간 limiter를 나눈다. 어드민 웹은 바꾸지 않는다(research R16).

**Scale/Scope**: User Story 7개, FR-001~042, SC-001~013(US7은 2026-11-09 추가, 결과 수준 안내 제외). 단일 서버·단일 DB. 주간 리포트 공유·반응·음성, 달 단위 리포트는 범위 밖.

## 지연 위험 (SC-001)

세 칸·칸당 90자로 출력이 010의 두 배 이상이고, `gpt-6-luna`는 추론 토큰이 응답 시간을 좌우한다. 15초 한도 안에 드는지 spec Assumptions대로 실측 절차를 정했다([research.md](research.md) R14, 2026-11-05 결정).

- US1 구현(T021~T029)이 끝나면 quickstart Q1로 로컬 서버에 실제 GMS를 연결해 20회 불러 `latency_ms` p50·p90을 잰다(T030). 서버 처리 p90 10초 이내일 때만 기본값을 `report-v1`로 바꾼다(T031). dev 배포 뒤 T097에서 한 번 더 잰다.
- 넘으면 한도(15초)가 아니라 출력을 줄인다: 칸당 90자 → 60자(설정) → 프롬프트 지시 축약 → `reasoning-effort=low`(설정, 기본 비움).
- US1 배포 뒤 SC-001 지표 SQL(010 `metrics.sql`의 `shownOnResultAt - resultOpenedAt`)로 실제 비율을 다시 본다.

## Constitution Check

헌법 1.0.0 기준이다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, `DESIGN.md`, 018 spec, 010 plan 산출물, 014 fcm-messages, dev 코드(feedback·friends/push·profile·Android feedback/report/records/settings/push)를 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | spec 브랜치의 plan 단계다. 코드·Jira는 건드리지 않는다. spec 해석이 필요한 곳(사용자 시간대 출처, 늦은 run 판정 기준)은 research 결정으로 남겼고, 사용자 시간대·동의 문구 버전 유지·FCM 재사용·어드민 웹 미변경·`report-v1` 전환 조건은 2026-11-05 확정했다. |
| III. 브랜치·통합 | PASS | PASS | `018-ai-report/spec`에서 문서만 커밋한다. push하지 않는다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | tasks phase마다 MR 하나로 나눌 수 있게 했고, phase 제목에 Jira 키 자리를 비워 둔다(`/speckit-jira`가 채운다). |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum은 영어 식별자. |
| 산출물 위치·범위 | PASS | PASS | `specs/018-ai-report/` 안에만 썼다. 010 계약은 `$ref`로 재사용했다. 001 spec FR-031 표와 `docs/design/screens.md` 수정은 tasks에 넣었다. |
| 화면 규칙 | PASS | PASS | 주간 리포트 화면은 시안이 없어 designsystem 컴포넌트와 `LearnRunTheme` 토큰만 쓰고, 없는 "새 리포트" 표시는 designsystem에 먼저 추가한다. screens.md에 "시안 없음"을 적는 task를 넣었다. |

## Project Structure

### Documentation (this feature)

```text
specs/018-ai-report/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── openapi.yaml               # 010 API 변경분과 /me/weekly-reports
│   ├── feedback-provider.md       # port 1.1.0: 형식·프롬프트·검사 사유
│   └── android-interfaces.md      # 앱 도메인·푸시 payload
└── checklists/requirements.md
```

### Source Code (repository root)

```text
server/src/main/java/com/learnrun/
├── feedback/
│   ├── port/{ResponseFormat,RenderedPrompt,ProviderOutput}.java    # 형식 3종, maxOutputTokens
│   ├── adapter/ProviderOutputParser.java                            # 형식별 파싱
│   ├── adapter/gms/GmsFeedbackProvider.java                         # max_output_tokens·reasoning-effort
│   ├── adapter/fake/FakeFeedbackProvider.java                       # SECTIONS·WEEKLY script
│   ├── application/{FeedbackResultEntity,FeedbackResultWriter,FeedbackWorker}.java  # format_version·sections
│   ├── api/FeedbackView.java                                        # formatVersion·sections
│   ├── validation/{SectionShapeCheck,ShortfallCheck,GoodFactCheck,ReportOutputValidator}.java
│   ├── validation/RecommendationReasonValidator.java                # US7 이유 검사(R19)
│   ├── admin/                                                       # kind·weekly pause
│   ├── retention/                                                   # 주간 요청 정리 포함
│   └── weekly/
│       ├── WeeklyReportProperties.java
│       ├── schedule/{WeeklyReportScheduler,UserZoneResolver,WeeklyTargetQuery}.java
│       ├── summary/{WeeklySummaryCalculator,ReviewPicker}.java
│       ├── input/{WeeklyReportInput,WeeklyReportInputAssembler}.java
│       ├── validation/{WeeklyOutputValidator,WeeklyAllowedNumbers,...}.java
│       ├── application/{WeeklyReportEntity,WeeklyReportRequestEntity,WeeklyReportService,WeeklyReportWorker,WeeklyConsentGate}.java
│       ├── notify/{WeeklyReportNotifier,WeeklyReportPushMessage}.java
│       ├── retention/WeeklyReportPurgeService.java
│       └── api/{WeeklyReportController,WeeklyReportView}.java
├── push/{PushMessage,FcmSender}.java                        # 일반화
└── profile/{ProfileFields,ProfileService,AccountResetService}.java  # 새 선택 필드·초기화 표
server/src/main/resources/
├── feedback/prompts/report-v1/{system.txt,user.txt}
├── feedback/prompts/report-v2/{system.txt,user.txt}                 # US7
├── feedback/{input-items-v2.json,recommendation-reason-lexicon-v1.json}            # US7
├── feedback/prompts/weekly-v1/{system.txt,user.txt}
├── feedback/{report-lexicon-v1.json,weekly-lexicon-v1.json,weekly-input-items-v1.json}
└── db/migration/V42__ai_report.sql
android/
├── core/domain/.../port/FeedbackRepository.kt                  # ReportSections
├── core/domain/.../report/slot/ResultSlots.kt                  # AiFeedbackSlot.sections
├── core/domain/.../weeklyreport/                               # WeeklyReportRepository·모델
├── core/data/.../feedback/                                     # Entity·Dto·Mapper sections
├── core/data/.../weeklyreport/                                 # Api·Entity·Dao·Repository·ReadMutation·PushHandler·Publisher
├── core/data/.../db/LearnRunDatabase.kt                        # 21
├── core/designsystem/.../component/LearnRunNewBadge.kt
├── feature/feedback/.../{FeedbackAiSource,AiFeedbackDetailSection}.kt
├── feature/report/.../sections/ResultSections.kt               # 세 칸 고정 높이
├── feature/report/.../{ResultScreen,ResultUiState}.kt          # US7 추천 문구 아래 이유
├── core/domain/.../report/coaching/RecommendationReasonMatcher.kt  # US7
├── feature/records/.../detail/RecordDetailScreen.kt            # 세 칸
├── feature/records/.../weekly/                                 # 목록·상세·ViewModel
├── feature/records/.../navigation/RecordsDestinations.kt
└── app/.../{push/LearnRunMessagingService,MainActivity,navigation/LearnRunNavHost,settings/SettingsScreen}.kt
```

**Structure Decision**: 서버 생성·검사·보관은 010 `feedback` package 안에 두고 주간은 하위 `weekly`로 나눈다. 010 worker·trigger는 형식 분기만 더하고 주간 worker는 따로 만든다(재시도 횟수·시간 한도·대상 단위가 달라 010 worker에 섞으면 분기가 많아진다). 주간 화면은 011이 소유하므로 `feature/records`에 둔다. 푸시는 friends 밖 공용 push 패키지에 둔다(2026-11-13, S15P31E104-550).

## Complexity Tracking

헌법 위반이 없어 비워 둔다.
