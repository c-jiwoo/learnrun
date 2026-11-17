Epic: S15P31E104-551

# Tasks: 출시 기준 QA 지적사항 반영

**Input**: `specs/019-qa-release-fixes/`의 spec.md, plan.md, research.md, data-model.md, contracts/api-changes.md, quickstart.md

**Prerequisites**: origin/dev(2026-11-13) 기준. 001~018 기존 화면·API.

**Tests**: 입력 필터·RunEngine·검증 규칙은 JVM 단위 테스트, 화면은 Robolectric Compose 테스트(`@Config(sdk = [36])`), 서버는 embedded PostgreSQL 통합 테스트와 계약 검사. 테스트 task는 같은 phase 구현 task와 한 커밋으로 묶어도 된다(테스트만 먼저 커밋하면 CI가 실패한다).

**QA 기록**: task를 끝내면 checklists/qa.md의 해당 QA 줄 상태를 바꾸고, phase가 끝나면 quickstart로 검증한 결과를 "검증" 칸에 적는다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US9)
- 경로는 레포 루트 기준이다

---

## Phase 1: Setup (S15P31E104-552)

**Purpose**: 공용 UI 토큰과 점검 목록을 먼저 정한다.

- [x] T001 DESIGN.md에 휠 피커 토큰(`sizes.wheelRow` 44dp, 보이는 줄 5, 선택 줄 `surfaceSunken`, 위아래 페이드)과 입력 칸 글자 수 표시 규칙 추가, `LearnRunTheme` sizes에 `wheelRow` 추가 (DESIGN.md, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/theme/)
- [x] T002 [P] checklists/qa.md "하단 탭 없는 화면 목록"을 research R7 기준으로 채우고 예외 화면(RUN, 가입 LOGIN) 사유 기록 (specs/019-qa-release-fixes/checklists/qa.md)

---

## Phase 2: Foundational (S15P31E104-553)

**Purpose**: US1·US3·US5가 같이 쓰는 입력 칸·휠 피커·뒤로가기 규칙. 끝나야 US1·US3·US5를 시작한다.

- [x] T003 `core/domain`에 `InputFilters`(닉네임·정수 범위·소수 범위·자릿수·대문자 코드 필터, 조합 중 한글 자모 통과)와 단위 테스트 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/input/InputFilters.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/input/InputFiltersTest.kt)
- [x] T004 `LearnRunTextField`에 `maxLength`·`inputFilter`·글자 수 표시 파라미터 추가(필터가 거부하면 이전 값 유지), 상태별 `@Preview`와 Compose 테스트 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunTextField.kt, android/core/designsystem/src/test/)
- [x] T005 [P] `LearnRunWheelPicker`(snap fling, 5줄, 접근성 늘리기·줄이기 동작)와 `LearnRunNumberWheelSheet`(정수·소수 두 열, 단위, 범위 끝 고정) 추가, `@Preview`·테스트 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunWheelPicker.kt, LearnRunNumberWheelSheet.kt)
- [x] T006 [P] `LearnRunTimeWheel`(오전/오후·시·분)과 `LearnRunTimeInputSheet`("휠 / 직접 입력" 탭, 직접 입력은 T003 필터) 추가, `@Preview`·테스트 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunTimeInputSheet.kt)
- [x] T007 `DestinationPlaceholder`에 `LearnRunTopBar` 뒤로가기 추가, 뒤에 쌓인 화면이 없으면 홈으로 가는 `popBackOrStageHome()` 공용 함수 추가 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)

---

## Phase 3: User Story 1 - 잘못된 값은 입력부터 막는다 (Priority: P1) 🎯 MVP (S15P31E104-554)

**Goal**: QA-01·03·09·22·24·26·27. 모든 입력 칸이 입력 순간 범위·글자를 막고, 닉네임은 한글·영문·숫자에 중복 금지.

**Independent Test**: quickstart Q1.

- [x] T008 [US1] 서버 V52 닉네임 정리 마이그레이션(허용 밖 글자 삭제, 2자 미만 `러너`, 겹침 숫자 붙이기, `nickname_key` 유일 인덱스, 글자 CHECK)과 마이그레이션 테스트 (server/src/main/resources/db/migration/V52__nickname_rules.sql, server/src/test/java/com/learnrun/auth/)
- [x] T009 [US1] 서버 `Nicknames.normalize` 글자 규칙, 가입·프로필 수정의 유일 위반을 409 `NICKNAME_TAKEN`으로, `GET /api/v1/nicknames/availability`(인증 없음, IP당 분당 30회) 추가와 통합 테스트 (server/src/main/java/com/learnrun/auth/Nicknames.java, SignupService.java, server/src/main/java/com/learnrun/profile/ProfileService.java, server/src/main/java/com/learnrun/auth/NicknameController.java)
- [x] T010 [US1] 001 계약 1.8.0(닉네임 pattern, availability, 409 `NICKNAME_TAKEN`)과 `OpenApiContractValidatorTest` 버전, 001 spec FR-002·data-model "중복 허용" 개정 표시 (specs/001-foundation/contracts/openapi.yaml, specs/001-foundation/spec.md, specs/001-foundation/data-model.md, server/src/test/java/com/learnrun/support/OpenApiContractValidatorTest.java)
- [x] T011 [US1] 앱 `User` 닉네임 규칙(`CHARSET`·`TAKEN` 오류)과 availability API·repository, 가입·프로필 닉네임 칸에 T004 필터와 0.5초 debounce 중복 확인 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/User.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/FoundationApi.kt, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/)
- [x] T012 [US1] 가입 생년월일 단계와 프로필 `BodyCard`의 키·몸무게 칸을 T005 휠 시트로 교체 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/SignupScreen.kt, account/AccountScreens.kt)
- [x] T013 [US1] 온보딩·목표 설정 입력: 시간 120 초과·자릿수 차단, 기록 줄이기 거리 "필수" 태그, 단위 맞춤(포커스 해제), 다음 버튼은 필수 누락만 잠금, 테스트 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt, GoalViewModel.kt, android/app/src/main/kotlin/com/learnrun/app/settings/GoalSettingsScreen.kt)
- [x] T014 [US1] 알림 시간(설정·온보딩)을 T006 시간 시트로 교체, 012 spec FR-020·021 개정 표시 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/settings/ReminderControls.kt, specs/012-streak-xp-notifications/spec.md)
- [x] T015 [US1] 011 체중 기록 입력 창의 체중을 T005 휠로, 날짜·시각을 선택기로 교체 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weight/WeightInputDialog.kt, WeightViewModel.kt)
- [x] T016 [US1] 친구 코드 칸에 T004 필터(8자, A-Z0-9), 남은 입력 칸 전수 점검 결과를 qa.md에 기록 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/add/, specs/019-qa-release-fixes/checklists/qa.md)

---

## Phase 4: User Story 2 - 러닝 중 타이머와 지도가 믿을 만하다 (Priority: P1) (S15P31E104-555)

**Goal**: QA-05·06·07·13. 모든 타이머가 움직인 시간, 멈춤·일시정지에 같이 멈춤, 지도 카메라 부드럽게.

**Independent Test**: quickstart Q2.

- [x] T017 [US2] `RunEngine.advance`에서 멈춤 동안 `movingMs` 증가 중지, `stoppedForMs`를 snapshot에 추가(일시정지 중 증가 안 함), 008·009·004의 `movingMs` 사용처 영향 테스트 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSessionState.kt, android/feature/tracking/src/test/)
- [x] T018 [US2] 러닝 화면 큰 숫자·`liveStats`·`pausedStats`·`ExpandedMap` 큰 숫자·통계를 `movingMs`로 통일, 남은 시간 기준 확인, 멈춤 때 "멈췄어요", 006 spec FR-002 개정 표시, Compose 테스트 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, RunCards.kt, specs/006-run-tracking-coach/spec.md)
- [x] T019 [US2] 첫 측정 HUD 시간을 `movingMs`로, 멈춤 때 "N초 뒤 측정이 끝나요" 카운트다운, `AssessmentEndPolicy` 일시정지 중 멈춤 시간 제외, 003 spec FR-006 개정 표시 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/hud/AssessmentHud.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentEndPolicy.kt, specs/003-first-assessment/spec.md)
- [x] T020 [US2] `KakaoRunMap` FOLLOW 카메라를 위치당 한 번 애니메이션 이동(중심 보정 미리 계산), 정확도 20m 초과·반경 안 흔들림 무시, 017 spec FR-006 개정 표시 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt, specs/017-run-map-kakao/spec.md)

---

## Phase 5: User Story 3 - 어느 화면에서든 돌아갈 길이 있다 (Priority: P1) (S15P31E104-556)

**Goal**: QA-02·08·12·19·21.

**Independent Test**: quickstart Q3.

- [x] T021 [US3] 첫 측정 결과(유효·무효)·재측정 단계 화면에 `onClose`/뒤로가기와 `BackHandler`, 홈으로 이동 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultScreen.kt, level/ReassessmentLevelScreen.kt, navigation/AssessmentNavGraph.kt)
- [x] T022 [US3] 권한 안내·배터리 안내(첫 흐름·설정)·온보딩 EXPERIENCE 뒤로가기 정리. EXPERIENCE는 홈으로 보내도 온보딩 게이트가 되돌리므로 가입 LOGIN처럼 뒤로 키 없이 시스템 뒤로가기로 앱을 닫는 예외로 둔다. P1 화면 목록에서 더 찾은 온보딩 REMINDER(012 `RunReminderPrompt`에 뒤로 키 없음) 뒤로 키, 가입 NICKNAME·BIRTH_DATE·CONSENT 단계 `BackHandler`(화면 안 뒤로 키와 같은 앞 단계)도 같이 단다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/SignupScreen.kt)
- [x] T023 [US3] 설정 > 개인정보 처리방침 화면(`LearnRunSettingsPage(onBack)`, 초안 본문 문자열) 추가. 본문은 초안이라 출시 전에 법무 검토 본문과 개인정보 보호 담당·문의처를 받아 문자열을 바꾸고 문의 절을 더해야 한다(확정 전까지 문의 절은 숨김, research R18) (android/app/src/main/kotlin/com/learnrun/app/settings/PrivacyPolicyScreen.kt, android/app/src/main/res/values/strings.xml)
- [x] T024 [US3] 첫 측정·재측정 run 종료 때 RUN에서 바로 첫 측정 결과로 이동, Scaffold `containerColor` 지정으로 검은 깜빡임 제거 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/feature/report/src/main/kotlin/com/learnrun/feature/report/navigation/ReportNavigation.kt)
- [x] T025 [US3] 가입 409 `SIGNUP_REQUIRED` 때 credential·challenge 보관, 동의 단계에서 재사용(10분 지나면만 새로 받기), 테스트 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/AuthRepositoryImpl.kt, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/SignupViewModel.kt)

---

## Phase 6: User Story 4 - 화면 움직임이 매끄럽다 (Priority: P2) (S15P31E104-557)

**Goal**: QA-10·11·14.

**Independent Test**: quickstart Q4.

- [x] T026 [P] [US4] 홈 스와이프 `moving`·`shift`를 끝 단계로 자른 위치로 판단, 끝 단계 settle 감쇠 1, `reveal`은 장면이 바뀔 때만 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt, HomeSwipe.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/diorama/StageIslands.kt)
- [x] T027 [P] [US4] 누적 거리 카드 등장 애니메이션을 방문당 한 번만 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/)
- [x] T028 [P] [US4] `enterUp`·`StaggeredColumn` 레이어에 `CompositingStrategy.ModulateAlpha` (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/Motion.kt)

---

## Phase 7: User Story 5 - 프로필에서 체중과 사진을 고친다 (Priority: P2) (S15P31E104-558)

**Goal**: QA-18·20.

**Independent Test**: quickstart Q5.

> 2026-11-13 범위 축소: 친구 기능 제거(팀 결정)로 프로필 사진은 본인 계정에만 저장·표시한다. 같은 계정으로 다른 기기에서 로그인하면 같은 사진이 보이는 것은 유지한다. Flyway는 V51 친구 표 삭제(dev), V52 U1 닉네임 다음이라 체중 진입 지점 V53, 사진 V54다. Room은 dev의 친구 표 삭제가 28을 써서 사진 열은 29다.

- [x] T029 [US5] 서버 V53 `weight_records.entry_point`에 `PROFILE`, 011 계약 1.1.0, 앱 `WeightEntryPoint.PROFILE` (server/src/main/resources/db/migration/, server/src/main/java/com/learnrun/weight/WeightService.java, specs/011-my-records/contracts/openapi.yaml, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt)
- [x] T030 [US5] 프로필 `BodyCard`에 체중 줄(휠) 추가, 저장 때 011 체중 기록 한 건, 001 spec FR-005a 개정 표시 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/, specs/001-foundation/spec.md)
- [x] T031 [US5] 서버 V54 `user_avatars`, `PUT/DELETE/GET /me/avatar`(본인 전용, ETag·304, JPEG 바이트 본문 512KB 한도는 컨트롤러에서 확인), `UserView` `avatarUrl`, 기록 초기화는 사진을 남김, 통합 테스트 (server/src/main/java/com/learnrun/profile/avatar/, server/src/test/java/com/learnrun/profile/avatar/). 2026-11-13 범위 축소: 친구 기능 제거로 `GET /users/{id}/avatar`(친구·요청 상대 허용)는 만들지 않는다. V51은 dev 친구 표 삭제, V52는 U1 닉네임, V53은 T029가 써서 V54다
- [x] T032 [US5] 001 계약 1.8.0에 본인 사진 API(`PUT·DELETE·GET /me/avatar`)·`User.avatarUrl` 추가(U1에서 올린 버전에 덧붙임) (specs/001-foundation/contracts/openapi.yaml)
- [x] T033 [US5] 앱 사진 선택(PickVisualMedia)·정사각 512px JPEG 변환·업로드·삭제, 아바타 이미지 로더와 캐시, `LearnRunAvatar`에 이미지 받기, Room 29(`users.avatar_url`, 28은 dev 친구 표 삭제), 프로필·설정 계정 카드에 본인 사진 표시, 프로필을 열 때 사진 주소 다시 받기 (android/core/data/src/main/kotlin/com/learnrun/core/data/avatar/, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunSettingsPage.kt, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/, android/app/src/main/kotlin/com/learnrun/app/settings/)
- [x] T047 [US5] (T030 변경) 프로필을 목록형으로 바꾼다. 머리는 84dp 아바타·카메라 배지·닉네임만 두고 지형·스테이지 알약과 바닥 그림자를 뺀다. "내 정보"(닉네임·체중·키·성별)는 행마다 시트에서 바로 저장하고 저장하면 토스트를 띄운다. 계정 카드는 로그아웃·기록 초기화·탈퇴만 둔다. 기록 초기화 1/2 시트를 지워지는 것·남는 것 태그로 바꾼다. 닉네임 확인 문구를 "사용"으로 맞춘다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/, android/core/designsystem/, DESIGN.md, specs/001-foundation/spec.md, docs/design/screens.md) (S15P31E104-674)

---

## Phase 8: User Story 6 - 친구 요청이 바로 보이고 두 번 보내지 않는다 (Priority: P2) (S15P31E104-559)

> **폐기: 친구 기능 제거(014 폐기, S15P31E104-550, 2026-11-13)**. 친구 기능은 앱에서 뺐다. 아래 task는 하지 않고 기록으로만 남긴다.

**Goal**: QA-16·17.

**Independent Test**: quickstart Q6.

- [ ] T034 [US6] dev 서버 FCM provider 설정 확인(꺼져 있으면 사용자에게 알리고 켜는 절차 기록) (specs/019-qa-release-fixes/checklists/qa.md)
- [ ] T035 [US6] 친구 홈 ON_RESUME 새로고침, 앱이 앞에 있을 때 푸시 핸들러가 바로 refresh (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/home/FriendsHomeScreen.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/friends/FriendPushHandler.kt)
- [ ] T036 [US6] 친구 추가: 이미 보낸 요청이면 "요청 보냄"으로 버튼 잠금(409도 같은 상태), 테스트 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/add/)
- [ ] T037 [US6] 서버 친구 항목 `avatarUrl`, 014 계약 1.1.0, 앱 친구 목록·요청·차단 목록에 사진 표시 (server/src/main/java/com/learnrun/friends/relation/FriendViews.java, FriendUserDirectory.java, specs/014-friends/contracts/openapi.yaml, android/feature/friends/)

---

## Phase 9: User Story 7 - 오프라인과 GPS 상태를 정확히 알린다 (Priority: P2) (S15P31E104-560)

**Goal**: QA-23·25.

**Independent Test**: quickstart Q7.

- [x] T038 [P] [US7] `WindForecast.Loaded`에 `fetchedAt`·`stale`, 저장소가 보관본·실패 때 `stale`, 날씨 카드 "N분 전 기준 · 오프라인", 없으면 "인터넷에 연결되면 날씨를 보여 드려요", 005 spec FR-027 개정 표시 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/model/WindForecast.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/weather/WeatherRepositoryImpl.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/WeatherSection.kt, specs/005-pre-run-checkin/spec.md)
- [x] T039 [P] [US7] GPS 문구 research R16대로 교체, 위치 꺼짐 "켜기" 버튼, 005 spec FR-018~020 개정 표시 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunPhrases.kt, android/feature/prerun/src/main/res/values/strings.xml, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/GpsStartBar.kt)

---

## Phase 10: User Story 8 - 운영자가 푸시 알림을 직접 보낸다 (Priority: P3) (S15P31E104-561)

**Goal**: QA-15.

**Independent Test**: quickstart Q8.

- [x] T040 [US8] 서버 V53 감사 종류, `:send-weekly-report`(지난주 createIfAbsent + 시간대 건너뛴 즉시 발송), `:send-test-push`(종류 4개), 결과 enum, 통합 테스트 (server/src/main/java/com/learnrun/admin/users/, server/src/main/java/com/learnrun/admin/audit/AuditKind.java, server/src/main/java/com/learnrun/feedback/weekly/notify/, server/src/main/resources/db/migration/)
- [x] T041 [US8] 016 계약 1.2.0, 016 spec FR 추가 표시 (specs/016-admin-console/contracts/openapi.yaml, specs/016-admin-console/spec.md)
- [x] T042 [US8] 어드민 웹 사용자 상세에 "주간 리포트 보내기"·"테스트 알림 보내기"(종류 선택) Dialog와 결과 표시 (web/features/admin/users/actions.ts, web/features/admin/users/user-actions.tsx)

---

## Phase 11: User Story 9 - 출시 기준 엣지 케이스 점검 (Priority: P3) (S15P31E104-562)

**Goal**: QA-04.

- [ ] T043 [US9] 주요 화면 엣지 케이스(빈 상태·오프라인·연타·폴더블 펼침·권한 거부·백그라운드 전환) 실기기 점검, qa.md 표 채우기 (specs/019-qa-release-fixes/checklists/qa.md)
- [x] T044 [US9] 점검에서 나온 연타 중복 처리 등 작은 수정(큰 것은 새 task로 추가) (android/)

---

## Phase 12: Polish & Cross-Cutting Concerns (S15P31E104-563)

- [ ] T045 quickstart Q1~Q8 실기기·에뮬레이터 최종 검증, qa.md 전 항목 상태·검증 기록 (specs/019-qa-release-fixes/checklists/qa.md)
- [x] T046 `docs/design/screens.md`에 019로 바뀐 화면(휠 피커, 처리방침, 결과 뒤로가기) 기록 (docs/design/screens.md)

---

## Dependencies & Execution Order

- P1 → P2 → U1·U3·U5. U2·U4·U7·U8은 P1만 끝나면 바로 시작한다.
- U5의 T032는 U1의 T010(001 1.8.0) 뒤. ~~U6의 T037은 U5의 T031 뒤.~~ U6은 폐기: 친구 기능 제거(014 폐기, S15P31E104-550, 2026-11-13).
- `LearnRunNavHost.kt`를 고치는 P2(T007)·U3(T022·T024)는 차례로 머지한다. `AccountScreens.kt`를 고치는 U1(T011·T012)·U5(T030·T033)도 차례로 머지한다.
- 서버 마이그레이션 번호는 머지 순서대로 다음 빈 번호로 고친다.

## Implementation Strategy

1. P1·P2 → U1(입력 검증)으로 MVP. 동시에 U2·U4·U7을 병렬로 진행한다.
2. U3 → U5 → U6, U8.
3. U9·Polish에서 실기기 전체 점검.
