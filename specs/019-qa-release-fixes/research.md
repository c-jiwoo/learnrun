# Research: 019 출시 기준 QA 지적사항 반영

2026-11-13, origin/dev `6e6df017c` 기준으로 코드를 다시 확인했다. 각 항목은 결정 · 이유 · 검토한 대안 순서로 적는다.

## R1. 입력 순간 검증을 어디에 둘까 (QA-01·03·22)

- **결정**: `core/designsystem`의 `LearnRunTextField`에 `inputFilter: ((old: String, new: String) -> String?)?`와 `maxLength: Int?`를 더한다. 필터가 null을 돌려주면 그 입력을 버리고 이전 값을 유지한다. 칸별 규칙은 `core/domain`의 순수 함수(`InputFilters`)로 두고 단위 테스트한다. 프로필 화면의 별도 `InsetField`도 같은 파라미터를 받는다.
- **이유**: 지금 칸마다 ViewModel `on*Change`에서 따로 자르고 있어 규칙이 흩어져 있다. 디자인 시스템 칸 하나가 받으면 모든 화면에 같은 동작이 생긴다.
- **한글 조합**: `BasicTextField`의 String 버전은 조합 중 글자를 `onValueChange`로 넘긴다. 닉네임 필터는 완성형(가-힣) 외에 호환 자모(ㄱ-ㅎ, ㅏ-ㅣ)도 입력 중에는 통과시키고, 저장 검증(`User.validate`)에서 홑자모를 막는다.
- **대안**: `TextFieldState` + `InputTransformation`(Compose 1.7) — 칸 API 전체를 바꿔야 해서 이번 범위에 비해 크다.

## R2. 휠 피커 (QA-24·27, FR-004·006)

- **결정**: `core/designsystem`에 `LearnRunWheelPicker`(값 목록·선택 index·`onSelect`, `LazyColumn` + `rememberSnapFlingBehavior`, 보이는 줄 5개)와 이를 묶은 `LearnRunNumberWheelSheet`(정수부·소수부 두 열, 단위 표시)와 `LearnRunTimeWheel`(오전/오후·시·분 세 열)를 만든다. 알림 시간 시트는 "휠 / 직접 입력" 두 탭을 둔다. 직접 입력은 `LearnRunTextField` 두 개(시 1~12, 분 00~59)와 오전/오후 토글이고 R1 필터를 쓴다.
- **토큰**: DESIGN.md에 휠 줄 높이·선택 줄 배경·흐림 단계가 없으므로 DESIGN.md에 먼저 추가한다(`sizes.wheelRow` = 44dp, 선택 줄은 `colors.surfaceSunken`, 위아래 페이드는 `colors.surface` 그라데이션).
- **이유**: Material3에는 휠 피커가 없다. 키(100.0~250.0, 1501개), 몸무게(30.0~200.0)를 한 열로 두면 너무 길어서 정수·소수 두 열로 나눈다.
- **대안**: 외부 라이브러리 — 의존성 추가와 디자인 토큰 맞추기 부담으로 제외.

## R3. 닉네임 규칙과 중복 (QA-22·26)

- **결정**: 허용 글자 `^[가-힣A-Za-z0-9]{2,12}$`(NFC 뒤 검사). 서버에 `users.nickname_key`(소문자 NFC) 컬럼을 두고 모든 행 대상 유일 인덱스를 건다. `users` 행은 실제 삭제(AccountPurgeJob) 전까지 남으므로 탈퇴 대기 중인 닉네임은 실제 삭제 뒤 풀린다(spec Edge Case와 같음).
- **기존 데이터 정리(V52)**: 허용하지 않는 글자는 지우고, 2자 미만이 되면 `러너` + 숫자. 겹치면 `created_at` 순서로 두 번째부터 뒤에 숫자를 붙여 12자 안에 맞춘다. 바뀐 행은 `nickname_migration_v52_backup(user_id, old_nickname, new_nickname, changed_at)`에 남긴다.
- **중복 확인 API**: `GET /api/v1/nicknames/availability?nickname=` → `{available, reason: TAKEN|INVALID|null}`. 가입 전(토큰 없음)에도 불러야 해서 인증 없이 열고 IP당 분당 30회로 제한한다. 그래서 누구나 닉네임 존재 여부를 알 수 있지만, 닉네임은 숨기는 값이 아닌 공개 정보라 허용한다. 저장 때는 서버가 409 `NICKNAME_TAKEN`을 돌려준다(가입 `POST /auth/google`, 프로필 `PATCH /me/profile`).
- **대안**: 클라이언트만 확인 — 동시 저장을 막지 못한다.

## R4. 로그인 계정 선택 두 번 (QA-02)

- **결정**: 서버는 409 `SIGNUP_REQUIRED` 때 트랜잭션이 롤백되어 challenge를 다시 쓸 수 있다(`SignupIntegrationTest:227`). 앱 `AuthRepositoryImpl.signIn`이 409 `SIGNUP_REQUIRED`일 때 `pending`을 지우지 않게 하고, `SignupViewModel.submitConsent`는 새 `credential()` 대신 보관한 credential로 다시 보낸다. challenge TTL 10분이 지나면(가입을 오래 미룬 경우) 그때만 credential을 새로 받는다.
- **대안**: 서버 signup ticket — 서버가 이미 지원하므로 불필요.

## R5. 타이머 하나로 맞추기 (QA-06·07·13)

- **결정**: `RunEngine.advance`에서 `motion.stopped`이면 `movingMs`를 더하지 않는다. 러닝 화면의 큰 숫자(`RemainingCard` 남은 시간이 없을 때), `liveStats`, `pausedStats`, `ExpandedMap` 큰 숫자·통계를 `movingMs`로 바꾼다. 남은 시간(`Remaining.Time`)은 원래 움직인 시간 기준으로 계산하는지 확인하고, 경과 시간 기준이면 같이 바꾼다. `AssessmentEndPolicy`의 HUD 시간도 `movingMs`로 바꾼다. `elapsedMs`는 기록·결과 화면 "총 시간"에만 남긴다.
- **첫 측정 멈춤**: `EngineTick.stoppedForMs`를 snapshot에 올려 첫 측정 HUD에 "멈췄어요 · N초 뒤 측정이 끝나요"를 보여 준다. 일시정지 중에는 `stoppedForMs`를 늘리지 않는다.
- **주의**: 006 FR-038 연속 이동(`tracker`)은 이미 멈춤을 빼고 있어 바뀌지 않는다. 008·009가 쓰는 `movingMs` 값이 줄어드는 영향은 단위 테스트(`RunEngineTest`)로 확인한다.
- **영향**: 저장되는 `Tracking.movingMs`가 멈춘 시간만큼 줄어든다. 사용처는 모두 `movingMs`를 그대로 쓴다. "이동 시간"은 006 FR-031대로 멈춤을 뺀 값이어야 하고, 지금까지는 화면·저장 값만 멈춤을 넣고 판정은 STOPPED_EXCLUDED 구간으로 따로 빼서 둘이 어긋났다.
  - 009 짧은 기록(`ShortRunPolicy`): 워밍업 3분은 008 워밍업 제외와 같은 기준이라 실제로 움직인 시간으로 센다. 신호 대기로 경과는 5분이어도 움직인 시간이 3분 미만이면 지우는 것이 의도다. 거리 500m 기준은 그대로라 거리를 달린 기록은 보류 대상으로 남는다(`ShortRunPolicyTest`).
  - 008 `PersistenceGate`: 피로 조건의 지속 시간은 달린 시간으로 잰다. 멈춰 선 시간으로 2분을 채워 피로 신호가 열리지 않는다(`PersistenceGateTest`).
  - 004 `JourneyBasisRules`: 연속 거리가 없는 기록은 거리 × 연속/이동 시간으로 환산한다. 거리는 원래 멈춤을 빼고 쌓으므로 이동 시간도 멈춤을 빼야 실제 달린 비율이 된다(`JourneyRulesTest`).
  - 평균 페이스·칼로리·기록 화면 "이동 시간"·주간 리포트도 멈춤을 뺀 값을 쓴다. 경과 시간(`elapsedMs`)은 바뀌지 않는다.
  - 멈춤 확정 전 느려진 약 4초는 되돌리지 않아(화면 타이머가 뒤로 가지 않게) 구간 기준 값보다 그만큼 길 수 있다.

## R6. 지도 카메라 (QA-05)

- **결정**: Kakao Maps SDK 2.15.2의 `moveCamera(update, CameraAnimation.from(durationMs))`를 쓴다. 화면 위아래 여백만큼의 중심 보정(`CameraShift`)은 move-end에서 다시 옮기지 않고 목표 좌표를 미리 계산해 한 번에 옮긴다. 정확도 20m 초과 위치와 직전 카메라 목표에서 정확도 반경 안으로만 움직인 위치는 카메라를 옮기지 않는다(경로 선은 그대로).
- **정확도 나쁨이 이어질 때**: 정확도 20m 초과 위치라도 카메라 목표에서 50m(초안 값)와 정확도 반경보다 멀어지면 옮긴다. 빌딩 숲에서 정확도 25~40m가 몇 분 이어지면 지금 위치 표시가 화면 밖으로 나갔다가 정확도가 좋아지는 순간 크게 튀기 때문이다(MR 리뷰).
- **확인 필요**: `CameraAnimation.from` 오버로드는 구현 때 aar로 확인한다.

## R7. 뒤로가기 (QA-12·19·21)

- **결정**: 하단 탭이 숨겨진 화면 중 화면 안 버튼이 없는 곳 — `PERMISSION`, `BATTERY_GUIDE`(첫 흐름·설정 둘 다), `AssessmentRoutes.RESULT`, `AssessmentRoutes.LEVEL`, `settings/privacy-policy`, `SIGNUP` LOGIN 단계, 온보딩 EXPERIENCE — 에 `LearnRunTopBar`(또는 `LearnRunSettingsPage(onBack)`)를 넣고 같은 동작의 `BackHandler`를 단다. 뒤에 쌓인 화면이 없으면 홈(`goStageHome`)으로 간다. `DestinationPlaceholder`에도 뒤로가기를 넣는다.
- **예외**: `RUN`(러닝 중, 일시정지·종료 버튼으로만 나간다), `SIGNUP` LOGIN(첫 화면, 시스템 뒤로가기는 앱 종료) — 화면 목록은 checklists/qa.md.

## R8. 검은 깜빡임 (QA-08)

- **결정**: 첫 측정 run 종료 때 RUN → `report/{runId}` → `assessment/result/{runId}`로 두 번 넘어가는 동안 `ReportRoutes.RESULT`가 `NO_BOTTOM_BAR`에 없어 한 프레임 하단 탭과 padding이 생긴다. 첫 측정·재측정 run이면 RUN에서 바로 `AssessmentRoutes.RESULT`로 가고, Scaffold `containerColor`를 `LearnRunTheme.colors.background`로 지정한다.

## R9. 스테이지 스와이프 깜빡임 (QA-10)

- **결정**: `StageHomeScreen`의 `moving`·`shift` 판단을 `position.coerceIn(1f, upper)` 기준으로 바꾸고, 끝 단계로 되돌아가는 settle은 감쇠 1(넘침 없음) 스프링을 쓴다. 문구 페이드인(`reveal`)은 장면 키가 실제로 바뀔 때만 다시 재생한다.

## R10. 기록 카드 재렌더 (QA-11)

- **결정**: `CumulativeDistanceViewModel`에 "이번 방문에 재생함" 플래그를 두고, 카드가 다시 구성될 때 플래그가 있으면 `enter()`가 끝난 모습 경로를 탄다. 탭을 떠났다 오면 ViewModel이 새로 생기므로 한 번 재생한다.

## R11. 그림자 (QA-14)

- **결정**: `Motion.kt`의 `enterUp`과 `StaggeredColumn` `placeRelativeWithLayer` 두 곳에 `compositingStrategy = CompositingStrategy.ModulateAlpha`를 준다. 오프스크린 버퍼가 생기지 않아 칸 밖 그림자가 잘리지 않는다.

## R12. 프로필 사진 (QA-20)

- **결정**: Postgres `user_avatars(user_id PK FK users ON DELETE CASCADE, content_type, bytes bytea, etag, updated_at)`(V53, 머지 순서로 다시 매김). `PUT /api/v1/me/avatar`(body `image/jpeg`, 최대 512KB), `DELETE /api/v1/me/avatar`, ~~`GET /api/v1/users/{userId}/avatar`~~ → `GET /api/v1/me/avatar`(2026-11-13, 인증 필요, `ETag`, `Cache-Control: private, max-age=86400`, `If-None-Match` 304). 응답의 사진 주소에 `?v=<etag>`를 붙여 바뀌면 캐시가 풀린다.
- **보이는 범위**: ~~`GET /users/{id}/avatar`는 본인, 친구, 나에게 요청을 보낸·내가 요청을 보낸 상대만 볼 수 있다. 그 밖은 404.~~ 2026-11-13 친구 기능 제거(팀 결정)로 본인 전용 `GET /me/avatar`만 둔다. 마이그레이션 번호는 V53이다.
- **앱**: `PickVisualMedia`(권한 없음) → 기기에서 가운데 정사각형으로 잘라 512px JPEG(품질 85)로 줄여 올린다. 화면은 Coil 없이 `ImageBitmap`을 내려받아 메모리·디스크 캐시(`cacheDir/avatars/{userId}-{etag}.jpg`).
- **탈퇴·초기화**: 탈퇴는 실제 삭제 때 cascade, 탈퇴 대기 중에는 GET이 404(상태 검사). 데이터 초기화는 닉네임처럼 프로필 정체성이라 **사진을 남긴다**(spec FR-021 수정).
- **대안**: 로컬 볼륨 — blue/green 배포 스크립트 두 곳을 고쳐야 한다. S3 — 계정·비용이 없다.

## R13. 프로필 체중 (QA-18)

- **결정**: 프로필 `BodyCard`에 체중 줄을 더하고 R2 휠로 고른다. 저장은 011 `WeightRecordRepository`에 `WeightEntryPoint.PROFILE`, source `MANUAL`로 한 건 쓴다. 서버 `weight_records.entry_point` CHECK에 `PROFILE` 추가(V52), 011 계약 1.1.0.

## R14. 친구 요청 (QA-16·17)

- **결정**: `FriendsHomeScreen`에 `LifecycleEventEffect(ON_RESUME) { refresh() }`. `FriendPushHandler`는 앱이 앞에 있을 때 WorkManager를 거치지 않고 repository `refresh()`를 바로 부른다(실패 때만 enqueue). 친구 추가 화면은 코드 입력 방식이라 상대를 미리 알 수 없으므로, 보낸 요청 목록(`outgoing[]`)에 있는 코드면 "요청 보냄" 상태로 버튼을 잠그고, 서버 409 `FRIEND_REQUEST_ALREADY_SENT`도 같은 상태로 바꾼다(오류 문구 대신). 친구 홈의 보낸 요청 항목도 "요청 보냄"으로 표시한다.
- **서버 FCM**: 커밋된 설정 기본값은 `log`라 dev 서버 `server.env`에 `LEARNRUN_FRIENDS_PUSH_PROVIDER=fcm`이 있는지 배포 서버에서 확인한다. 없으면 푸시가 아예 안 가는 것이 QA-16의 주원인일 수 있다.
- **outgoing에 코드가 없음**: `FriendRequestItem`에 상대 코드가 없으므로, 친구 추가 화면은 전송 결과(409)를 받은 뒤 같은 입력에 대해 버튼을 잠근다. 친구 홈의 보낸 요청 줄은 이미 있다.

## R15. 날씨 오프라인 표시 (QA-25)

- **결정**: `WindForecast.Loaded`에 `fetchedAt: Instant`와 `stale: Boolean`(이번에 새로 받지 못함)을 더한다. `WeatherRepositoryImpl`이 캐시를 그대로 보여 줄 때와 새로 받기에 실패했을 때 `stale=true`. 화면은 `stale`이면 "N분 전 기준 · 오프라인"을 날씨 카드 머리에 붙인다. 보관본이 없거나 1시간이 넘었으면 `Unavailable`에 "인터넷에 연결되면 날씨를 보여 드려요".

## R16. GPS 문구 (QA-23)

- **결정**: 문구를 아래처럼 바꾼다(005 FR-018~FR-020 문구 개정).

| 상태 | 지금 | 바꿀 문구 |
| --- | --- | --- |
| 찾는 중 | GPS를 찾는 중이에요 | 위치를 잡는 중이에요. 잡히면 시작할 수 있어요 |
| 60초 넘게 못 잡음 | 하늘이 보이는 곳으로 나가 보세요 | 위치가 잘 안 잡혀요. 건물이나 나무가 없는 탁 트인 곳으로 옮겨 보세요 |
| 신호 약함(태그) | GPS 신호가 약해요 | 위치 신호가 약해요 |
| 잡힘 | 잡혔어요 | 위치를 잡았어요 |
| 위치 꺼짐 | 위치를 쓸 수 없어요 | 위치가 꺼져 있어요 · [켜기] |
| 바로 출발 안내 | 바로 출발하면 첫 100~200m 기록이 튈 수 있어요 | 그대로 둔다 |

## R17. 운영자 푸시 (QA-15)

- **결정**: `POST /api/v1/admin/users/{id}:send-weekly-report {reason}`와 `POST /api/v1/admin/users/{id}:send-test-push {type, reason}`. 주간 리포트는 `WeeklyReportService.createIfAbsent(지난주)` 뒤 notifier의 시간대 검사를 건너뛰는 `sendNow(userId, weekStart)`로 바로 보낸다(수신 설정·ACTIVE·기기 검사는 유지). 테스트 푸시는 `FriendPushMessage` 팩토리(이름 자리는 "테스트")와 `WeeklyReportPushMessage`로 만들어 `FcmSender`로 보낸다. 결과는 `{result: SENT|NO_DEVICE|RECEIVE_OFF|NO_RUNS|NOT_ACTIVE|PUSH_DISABLED}`. `AuditKind`에 `SEND_WEEKLY_REPORT`, `SEND_TEST_PUSH`(V53 CHECK 갱신). 어드민 웹 사용자 상세에 두 버튼과 사유 Dialog(`user-actions.tsx` 패턴).

## R18. 개인정보 처리방침 (QA-21)

- **결정**: 레포 어디에도 본문이 없다. 001 동의 화면의 수집 항목·보내지 않는 것·보관 기간(001 spec, 018 보관 규칙)을 모아 앱 안 화면(`settings/privacy-policy`)에 초안 본문을 넣고 위에 "시행일" 줄을 둔다. 팀이 법무 검토한 본문을 받으면 문자열만 바꾼다. checklists/qa.md QA-21에 "본문 팀 확인 필요"로 적는다.

## R19. 목표 입력 (QA-03·09)

- **결정**: 시간 목표 칸은 R1 필터로 3자리·120 초과를 막고, 필수 칸(기록 줄이기 거리)에는 처음부터 "필수" 태그를 붙인다. 단위가 안 맞는 값(33분, 2.3km)은 포커스를 잃을 때 가까운 단위로 맞추고 맞춘 값을 보여 준다(저장 때 오류 대신). 다음 버튼은 필수 값이 빠졌을 때만 잠근다.
