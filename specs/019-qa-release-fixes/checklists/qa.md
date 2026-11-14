# QA 지적사항 처리 기록: 019 출시 기준 QA

- 원본: 2026-11-13 외부 QA 지적 27건 + 사용자 추가 1건
- 상태 값: `대기` → `진행` → `처리`(검증까지 끝) / `보류`(사유 필수)
- 검증 칸에는 기기(Z플립3 SM-F711N, 에뮬레이터 learnrun_s25plus 등)·방법·날짜를 적는다.

## 지적 목록

| ID | QA 원문(요약) | US·FR | 원인(분류 결과) | 상태 | MR | 검증 |
| --- | --- | --- | --- | --- | --- | --- |
| QA-01 | 닉네임 12자 초과, 키·몸무게 99999 등 입력 단계부터 막기 | US1 FR-001·004 | 모든 칸이 저장 때만 범위 검사. 디자인 시스템 입력 칸에 길이·필터 없음 | 대기 | | |
| QA-02 | 로그인 뒤 계정 선택 창이 다시 뜸 | US3 FR-014 | 가입 동의 단계에서 credential을 새로 요청 | 대기 | | |
| QA-03 | 시간은 최대 120분 | US1 FR-005 | 온보딩 시간 목표 칸이 세 자리까지 받음 | 대기 | | |
| QA-04 | 실제 출시 기준 UX·엣지 케이스 QA | US9 FR-029 | 아래 엣지 케이스 표로 점검 | 대기 | | |
| QA-05 | 달리는 중 지도가 튐 | US2 FR-009 | 위치마다 카메라 두 번 순간 이동, 약한 위치도 따라감 | 대기 | | |
| QA-06 | 첫 측정 중 멈… (QA-07과 같은 지적) | US2 FR-008 | QA-07로 합침 | 대기 | | |
| QA-07 | 달리는 중 멈추면 시간이 감 | US2 FR-007·008 | 큰 타이머가 경과 시간, 멈춤 중 움직인 시간도 증가 | 대기 | | |
| QA-08 | "더 이상 못 뛰겠어요" 누를 때 아래가 검게 깜빡임 | US3 FR-013 | report 경유 한 프레임에 하단 탭·padding이 생김 | 대기 | | |
| QA-09 | 목표 설정: 둘 다 비우면 통과, 하나만 넣으면 실패 | US1 FR-005 | 기록 줄이기 거리 필수가 표시 안 됨, 단위 안 맞는 값 거부 | 대기 | | |
| QA-10 | 스테이지 1단계 아래로 스와이프 때 문구 깜빡임 | US4 FR-015 | 끌기·스프링 넘침을 이동 중으로 보고 문구를 숨겼다 다시 페이드인 | 대기 | | |
| QA-11 | 기록 "OO만큼 달렸어요" 스크롤 복귀 때 다시 렌더링 | US4 FR-016 | LazyColumn 항목의 애니메이션 상태가 사라짐 | 대기 | | |
| QA-12 | "10분이 안 됐어요" 화면 뒤로가기가 애니메이션만 | US3 FR-010·011 | 뒤에 쌓인 화면이 없고 BackHandler 없음 | 대기 | | |
| QA-13 | 일시정지 때 마커 타이머만 멈추고 하단 타이머는 흐름 | US2 FR-007 | 마커는 움직인 시간, 하단은 경과 시간 | 대기 | | |
| QA-14 | 메뉴 카드 올라온 뒤 그림자가 뚝 생김 | US4 FR-017 | alpha<1 레이어가 바깥 그림자를 잘라냄 | 대기 | | |
| QA-15 | 관리자에서 특정 유저 주간 리포트 수동 발행·푸시 조작 | US8 FR-026~028 | 운영자 푸시 기능 없음 | 대기 | | |
| QA-16 | 친구 요청이 상대 화면에 바로 안 뜸 | US6 FR-022 | 화면 진입·당겨서 새로고침에만 갱신 | 보류 | | 보류: 친구 기능 제거(팀 결정, 2026-11-13). 친구 기능을 앱에서 빼는 작업은 다른 팀원이 진행 중이다 |
| QA-17 | 한 명에게 친구 요청 한 번만 | US6 FR-023 | 서버는 막지만 앱 버튼이 안 잠김 | 보류 | | 보류: 친구 기능 제거(팀 결정, 2026-11-13) |
| QA-18 | 프로필 화면에 체중 입력란 없음 | US5 FR-018 | 2026-11-06에 일부러 지움(001 FR-005a) | 진행 | U5 | 단위 테스트: 프로필 체중 휠 저장 → 011 체중 기록(PROFILE) 한 건. 기기 검증(quickstart Q5-1) 남음 |
| QA-19 | 홈 화면 바로가기(뒤로가기) 버튼 | US3 FR-010 | 하단 탭 없는 화면 다수에 화면 안 버튼 없음 | 대기 | | |
| QA-20 | 프로필 사진 선택 | US5 FR-019~021 | 기능 없음 | 진행 | U5 | 본인 계정에만 저장·표시로 범위 축소(친구 기능 제거, 2026-11-13). 서버 통합 테스트·앱 단위 테스트 통과. 기기 검증(quickstart Q5-2·3) 남음 |
| QA-21 | 개인정보 처리방침 화면 뒤로가기 | US3 FR-012 | 준비 중 placeholder로 떨어짐 | 대기 | | |
| QA-22 | 닉네임 특수문자 방지 | US1 FR-002 | 글자 종류 규칙 없음 | 대기 | | |
| QA-23 | GPS 안 잡혔을 때 경고 문구 | US7 FR-025 | 문구 개정 | 대기 | | |
| QA-24 | 알림 설정 시간 입력 방식 | US1 FR-006 | 시계 다이얼만 있음 | 대기 | | |
| QA-25 | 인터넷 없는데 날씨가 나옴 | US7 FR-024 | 1시간 보관본을 표시 없이 보여 줌 | 대기 | | |
| QA-26 | 닉네임 중복 금지(사용자 추가) | US1 FR-002·003 | 001에서 중복 허용 | 대기 | | |
| QA-27 | 키·몸무게 휠 피커(사용자 추가) | US1 FR-004 | 숫자 타이핑 칸 | 대기 | | |

## 하단 탭 없는 화면 목록 (FR-010)

2026-11-13 `LearnRunNavHost.kt`의 `NO_BOTTOM_BAR`와 `hidesBottomBar`(`settings/*`) 기준으로 확인했다. "시스템 뒤로가기 목적지"는 고친 뒤 기준이고, 지금 동작이 다르면 괄호에 적었다. 뒤에 쌓인 화면이 없으면 `popBackOrStageHome()`으로 홈에 간다(T007).

| 화면 | 화면 안 버튼 | 시스템 뒤로가기 목적지 | 상태 |
| --- | --- | --- | --- |
| 가입 LOGIN 단계(`signup`) | 없음 | 앱 종료 | 예외: 앱 첫 화면이라 돌아갈 곳이 없다 |
| 가입 NICKNAME·BIRTH_DATE·CONSENT 단계(`signup`) | `SignupTopBar` 뒤로(앞 단계) | 앞 단계(지금은 `BackHandler`가 없어 앱 종료) | U3에서 추가(T022, `BackHandler`만) |
| 온보딩 RESUME(`onboarding/resume`) | 없음 | — | 예외: 이어 갈 단계를 고르는 동안만 보이는 로딩 화면이다 |
| 온보딩 EXPERIENCE(`onboarding/experience`) | 없음 | 홈(뒤에 화면 없음, 지금은 앱 종료) | U3에서 추가(T022) |
| 온보딩 RUN_ANSWER·GOAL·WEEKLY_FREQUENCY | `OnboardingFrame` 뒤로 | 앞 단계 | 있음 |
| 온보딩 REMINDER(`onboarding/reminder`) | 없음(앱은 012 `RunReminderPrompt`를 넣어 `ReminderScreen`의 뒤로 키가 빠진다) | 앞 단계 | U3에서 추가(T022) |
| 권한 안내 첫 흐름(`permission`) | 없음(`PermissionFlowRoute`에 `onBack`을 안 넘김) | 홈(뒤에 화면 없음, 지금은 앱 종료) | U3에서 추가(T022) |
| 배터리 안내 첫 흐름(`battery-guide`) | 없음(`onBack`을 안 넘김) | 홈(뒤에 화면 없음, 지금은 앱 종료) | U3에서 추가(T022) |
| 첫 측정 준비(`run-start/assessment/first`)·재측정 준비(`run-start/assessment/reassessment`) | `PreRunHeader` 뒤로·홈 | 이전 화면, 없으면 홈(`BackHandler`) | 있음 |
| 스테이지 달리기 준비(`run-start/stage`) | `PreRunHeader` 뒤로·홈 | 이전 화면, 없으면 홈(`BackHandler`) | 있음 |
| 다음 목표 정하기(`stage/next-goal`) | `LearnRunSettingsPage` 뒤로 | 이전 화면 | 있음 |
| 달리는 중(`run`) | 없음 | 일시정지·종료 버튼으로만 나간다 | 예외: 러닝 중 실수로 나가면 기록이 끊긴다 |
| 첫 측정 결과(`assessment/result/{runId}`, 유효·무효) | 없음(`onClose`를 안 넘김) | 홈(지금은 뒤에 화면이 없어 애니메이션만, QA-12) | U3에서 추가(T021) |
| 재측정 단계(`assessment/level/{runId}`) | 없음 | 홈 | U3에서 추가(T021) |
| 설정 > 프로필(`settings/profile`) | `LearnRunSettingsPage` 뒤로 | 설정 | 있음 |
| 설정 > 운동 목표·주간 빈도(`settings/goal`, `settings/weekly-frequency`) | `LearnRunSettingsPage` 뒤로 | 설정 | 있음 |
| 설정 > 달리기 알림(`settings/notification`) | `LearnRunSettingsPage` 뒤로 | 설정 | 있음 |
| 설정 > 워치·Health Connect(`settings/watch`) | `LearnRunSettingsPage` 뒤로 | 설정 | 있음 |
| 설정 > 권한(`settings/permission`) | `LearnRunSettingsPage` 뒤로 | 설정 | 있음 |
| 설정 > 배터리 안내(`settings/battery`) | 없음(`onBack`을 안 넘김) | 설정 | U3에서 추가(T022) |
| 설정 > 동의 관리(`settings/consent`) | `LearnRunSettingsPage` 뒤로 | 설정 | 있음 |
| 설정 > 개인정보 처리방침(`settings/privacy-policy`) | 없음(`DestinationPlaceholder`로 떨어짐) | 설정 | U3에서 추가(T023) |
| 자리 표시 화면(`DestinationPlaceholder`, 저장소가 없을 때) | `LearnRunTopBar` 뒤로 | 이전 화면, 없으면 홈 | 있음 |

- research R7 목록에 없던 두 곳을 더 찾았다. 온보딩 REMINDER는 앱이 012 화면을 넣으면서 뒤로 키가 빠졌고, 가입 뒤쪽 단계는 화면 안 버튼은 있지만 시스템 뒤로가기가 앞 단계로 가지 않는다. 둘 다 T022에서 같이 고친다.

## 출시 기준 엣지 케이스 (US9)

| 화면 | 빈 상태 | 오프라인 | 연타 | 폴더블 펼침 | 권한 거부 | 백그라운드 전환 |
| --- | --- | --- | --- | --- | --- | --- |
