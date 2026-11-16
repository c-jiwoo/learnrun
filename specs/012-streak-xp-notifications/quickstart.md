# 012 검증 시나리오

구현 후 아래 순서로 검증한다. 샘플 기록은 001 `SampleRunGenerator`(core/fixtures) 시나리오를 debug 앱에서 주입하고, 시각은 debug 메뉴의 고정 Clock(테스트는 주입 Clock)으로 옮긴다. 기준 시간대는 `Asia/Seoul`, 주간 빈도 3, 2026-10-19(월) 주를 첫 판정 주로 둔다.

## 준비

```bash
# 순수 규칙·Room·알람 단위 테스트
cd android
./gradlew :core:domain:test --tests '*engagement*'
./gradlew :core:data:testDebugUnitTest --tests '*engagement*'
./gradlew :feature:engagement:testDebugUnitTest

# 서버 XP 확정·주 병합·설정 저장
cd ../server
docker compose -f compose.yaml up -d
./gradlew test --tests 'com.learnrun.engagement.*'
./gradlew bootRun --args='--spring.profiles.active=local'

# 앱·서버 XP 결과 일치 계약 테스트(같은 fixture)
./gradlew test --tests '*XpRulesContractTest'
```

알람 실기기 검증은 Android 14 이상 기기 하나(정확한 알람 허용·거부 각각)와 Android 12 기기 하나로 한다. `adb shell cmd alarm` 대신 debug 메뉴 "다음 알람 즉시 실행"으로 receiver를 부른다.

## XP

| # | spec 기준 | 샘플 | 확인 | 기대 결과 |
| --- | --- | --- | --- | --- |
| 1 | US1 Independent Test, SC-001 | `MAINTENANCE`(완료), `CHALLENGE_PASS`(승급 반영), `CHALLENGE_FAIL`(완료·실패), 미완료 유지, 주간 초과 4번째 유지(완료), 주간 초과 5번째(미완료) | Room·서버 `xp_awards` | 행 4개. 금액 10, 20(10+보너스 10), 10, 10. 미완료 2건은 행 없음 |
| 2 | US1-1, FR-005 | `MAINTENANCE` | 결과 화면 | 판정 확정 1초 안에 "+10 XP". offline에서도 보임(PROVISIONAL) |
| 3 | US1-2 | `CHALLENGE_PASS` | lines | `CHALLENGE_COMPLETE` 10 + `CHALLENGE_PASS_BONUS` 10 |
| 4 | FR-002 지연 판정 | `LADDER_REPLACED` 뒤 이전 사다리 통과(PASSED, `promotionApplied=false`) | lines | 보너스 없음, 완료 10만 |
| 5 | US1-3, FR-003 | `CHALLENGE_FAIL` | 누적 XP 전후 | 감소 없음 |
| 6 | US1-4 | 미완료 유지 | 결과 화면 | XP 표시 없음 |
| 7 | US1-6, FR-004 | `OFFLINE_PENDING` → 연결 → `DUPLICATE_MUTATION`으로 같은 run 3회 sync, 두 번째 기기에서도 sync | 서버 행 수 | runId당 1행. 앱 PROVISIONAL이 CONFIRMED로 바뀌고 금액 동일 |
| 8 | FR-001 측정 | `FIRST_VALID`, `INVALID_ASSESSMENT`(endReason USER), 측정 `PERMISSION_REVOKED` | 행 | 유효·무효 모두 `ASSESSMENT_COMPLETE` 10, 권한 회수는 없음. 주간 완료 수·연속 기록에 영향 없음 |
| 9 | FR-003 사다리 교체 | `LADDER_REPLACED` | 교체 전후 누적 XP | 동일 |

## 연속 기록

| # | spec 기준 | 샘플·시각 | 확인 | 기대 결과 |
| --- | --- | --- | --- | --- |
| 10 | US2 Independent Test, SC-002 | 3주 인정 수 3·3·2, Clock을 4주째 월요일 00:01로 | `StreakSummary` | 1주째 세 번째 기록 저장 즉시 1, 2주째 세 번째 기록 저장 즉시 2 → 3주째 끝 0, best 2 |
| 11 | US2-2 | 4주 연속 성공 후 2회 | 상태 | 주가 끝나기 전까지 current 4, 주가 끝나면 0, best 4 유지 |
| 11a | US2-1, FR-007 | 연속 4주, 이번 주 2회 → 세 번째 인정 run 판정 확정 | 홈·011 상단, 009 결과 | 결과 화면을 닫고 홈·011에서 "연속 5주", best 5. 결과 화면에는 연속 기록 표시 없음. 일요일이 끝나도 6이 되지 않음 |
| 12 | US2-3, FR-011 | 이번 주 2회 | 011 상단·홈 상단 | 011 "이번 주 2/3, 연속 N주", 홈 "N주 연속"과 누적 XP. 숫자가 004 화면 완료 수와 같다 |
| 12a | US2-8, FR-025 | 이번 주 세 번째 인정 run 뒤 홈 | 목표 달성 카드 | 카드 한 번 표시(3/3, 연속 N주, 알림 켜짐이면 "이번 주 러닝 알림은 쉬어요"). 닫거나 앱을 나갔다 와도, 네 번째 run 뒤에도 그 주에는 다시 안 뜸. 다음 주 목표 달성 때 다시 뜸 |
| 13 | US2-4, FR-010 | 도전 실패(인정)로 3회 | 주 결과 | success |
| 14 | US2-5 | `LADDER_REPLACED` 주 포함 | 주 행 | 이전 주 결과·best 그대로 |
| 15 | US2-6, FR-009 | 수요일에 빈도 3→4 예약 | 이번 주·다음 주 행 | 이번 주 `weeklyFrequency=3`, 다음 주 4 |
| 16 | US2-7, FR-024 | 일요일에 오프라인으로 달린 run이 3일 뒤 서버에 반영 | 지난주 행 | EVALUATED false → true, current 복구 |
| 17 | US2-7 | 같은 run이 8일 뒤 도착 | 지난주 행·XP | FINAL 그대로, XP만 적립 |
| 18 | Edge(자정 걸침) | 일 23:50 시작·월 00:20 종료 | 소속 주 | 일요일 주에 포함 |
| 19 | FR-012 | 앱 3주 꺼둔 뒤 실행 | 주 행 | 지난 주를 순서대로 판정, 2주 이상 실패면 0. 매 실행 결과 동일 |
| 20 | Edge(시간대) | `TIMEZONE_CHANGED` | 주 행 | 기존 run 소속 주 이동 없음 |
| 21 | R3 병합 | 기기 A·B가 같은 주를 false/true로 sync | 서버 행 | success true, completedCount max, best max. 반대 순서도 같은 결과 |
| 22 | R3 검증 | run sync 전에 success=true 주 전송 | 항목 결과 | `RUNS_NOT_SYNCED`, 앱 `PENDING_SERVER` → run sync 뒤 재전송 `MERGED` |
| 23 | Edge(미반영 기록) | 주 종료 시 offline run 1개 포함 3회 | 로컬 결과 | success(기기 기록 기준) |

## 알림

| # | spec 기준 | 설정·상태 | 확인 | 기대 결과 |
| --- | --- | --- | --- | --- |
| 24 | US3-1, FR-014 | 월·수·금 07:00 켜짐, 권한 허용, 스테이지 있음, 수요일, 이번 주 1회 | 07:00 알림 | 제목 "LearnRun", 본문 "오늘은 기록 유지 러닝 날이에요"(004 다음 기본 종류). `reminder_logs` SENT |
| 25 | US3-2 | 수요일 06:30 run 시작 | 07:00 | 알림 없음, `SKIPPED_RAN_TODAY` |
| 26 | US3-3, FR-016 | 한 달 전 같은 날짜 3.2km run | 알림 펼침 | 접힌 상태는 본문에 그날 문구만 보이고, 펼치면 다음 줄에 "한 달 전 오늘은 3.2km를 {분}분 달렸어요"가 보인다. action button 없음 |
| 27 | Edge(없는 날짜) | 오늘 3/31 | 알림 | 돌아보기 없음 |
| 28 | Edge(두 번) | 한 달 전 같은 날 2회 | 펼친 돌아보기 줄 | 거리·시간 합계 |
| 29 | US3-4, FR-017 | API 33 기기에서 권한 거절 | 07:00, 설정 화면 | 예약 없음, 설정 화면에 권한 안내. 켜짐 상태 유지 |
| 30 | US3-5, FR-018 | 24·26의 알림 | 알림 탭 | 둘 다 005 시작 화면 |
| 31 | US3-6, SC-003 | 같은 날 알람 두 번 실행 | logs | `firedAt`이 다른 두 행. 두 번째 `SKIPPED_ALREADY_SENT`, 서버에도 두 행 |
| 32 | US3-7, FR-015 | 이번 주 3/3, 한 달 전 기록 있음 | 07:00 | 알림·단독 돌아보기 모두 없음, `SKIPPED_WEEK_DONE`. 설정 화면 "이번 주 목표를 채웠어요" + 다음 주 예정 |
| 33 | US3-8 | 32 다음 주 월요일 07:00, 조건 충족 | 알림 | 다시 켜지 않아도 옴 |
| 34 | FR-013 | 스테이지 없음(첫 측정 전) | 07:00 | `SKIPPED_NO_STAGE`, 재측정 권유 알림 없음 |
| 35 | Edge(꺼진 휴대폰) | 06:50 전원 끔 → 08:10 켬 | 그날 | 부팅 후 다음 선택 요일로 재예약, 그날 알림 없음 |
| 36 | R7 늦은 알람 | 예정보다 61분 늦게 receiver 실행 | logs | `MISSED_LATE` |
| 37 | SC-003 정확한 알람 | Android 14, 정확한 알람 허용 / 거부, Android 12 | 표시 지연 | 허용 기기(`exact=true`) 5분 이내, 거부 기기(`exact=false`) 60분 이내 |
| 38 | FR-026, SC-003 | 기기 A에서 켬 → 기기 B에서 시간 변경 저장 → A를 foreground로 | 두 기기 예약 | 저장 직후 B만 예약. A는 복귀 때 설정을 받아 예약 취소(`NOT_NOTIFICATION_DEVICE`). 그 뒤 A에서 알림 0건 |
| 38a | FR-026 Edge | 38에서 A를 열지 않고 A의 예약 시각이 B보다 먼저 옴 | A 알림 | A에서 한 번 갈 수 있음(spec이 허용). B는 서버 `lastSentOn`을 받았으면 그날 보내지 않음 |
| 39 | Edge(탈퇴) | 두 기기 로그인 상태에서 삭제 | 알람·logs | 삭제한 기기 즉시 취소, 다른 기기는 다음 API 호출의 401에서 취소 |

## 알림 설정

| # | spec 기준 | 조작 | 기대 결과 |
| --- | --- | --- | --- |
| 40 | US4-1, FR-020 | 온보딩 주간 빈도 3 저장 후 알림 설정 첫 화면 | 꺼짐, 요일 미선택, 시간 07:00 표시만(저장 안 됨) |
| 41 | US4-6 | 온보딩 "러닝 알림을 받을까요?"(002가 넣은 012 `RunReminderPrompt`) 건너뛰기 | 꺼짐 유지, 온보딩 완료. `save` 호출·`PUT /me/notification-settings` 요청 0건, 권한 요청 없음. `GET /me/notification-settings`는 기본값(enabled=false, 시간 null, 요일 빈 목록) |
| 42 | US4-7 | "매일" + 19:00 저장 | days 1~7, 매일 19:00 예약. 요일 수를 빈도로 제한하지 않음 |
| 43 | US4-2, FR-021 | 19:00, 화·목·토 저장 | "다음 알림: 화요일 19:00". "이렇게 와요"에 화요일 문구(004 그날 기본 종류, 한 달 전 같은 날짜 기록이 있으면 돌아보기) |
| 43a | FR-021 | 꺼짐 / 권한 없음 | 미리보기 없음 |
| 44 | US4-4, FR-023 | 월·수·금 → 화·목·토 | 기존 예약 취소, 새 예약 하나만(PendingIntent 1개) |
| 45 | US4-3 | 끄기 | 예약 취소, 돌아보기도 없음 |
| 46 | US4-5 | 요일 없이 켜고 저장 | "최소 하루는 골라 주세요" 안내, 저장 안 됨. 서버 직접 호출 시 422 `DAYS_REQUIRED` |
| 47 | FR-022 | 기기 A에서 저장 → 기기 B 설정 화면 | 같은 시간·요일·켜짐. 기기 선택 UI 없음 |
| 48 | FR-020 | OS 알림 권한만 허용 | 알림 꺼짐 그대로 |
| 49 | SC-006 | 사용자 검증 5명 이상 | 설정 변경 저장까지 1분 이내 95% |

## 수동 API 확인 예

```bash
curl -s -X PUT -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"mutationId":"'$(uuidgen)'","enabled":true,"notificationTime":"19:00:00","notificationDays":[2,4,6],"notificationDeviceId":"'$DEVICE_ID'"}' \
  http://localhost:8080/api/v1/me/notification-settings
# 기대: 200, enabled=true, notificationDays=[2,4,6], notificationDeviceId=$DEVICE_ID

curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/me/xp-awards
# 기대: runId당 1행
```

## 지표 확인

- SC-003: `reminder_logs`의 `postedAt - scheduledFor`, `exact=true`는 5분 이내, `exact=false`는 60분 이내 비율. 같은 기기·날짜 SENT 2건 이상 0. 알림 기기가 바뀐 뒤 이전 기기가 설정을 받은 다음의 SENT 0.
- SC-004: SENT 날짜의 run 비율 vs 알림 꺼진 사용자의 일별 run 비율.
- SC-005: `streak_weeks`에서 4주 연속 success 직후 주에 인정 run 1회 이상 비율.
