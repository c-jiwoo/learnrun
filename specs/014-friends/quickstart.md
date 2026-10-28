# 014 검증 시나리오

구현 후 아래 순서로 검증한다. 계정은 A·B·C 셋을 쓴다. 서버 테스트는 Testcontainers에서 seed로 만들고, 앱 검증은 fake flavor(`FakeFriendsApi`의 계정 전환)나 개발 서버에 가입한 테스트 계정으로 한다. 달리기 기록은 001 `SampleRunGenerator`(core/fixtures) 표본을 debug 앱에서 주입하고 일반 `runs:sync`로 올린다. 기준 시간대는 `Asia/Seoul`이다. 서버 시각은 테스트에서 주입 `Clock`으로 옮긴다.

FCM 실제 전송은 Firebase 프로젝트·service account와 014 Phase 6(token 등록·`FcmSender`·`LearnRunMessagingService`, research R3)이 준비된 뒤에만 확인할 수 있다. 그 전에는 서버를 `learnrun.friends.push.provider=log`(기본)로 띄우고 로그의 payload로 확인한다.

## 준비

```bash
# 순수 규칙 단위 테스트(알림 판정·코드 생성·첫 친구 질문)
cd android
./gradlew :core:domain:test --tests '*friends*'
./gradlew :core:data:testFakeDebugUnitTest --tests '*friends*'
./gradlew :feature:friends:testDebugUnitTest
./gradlew :core:domain:checkCoachPhrases

# 서버 요청·차단·상한·알림 판정
cd ../server
docker compose -f compose.yaml up -d
./gradlew test --tests 'com.learnrun.friends.*'
./gradlew bootRun --args='--spring.profiles.active=local --learnrun.friends.push.provider=log'
```

앱에서 친구 기능을 보려면 debug 빌드의 `AppFeatureFlags.friendsEnabled`를 켠다. 링크 검증은 `adb shell am start -a android.intent.action.VIEW -d "learnrun://friend?code=ABCD2345"`로 custom scheme을 먼저 확인하고, App Links는 assetlinks 배포 뒤 확인한다(research R5).

## 친구 맺기·정리 (US1)

| # | spec 기준 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 1 | US1-1, FR-001 | A가 친구 탭을 연다 | 8자 코드, "코드 복사", "링크 공유". 공유 시트에 `https://.../f/{code}` |
| 2 | US1-2, FR-002, FR-025 | B가 A의 코드를 소문자·하이픈 섞어 입력 | 201 REQUESTED. B 화면 "요청 보냄", A에게 `FRIEND_REQUEST_RECEIVED`(로그) |
| 3 | US1-3, FR-003, FR-025 | A가 수락 | 양쪽 목록에 서로 보임. B에게 `FRIEND_REQUEST_ACCEPTED` |
| 4 | US1-4, FR-008 | C→A 요청, A가 거절, C가 다시 요청 | A 목록에서 사라짐. C 화면은 "요청 보냄" 유지, 재요청은 409 `FRIEND_REQUEST_ALREADY_SENT`. Clock을 요청 뒤 30일+1분으로 옮기면 C의 보낸 요청이 사라지고 재요청 201 |
| 5 | US1-5 | A가 B 삭제 | 양쪽 목록에서 사라짐. B에게 메시지 없음. B가 다시 요청하면 201 |
| 6 | US1-6, FR-005 | A·B 친구 상태에서 A가 B 차단 | 친구 관계 삭제. B의 요청은 403 `FRIEND_REQUEST_NOT_ALLOWED`. B 화면에서 A는 삭제됐을 때와 똑같이 사라짐 |
| 7 | US1-9 | C→A 요청, A가 받은 요청에서 C 차단 | A 목록에서 요청 사라짐. C 화면은 만료 전까지 "요청 보냄"(거절과 구분 안 됨). 만료 뒤 재요청 403 |
| 8 | US1-10, FR-005 | A가 설정 > 친구 > 차단 목록에서 B 해제 | 목록에서 빠짐. 친구 관계 없음. B가 다시 요청할 수 있음 |
| 9 | US1-7, FR-006 | A의 친구 50명 seed 뒤 A가 요청 / 51번째 요청을 A가 수락 / 상대가 50명인 요청을 A가 수락 | 409 `FRIEND_LIMIT_REACHED` / 같은 code / 409 `PEER_FRIEND_LIMIT_REACHED`, 요청은 남음 |
| 10 | Edge Cases, FR-007 | A가 자기 코드 입력 / 이미 친구인 B의 코드 입력 / 차단한 C의 코드 입력 | 422 `OWN_FRIEND_CODE` / 409 `ALREADY_FRIENDS` / 422 `PEER_BLOCKED_BY_ME` |
| 11 | Edge Cases 맞요청 | A→B, B→A를 두 스레드로 동시에 | 친구 관계 1행. 한쪽은 REQUESTED 다른 쪽은 BECAME_FRIENDS, 또는 순서대로 처리돼 결과적으로 친구 |
| 12 | FR-009 | A가 코드 재발급 뒤 B가 이전 코드 입력 | 404 `FRIEND_CODE_NOT_FOUND`. 기존 친구는 그대로 |
| 13 | US1-8, FR-010 | A의 링크를 앱 없는 기기에서 열기 / 앱 있는 기기에서 열기 | 안내 페이지(설치 안내·코드 복사) / 요청 화면에 코드가 채워짐. 로그인 전이면 로그인·온보딩 뒤 열림 |
| 14 | FR-024, R11 | B가 계정 삭제 | A 목록·받은 요청·차단 목록에서 B가 즉시 사라짐. B의 코드로 요청하면 404 |
| 15 | R12 | 한 계정이 24시간 안에 21번째 요청 / 없는 코드 11번 | 429 `RATE_LIMITED`, Retry-After |

## 친구 러닝 알림 (US2)

A는 "내 달리기 알리기" 켜짐, B·C는 A의 친구이고 "친구 달리기 알림 받기" 켜짐이 기본 상태다.

| # | spec 기준 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 16 | US2-1, US2-2, FR-011, FR-012 | A의 이동 시간 32분 23초 run 반영 | B·C에게 `FRIEND_RUN_FINISHED`, `friend.run_finished.today`, `minutes=32`. payload에 거리·페이스·runId 없음. `friend_run_checks.outcome=SENT` |
| 17 | US2-3, FR-013 | 같은 날 A의 두 번째 run | 메시지 없음, `SKIPPED_DAY_USED` |
| 18 | US2-9, FR-014 | A의 이동 4분 59초 run 뒤 같은 날 6분 run | 첫 번째 `SKIPPED_SHORT`, 두 번째 `SENT` |
| 19 | US2-4 | A가 공개를 끈 뒤 run | 메시지 없음, `SKIPPED_PRIVATE`. 같은 날 공개를 켜고 다음 run을 하면 `SENT` |
| 20 | US2-5 | B가 수신을 끈 뒤 A의 run | C에게만 감 |
| 21 | US2-6 | B가 A를 차단한 뒤 A의 run | B에게 안 감 |
| 22 | US2-8, FR-015 | A가 오프라인으로 끝내고 1시간 뒤 반영 | 반영 시점에 `SENT`, 날짜는 run 시작 날짜 |
| 23 | US2-10, FR-015 | 23:50 종료, 다음 날 00:30 반영 / 종료 6시간 1분 뒤 반영 | `friend.run_finished`("오늘" 없음) / `SKIPPED_LATE`, 그날 묶음 안 씀 |
| 24 | R2 보충 재반영 | 16번 run의 TRACKING 보충(`supplementTracking`)이 다시 반영 | 추가 메시지 없음(run당 판정 한 번) |
| 25 | US2-7, FR-016 | B가 알림을 누름 | 친구 탭이 열림. A의 기록·상세로 가는 경로 없음 |
| 26 | Edge Cases 닉네임 | A가 닉네임을 바꾼 뒤 run | 새 닉네임으로 감 |
| 27 | Edge Cases 시간대 | A가 `America/Los_Angeles`에서 run, B는 서울 | 날짜·"오늘"은 A의 시간대 기준 |
| 28 | R3 계정 대조 | B 기기에서 D 계정으로 바꿔 로그인한 뒤 B 대상 메시지 수신 | `accountHint`가 달라 표시 안 함 |

## 설정 (US3)

| # | spec 기준 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 29 | US3-1, FR-019 | 새로 가입한 계정의 설정 > 친구 | 알리기 꺼짐, 받기 켜짐 |
| 30 | US3-2, FR-020 | 첫 친구 요청을 수락 / 두 번째 친구 수락 | "달리기를 끝내면 친구에게 알릴까요?" 한 번 / 안 물음 |
| 31 | US3-2, FR-020 | 요청한 쪽이 첫 친구를 얻은 뒤 수락 알림을 누르거나 친구 탭을 엶 | 한 번 물음 |
| 32 | US3-3, US3-4 | 알리기·받기를 각각 끔 | 16번 절차에서 메시지가 안 감 |
| 33 | US3-5, FR-022 | OS 알림 권한 거부 또는 `friends` 채널 끔 | 받기 항목 옆 "알림 권한이 없어 받을 수 없어요"와 설정 이동 |
| 34 | US3-6, FR-021 | 기기 1에서 바꾼 뒤 기기 2 로그인 | 같은 값. 첫 친구 질문도 다시 안 물음 |
| 35 | 오프라인 | 비행기 모드에서 설정 토글 / 요청 보내기 | 토글은 저장되고 연결 뒤 반영 / "인터넷에 연결하면 할 수 있어요" |

## push 기기 (Phase 6, research R3)

| # | spec 기준 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 36 | R3 | A가 로그인 | `PUT /me/push-devices/{deviceId}` 204, `push_devices` 1행. 응답·로그에 token 원문 없음 |
| 37 | R3 | 같은 기기에서 B로 바꿔 로그인 | A 행이 지워지고 B 행만 남음(같은 token) |
| 38 | R3 | A가 로그아웃 | `DELETE` 204, A 행 없음. 실패해도 로그아웃은 됨 |
| 39 | R11 | A가 계정 삭제 | A의 `push_devices` 행이 바로 지워지고, A에게 가던 친구 알림이 더 가지 않음 |
| 40 | R3 실패 처리 | fake FCM transport가 `UNREGISTERED`를 돌려줌 / `UNAVAILABLE` 두 번 뒤 성공 | 그 행 삭제 / 세 번째 시도에서 전송, 원래 요청은 모두 성공 |
| 41 | US2 실기기 | Firebase 프로젝트 준비 뒤 `push.provider=fcm`, 기기 두 대 | 요청·수락·달리기 알림이 실제로 오고, 탭하면 친구 탭이 열림 |

## 개인정보 (FR-023)

- 친구 화면, 알림, API 응답 어디에도 상대의 기록·위치·경로·체중·심박·체크인이 없는지 `FriendsHome`·`BlockList` schema(`additionalProperties: false`)와 FCM payload 검사 테스트로 확인한다.

## 실행 기록 (T072, 2026-10-28)

- 코드: `014-friends/p7`(origin/dev `8bac2a81` 위 T066~T078 커밋). 서버는 로컬 embedded PostgreSQL 테스트, 앱은 에뮬레이터 `sdk_gphone64_x86_64`(API 35)에 fake debug APK, 안내 페이지는 개발 서버 `learn-run.run`.
- 자동 테스트: 서버 `./gradlew test --tests 'com.learnrun.friends.*'` 86개 통과. 앱 `:core:domain:test --tests '*friends*'`, `:core:data:testFakeDebugUnitTest --tests '*friends*' --tests '*AuthRepositoryImplTest*'`, `:feature:friends:testDebugUnitTest`, `:app:testFakeDebugUnitTest --tests '*LearnRunMessagingServiceTest*'` 85개 통과, `checkCoachPhrases` 통과.
- 실기기 두 대·Google 로그인 계정·Firebase 프로젝트가 없어 server flavor 화면 흐름과 실제 FCM 전송은 돌리지 않았다. 그 항목은 아래 표에 "미실행"으로 남긴다(사용자 결정으로 T072는 이 범위로 닫는다).

| # | 방법 | 결과 |
| --- | --- | --- |
| 1 | 에뮬레이터 | 통과. 코드 `ABCD2345`, 코드 복사·링크 공유. 공유 시트 문구 "LearnRun에서 같이 달려요. 친구 코드: ABCD2345" + `https://learn-run.run/f/ABCD2345` |
| 2 | 서버 `FriendRequestFlowIntegrationTest`(요청 응답 표), `FriendCodeGeneratorTest`(정규화) + 에뮬레이터 | 통과. 소문자 `bcde3456` 입력이 `BCDE3456`으로 바뀌고 "민지님에게 친구 요청을 보냈어요", 친구 탭 "보낸 요청"에 "요청 보냄". 요청 알림 발행은 서버 테스트로 확인 |
| 3, 4, 5, 12 | 서버 `FriendRequestFlowIntegrationTest`, `FriendBlockIntegrationTest` | 통과(수락·push, 거절 뒤 409·만료 뒤 재요청, 삭제 뒤 재요청, 코드 재발급 뒤 이전 코드 404) |
| 6, 7, 8 | 서버 `FriendBlockIntegrationTest`, `FriendRequestFlowIntegrationTest` | 통과 |
| 9, 11 | 서버 `FriendRequestConcurrencyTest` | 통과(상한 50, 내 상한·상대 상한, 맞요청 동시 처리 1행) |
| 10 | 서버 `FriendRequestFlowIntegrationTest`(요청 응답 표) | 통과 |
| 13 | 에뮬레이터 + 개발 서버 | 일부 통과. 로그인 전 `learnrun://friend?code=bcde3456`을 받으면 가입·온보딩 뒤 친구 추가 화면에 `BCDE3456`이 채워져 열림. `https://learn-run.run/f/CDEF4567`은 Chrome에서 안내 페이지(코드·앱에서 열기·코드 복사·설치 안내)가 200으로 나오고, 형식이 틀린 코드는 404. "앱에서 열기"는 운영 패키지 `com.learnrun` 대상이라 fake 빌드로는 확인 못 함. App Link 바로 열기는 T070(서명 키 반영) 뒤 |
| 14, 15 | 서버 `FriendAccountDeletionAndRateLimitTest` | 통과 |
| 16~24, 26, 27 | 서버 `FriendRunNotificationPolicyTest`, `FriendRunNotifierIntegrationTest`, `FriendPushMessageTest`, `LoggingFriendPushPublisherTest` | 통과(log provider로 payload 확인) |
| 25 | 에뮬레이터(debug 알림 미리보기) | 통과. 처음에는 debug 빌드에서 알림을 누르면 런처가 여럿이라 debug "샘플 주입" 화면이 열렸다. debug manifest에서 `MainActivity`에 `INFO` category를 붙여 고친 뒤, 설정 탭에 있다가 알림을 누르면 친구 탭이 열림. release는 런처가 하나라 해당 없음 |
| 28 | 앱 `FriendPushHandlerTest` | 통과(accountHint가 다르면 표시 안 함) |
| 29 | 에뮬레이터 | 통과. 새 계정 설정 > 친구에서 알리기 꺼짐, 받기 켜짐 |
| 30, 31 | 앱 `FriendSharePromptPolicyTest`, `FriendSettingsViewModelTest`(친구 탭 첫 친구 질문 포함) | 통과. 화면에서 첫 친구 질문은 fake에서 상대 계정으로 수락할 수 없어 미실행 |
| 32 | 서버 `FriendRunNotifierIntegrationTest` | 통과(받기 끈 사람 제외, 비공개 SKIPPED_PRIVATE) |
| 33 | 에뮬레이터 + 앱 `FriendSettingsViewModelTest`·`FriendSettingsUiTest` | 통과. 권한 없으면 "알림 권한이 없어 받을 수 없어요"와 "알림 설정 열기", 허용하면 사라짐 |
| 34 | - | 미실행(기기 두 대·서버 계정 필요) |
| 35 | 앱 `FriendRepositoryImplTest`, `FriendsViewModelTest` | 통과(오프라인이면 캐시 유지·Offline 문구). fake flavor는 네트워크를 쓰지 않아 비행기 모드에서도 요청이 성공하므로 에뮬레이터로는 확인 못 함 |
| 36, 37, 39 | 서버 `PushDeviceIntegrationTest`, 앱 `PushTokenRegistrarTest` | 통과 |
| 38 | 서버 `PushDeviceIntegrationTest`, 앱 `AuthRepositoryImplTest`·`PushTokenRegistrarTest`(T078) | 통과. 로그아웃 직전 `DELETE`, 실패해도 로그아웃 |
| 40 | 서버 `FcmSenderTest` | 통과 |
| 41 | - | 미실행(Firebase 프로젝트·`google-services.json`·service account 없음) |
