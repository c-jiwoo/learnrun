# Implementation Plan: 꾸준히 이어 가기 — 연속 기록·XP·알림

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19(2026-10-22 clarify 반영) | **Spec**: [spec.md](spec.md)

**Input**: `specs/012-streak-xp-notifications/spec.md`. 공통 기술·엔티티·동기화는 [001 plan](../001-foundation/plan.md)을 따른다.

## Summary

XP, 연속 기록, 하루 한 번 알림을 각각 다른 위치에서 계산한다. XP는 run 하나의 확정 데이터(종류, 001 계약 1.1.0 `Tracking.completed`, 승급 반영 여부, 측정 종료 사유)만으로 정해지므로 앱이 판정 확정 직후 임시로 계산해 바로 보여 주고, 서버가 같은 규칙(`shared/engagement/xp-rules.json`)으로 runId당 한 번 확정한다(FR-004). 연속 기록은 앱에 있는 기록이 기준이고(spec Edge Cases) 앱이 꺼져 있던 주도 열 때 판정해야 하므로 앱의 순수 함수 `StreakCalculator`가 주 단위 결과를 만든다. 이번 주 완료 수가 주간 빈도에 닿는 순간 그 주를 성공으로 표시해 연속 기록을 바로 늘리고(FR-007), 주가 끝날 때는 실패한 주만 0으로 되돌린다. 서버는 주별 결과를 단조 병합으로 보관해 다른 기기 복원에 쓴다. 알림은 앱 안에서 그날 이미 달렸는지, 이번 주 목표를 채웠는지를 알아야 하므로 AlarmManager로 로컬 예약하고 울린 순간에 발송 조건을 확인한다. 알림은 마지막으로 설정을 저장한 기기 하나만 예약하고, 다른 기기는 다음 동기화나 앱 실행 때 예약을 지운다(FR-026). 012는 FCM을 쓰지 않는다. 홈 상단 XP·연속 표시와 목표 달성 카드(FR-025), 알림 설정의 "이렇게 와요" 미리보기(FR-021)는 같은 Room 값과 `ReminderPlanner`로 그린다.

## Technical Context

**Language/Version**: 001과 같다. 앱 Kotlin + Jetpack Compose, 서버 Java 21 + Spring Boot 3.5.x.

**Primary Dependencies**: 001 스택에 더해 앱은 `AlarmManager`, `NotificationManagerCompat`, BroadcastReceiver(부팅·시간대·시각 변경·정확한 알람 권한 변경)를 쓴다. 012는 Firebase(FCM)를 쓰지 않는다(research R6). 알림 문구는 001 `CoachPhraseRuleChecker`로 빌드 때 검사한다.

**Storage**: 앱 Room `xp_awards`, `streak_weeks`, `streak_state`, `notification_settings`, `reminder_logs`, `run_arrivals`(Room 전용) + 001 outbox. 서버 PostgreSQL `xp_awards`, `streak_weeks`, `streak_best`, `notification_settings`, `reminder_logs`. 알림 시간·요일은 001 `user_profiles.notificationTime/Days`에 그대로 둔다. 상세는 [data-model.md](data-model.md).

**Testing**: 001 테스트 스택. `StreakCalculator`·`XpRules`·`ReminderPlanner`·`LookbackFinder`·`ReminderPreviewBuilder`는 주입한 Clock·ZoneId로 순수 단위 테스트한다. AlarmManager·NotificationManager는 Robolectric shadow로, 서버 XP 확정·주 병합 검증은 Testcontainers로 확인한다. 같은 fixture로 앱·서버 XP 결과가 같은지 계약 테스트한다.

**Target Platform**: phone(minSdk 28, targetSdk 37). Android 13+ `POST_NOTIFICATIONS` runtime 권한, Android 12+ `SCHEDULE_EXACT_ALARM` 특수 권한 처리. 알림은 phone에서만 예약하고 워치에는 OS 알림 브리징으로 보인다.

**Project Type**: Android phone + REST API. `feature/engagement`가 알림 설정 화면, 온보딩 마지막 알림 안내 컴포넌트 `RunReminderPrompt`(화면·저장·OS 알림 권한 요청은 012 소유, 002는 마지막 단계에 넣기만 한다), 009 결과 화면 XP 자리 port(`XpSource`) 구현, 011 상단 요약 컴포넌트, 004 홈에 넣는 상단 XP·연속 표시와 이번 주 목표 달성 카드를 제공한다. 홈 화면 자체는 004 `StageHomeScreen` 소유이고 012 컴포넌트를 slot으로 받는다.

**Performance Goals**: SC-003 발송 조건을 충족한 알림은 정확한 알람이 허용된 기기에서 설정 시각 5분 안, 그 밖의 기기에서 60분 안에 도착한다. `reminder_logs.exact`로 두 집단을 나눠 잰다. 결과 화면의 "+N XP"는 판정 확정 후 1초 안에 Room에서 보인다(US1 테스트로 확인).

**Constraints**: offline-first(001 FR-019). XP는 깎지 않는다(FR-003). 주 경계는 저장된 `belongingWeek`(001 FR-025, 004 FR-027)를 그대로 쓰고 시간대 변경으로 옮기지 않는다. 연속 기록은 004 완료 결과를 읽고 012가 인정 여부를 다시 정하지 않는다. 알림은 계정당 하루 한 번이며, 놓친 알림을 몰아서 보내지 않는다. 알림 payload에 건강 수치·닉네임을 넣지 않는다. 기기 사이 알림 설정은 즉시 맞추지 않으며, 알림 기기가 바뀐 뒤 이전 기기가 동기화하기 전까지의 중복은 spec(FR-026)대로 감수한다.

**Scale/Scope**: User Story 4개, FR-001~026, SC-001~006. 알림 종류는 러닝 독려(돌아보기 포함) 하나다. 러닝 중 알림(006), 워치 결과 알림(009·013)은 범위 밖이다. FCM token 등록은 공용 push 패키지에 두고 018 주간 리포트에서 쓴다(2026-11-13 014 제거).

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan 산출물, 012 spec·checklist, 연관 002·004·006·009·011·013·014 spec, `DESIGN.md`·`docs/design/screens.md`와 시안 183·185·190·194·210·234·241·243을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 012 spec의 plan 단계다. 코드·Jira는 변경하지 않는다. 2026-10-22 clarify 5건(FR-007·018·021·025·026)을 research R4·R9·R10·R13·R17·R18과 계약 1.1.0에 반영했다. spec 해석이 필요한 부분은 research에 결정으로 남기고, 분석에서 어긋난 spec 문구(FR-001 완료 기준, FR-006 7일 필터, SC-003, 측정 XP)는 spec에 반영했다. |
| III. 브랜치·통합 | PASS | PASS | 001과 같은 작업 브랜치 `docs/S15P31E104-73`에서 문서만 추가한다. git 쓰기는 하지 않는다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR 지시(001 research 10)를 따른다. 구현 phase별 규칙은 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum은 English 식별자. |
| 산출물 위치·범위 | PASS | PASS | `specs/012-streak-xp-notifications/` 안에만 썼다. 001 schema는 상대 `$ref`로 재사용하고 profile 알림 필드를 다시 정의하지 않았다. |
| 공통 계약·검증 | PASS | PASS | 001 계약 1.1.0의 RunRecord(`Tracking.completed`)·Judgement·UserProfile·PermissionState와 004 주간 완료 수·다음 기본 종류를 읽기만 한다. 로그인 응답 `accountHint`는 더 쓰지 않는다(research R13 영향). 004 홈에는 slot 두 개(상단·하단)가 필요하다. 초안 값·확인 필요 항목은 research에 임시 기본값을 두었다. |

## Project Structure

### Documentation (this feature)

```text
specs/012-streak-xp-notifications/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── openapi.yaml               # XP·연속 기록·알림 설정 endpoint
│   └── android-interfaces.md      # 002·004·009·011이 쓰는 Android 계약
└── checklists/requirements.md
```

### Source Code (repository root)

001의 monorepo 설계 안에서 012가 추가하는 경로다. 이번 작업에서는 생성하지 않는다.

```text
shared/engagement/xp-rules.json            # XP 표 단일 원본(version 포함)
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/
│   ├── XpRules.kt                          # run → XpAward (순수)
│   ├── StreakCalculator.kt                 # 주별 결과 → 연속 기록 (순수)
│   ├── ReminderPlanner.kt                  # 다음 예정 시각·발송 판단 (순수)
│   ├── LookbackFinder.kt                   # 한 달 전 같은 날짜
│   ├── ReminderPreviewBuilder.kt           # "이렇게 와요" 미리보기 (순수)
│   ├── XpRepositoryXpSource.kt             # 009 결과 화면 XpSource 구현(009가 배지를 그린다)
│   └── EngagementRepository.kt / NotificationSettingsRepository.kt
├── core/data/src/main/kotlin/com/learnrun/core/data/engagement/
│   ├── dao/ entity/                        # Room 표
│   ├── EngagementApi.kt                    # Retrofit
│   ├── XpAwardWriter.kt                    # 판정 확정 trigger
│   ├── StreakEvaluator.kt                  # 앱 시작·기록 도착 때 판정
│   ├── reminder/ReminderScheduler.kt       # AlarmManager 예약·취소
│   ├── reminder/ReminderAlarmReceiver.kt   # 울린 순간 조건 확인·발송
│   └── reminder/RescheduleReceiver.kt      # BOOT_COMPLETED·TIMEZONE_CHANGED·TIME_SET·MY_PACKAGE_REPLACED·정확한 알람 권한 변경
├── app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt     # 001 소유. 설정 > 알림 route와 홈 slot 연결만 더한다
└── feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/
    ├── settings/NotificationSettingsScreen.kt + ViewModel
    ├── onboarding/RunReminderPrompt.kt + ViewModel   # 화면·save·POST_NOTIFICATIONS 요청. 002 온보딩 마지막 단계가 넣는다
    ├── EngagementSummaryHeader.kt          # 011 상단
    └── home/HomeEngagementBar.kt, WeeklyGoalCard.kt   # 004 홈 slot
server/src/main/java/com/learnrun/engagement/
├── xp/          # XpAwardService(run·측정 반영 트랜잭션 hook), XpRuleTable
├── streak/      # StreakWeekMergeService, 검증
├── notification/# NotificationSettingsController·Service(profile 알림 필드 동시 갱신)
└── api/         # /me/engagement 조회
server/src/main/resources/db/migration/V012_1__engagement.sql
server/src/test/java/com/learnrun/engagement/
```

**Structure Decision**: 규칙 세 개(`XpRules`, `StreakCalculator`, `ReminderPlanner`)는 `core/domain`의 순수 함수다. XP 표는 `shared/engagement/xp-rules.json` 하나를 앱·서버가 같이 읽고 fixture 계약 테스트로 결과 일치를 확인한다(001의 coach-rules와 같은 방식). 서버는 Android 모듈을 가져오지 않는다. 서버 없이(fakeDebug) XP·연속 기록·알림 예약·발송까지 모두 개발할 수 있고, 서버 XP 확정·기기 간 복원·알림 기기 전환·탈퇴 정리만 실제 서버가 필요하다.

## Complexity Tracking

헌법 위반이 없어 비워 둔다.
