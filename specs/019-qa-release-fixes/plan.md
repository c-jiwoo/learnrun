# Implementation Plan: 출시 기준 QA 지적사항 반영

**Branch**: `019-qa-release-fixes/spec` | **Date**: 2026-11-13 | **Spec**: [spec.md](spec.md)

**Input**: `specs/019-qa-release-fixes/spec.md`. 공통 기술은 [001 plan](../001-foundation/plan.md)을 따른다.

## Summary

QA 지적 27건을 User Story 9개로 나눠 고친다. 공통 기반으로 디자인 시스템에 입력 필터가 붙은 텍스트 칸, 휠 피커, 막다른 화면용 뒤로가기 규칙을 먼저 만든다(Foundational). 그 위에서 입력 검증(US1), 러닝 타이머·지도(US2), 뒤로가기·화면 전환·로그인(US3), 모션(US4), 프로필 체중·사진(US5), 친구 요청(US6), 날씨·GPS 문구(US7), 운영자 푸시(US8)를 서로 독립된 phase로 고치고, 마지막에 출시 기준 엣지 케이스를 점검한다(US9). 서버 변경은 닉네임 유일성(US1), 프로필 사진 저장(US5), 체중 진입 지점(US5), 운영자 푸시(US8) 네 곳이다. 근거와 결정은 [research.md](research.md) R1~R19.

## Technical Context

**Language/Version**: 앱 Kotlin + Jetpack Compose, 서버 Java 21 + Spring Boot 3.5.x, 어드민 웹 Next.js(TypeScript).

**Primary Dependencies**: Kakao Maps SDK 2.15.2(`CameraAnimation`), Credential Manager, Photo Picker(`PickVisualMedia`), WorkManager, FCM(014 `FcmSender`), 018 `WeeklyReportService`.

**Storage**: PostgreSQL V50~V54(번호는 머지 순서대로, V51은 dev 친구 표 삭제), Room 28 → 29. [data-model.md](data-model.md).

**Testing**: 앱 JVM 단위 테스트, Robolectric Compose 테스트(`@Config(sdk = [36])`), core/data `testFake`·MockWebServer. 서버 JUnit + embedded PostgreSQL, 계약 검사(`OpenApiContractValidatorTest`). 어드민 웹 lint·tsc. 실기기(Z플립3 SM-F711N, 무선 adb)와 에뮬레이터(`learnrun_s25plus`, arm64 ABI 설치)로 quickstart 검증.

**Target Platform**: Android phone, Linux 서버, 어드민 웹.

**Project Type**: Android + REST API + 어드민 웹.

**Performance Goals**: SC-003 타이머 어긋남 1초 이하, SC-006 친구 요청 표시 10초 이내, SC-007 운영자 알림 1분 이내.

**Constraints**: 화면은 `LearnRunTheme` 토큰만 쓴다. 휠 피커 토큰은 DESIGN.md에 먼저 추가한다. 자동 일시정지는 다시 넣지 않는다(006, Jira 459). 계약 버전은 001 1.8.0, 011 1.1.0, 014 1.1.0, 016 1.2.0([contracts/api-changes.md](contracts/api-changes.md)).

**Scale/Scope**: User Story 9개, FR-001~029, QA-01~27.

## Constitution Check

| 원칙 | 판정 | 근거 |
| --- | --- | --- |
| I. 컨텍스트 확인 | PASS | AGENTS.md, jira.md, 헌법, DESIGN.md, 관련 spec(001·002·003·005·006·011·012·014·016·017·018)과 origin/dev 코드를 확인했다 |
| II. spec·Jira 우선 | PASS | spec 브랜치의 문서 단계. Jira는 tasks 뒤 `/speckit-jira`로 만든다 |
| III. 브랜치·통합 | PASS | `019-qa-release-fixes/spec`, phase마다 `019-qa-release-fixes/{pN\|uN}` |
| IV. 이름·커밋 | PASS | phase당 MR 하나, 체크박스당 커밋 |
| V. 한국 개발자의 글 | PASS | |
| 화면 규칙 | PASS | 새 공용 UI(휠 피커, 입력 필터)는 designsystem에 상태별 `@Preview`와 함께 먼저 추가 |

기존 spec 개정은 각 phase에서 해당 spec 본문에 "(2026-11-13, 019)" 표시와 함께 고친다(spec "기존 spec과의 관계" 표).

## Project Structure

### Documentation (this feature)

```text
specs/019-qa-release-fixes/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/api-changes.md
├── checklists/requirements.md
├── checklists/qa.md        # QA-01~27 처리·검증 기록
└── tasks.md
```

### Source Code

```text
android/
├── core/designsystem/.../component/   # LearnRunTextField 필터, LearnRunWheelPicker, 시간 휠
├── core/domain/.../                   # InputFilters, User 닉네임 규칙, WindForecast, RunSessionSnapshot
├── core/data/.../                     # AuthRepositoryImpl, WeatherRepositoryImpl, FriendPushHandler, 사진 업로드, Room 29
├── feature/foundation/                # 가입·프로필(닉네임, 키·몸무게·체중 휠, 사진)
├── feature/onboarding/                # 목표 입력
├── feature/engagement/                # 알림 시간 휠·직접 입력
├── feature/tracking/                  # RunEngine movingMs, 타이머 표시, KakaoRunMap 카메라
├── feature/assessment/                # HUD 멈춤 표시, 결과 화면 뒤로가기
├── feature/stage/                     # 홈 스와이프
├── feature/records/                   # 누적 거리 카드, 체중 입력 휠
├── feature/friends/                   # 새로고침, 요청 보냄
├── feature/prerun/                    # 날씨 stale 표시, GPS 문구
└── app/.../navigation/LearnRunNavHost.kt, settings/  # 뒤로가기, 처리방침, 검은 깜빡임
server/src/main/java/com/learnrun/
├── auth/ (Nicknames, SignupService), profile/ (ProfileService, avatar)
├── weight/, friends/ (FriendViews, FriendUserDirectory)
└── admin/users/, admin/audit/, feedback/weekly/notify/
server/src/main/resources/db/migration/V50~V53
web/features/admin/users/              # 푸시 버튼
```

## Phase 구성과 의존

| Phase | 내용 | 먼저 있어야 함 | 서버 |
| --- | --- | --- | --- |
| P1 Setup | DESIGN.md 휠 토큰, qa.md 화면 목록 | — | — |
| P2 Foundational | 입력 필터 칸, 휠 피커, 시간 휠·직접 입력, 막다른 화면 뒤로가기 규칙(`DestinationPlaceholder` 포함) | P1 | — |
| U1 입력 검증 | 닉네임 규칙·중복, 키·몸무게 휠, 목표 입력, 알림 시간, 체중 기록 입력 | P2 | V50, 001 1.8.0 일부 |
| U2 타이머·지도 | movingMs, 타이머 통일, 첫 측정 멈춤 표시, 카메라 | — | — |
| U3 뒤로가기 | 화면 안 뒤로가기, 첫 측정 결과, 처리방침, 검은 깜빡임, 로그인 한 번 | P2 | — |
| U4 모션 | 스와이프, 누적 거리 카드, 그림자 | — | — |
| U5 프로필 | 체중, 사진(본인 계정만, 2026-11-13 범위 축소) | P2, U1(닉네임 계약 1.8.0을 같이 올림) | V53, V54 |
| U6 친구 | 폐기: 친구 기능 제거(014 폐기, S15P31E104-550, 2026-11-13) | — | — |
| U7 날씨·GPS | stale 표시, 문구 | — | — |
| U8 운영자 푸시 | API, 웹 | — | V53 |
| P11 Polish | 엣지 케이스 점검, 실기기 검증, qa.md 정리 | 전부 | — |

U2·U4·U7·U8은 P2를 기다리지 않는다. 같은 파일을 건드리는 phase(LearnRunNavHost: U3, P2 / AccountScreens: U1, U5 / 001 openapi: U1, U5)는 차례로 머지한다.

## 위험

- **닉네임 정리 마이그레이션**: dev DB 실데이터의 닉네임이 바뀐다. 배포 전 dev DB에서 바뀔 행 수를 먼저 뽑아 qa.md에 적는다.
- **movingMs 변경**: 008·009·004 판정이 `movingMs`를 쓰는지 확인하고, 쓰면 멈춤 제외 값이 맞는지 테스트한다(멈춤은 이미 판정에서 빼고 있어 값은 같아야 한다).
- **FCM 꺼짐**: dev 서버 `server.env`에 FCM이 꺼져 있으면 QA-16·US8 검증이 안 된다. U6 시작 때 확인한다.
- **개인정보 처리방침 본문**: 초안이다. 팀 확인 전까지 qa.md에 보류 사유를 남긴다.
