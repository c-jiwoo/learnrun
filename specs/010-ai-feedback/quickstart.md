# 010 검증 시나리오

구현 후 아래 순서로 검증한다. 외부 GMS는 쓰지 않고 `FakeFeedbackProvider`로 응답을 고정한다. 샘플 기록은 001 `SampleRunGenerator`(core/fixtures)의 시나리오를 debug 앱에서 주입해 일반 sync로 서버에 올린다.

## 준비

```bash
# 서버: PostgreSQL + fake provider
cd server
docker compose -f compose.yaml up -d
./gradlew bootRun --args='--spring.profiles.active=local,fake-feedback --learnrun.feedback.fake.script=src/test/resources/feedback/fake-script.yaml'

# 자동 검증
./gradlew test --tests 'com.learnrun.feedback.*'

# 앱
cd ../android
./gradlew :feature:feedback:testDebugUnitTest :core:data:testFakeDebugUnitTest :core:data:testServerDebugUnitTest
./gradlew :app:installServerDebug     # 실제 서버 연동 확인용
```

`fake-script.yaml`은 시나리오마다 다음 응답 순서를 담는다. 아래 표의 "fake 응답" 열이 그 내용이다. 토큰은 001 quickstart의 debug 로그인으로 받고 `$TOKEN`에 둔다.

## 시나리오

| # | spec 기준 | 샘플·계정 | fake 응답 | 확인 | 기대 결과 |
| --- | --- | --- | --- | --- | --- |
| 1 | US1-1, SC-001 | `CHALLENGE_PASS`, 동의 GRANTED | `OK(["오늘 목표 페이스 안에서 92% 달렸어요."], MAINTENANCE)`, 300ms | 결과 화면, `GET /me/runs/{runId}/feedback` | `GENERATED`, `displayOnResult=true`, 고칠 점 아래 자리에 문장 1개. 서버 `latencyMs` < 8000 |
| 2 | US1-2 | `FATIGUE`(15분 시작) | `OK(["15분쯤부터 발걸음이 느려졌어요."], PACE_EVEN)` | DB `feedback_requests.input_summary` | `fatigueSignals[0].startOffsetSec=900`, causes 포함. 문장 통과 |
| 3 | US1-3 | `HIGH_HEART_RATE`(워치, 과강도 3분) | `OK(["뒤로 갈수록 심박이 올라갔어요."], MAINTENANCE)` | input_summary | `heartRateDriftPercent`, `overloadMs=180000` 존재. `PHONE` 모드 샘플에서는 둘 다 null |
| 4 | US1-4, SC-002 | 1~3의 요청 전부 | – | `./gradlew test --tests '*FeedbackInputContractTest'` | key 집합이 `input-items-v1.json`과 같고 좌표·닉네임·이메일·UUID·ISO 날짜 패턴 0건. fake가 받은 prompt에도 0건 |
| 5 | US1-5, FR-012 | 고칠 점 VARIATION, 추천 MAINTENANCE | `OK(["다음엔 한 단계 올려 도전해 봐요."], CHALLENGE)` | 상태·사유 | `REJECTED`, `ACTION_MISMATCH`. 결과 화면은 고칠 점만 |
| 6 | US1-6, FR-004 | 1과 같음, 결과 화면을 바로 닫음 | `SLOW(3000)` | 011 상세 | 3초 뒤 상세에 같은 문장. 재열람 시 `feedback_requests` 행 수 1 그대로 |
| 7 | US1-7, FR-016 | 1과 같음 | `SLOW(2000)` | 결과 화면 스크린샷 비교(도착 전·후) | 고칠 점·체감 강도 입력의 y 좌표가 같다 |
| 8 | US2-1, FR-014 | `MAINTENANCE` | `SLOW(17000)` | 결과 화면, 011 상세 | 결과 화면 진입 15초 동안 로딩 표시, 15초에 오류 문구 없이 자리 접힘·polling 종료. 생성 후 `GENERATED`(보조 지표 `displayOnResult=false`), `shownOnResultAt` 없음, 011에서만 보임. 결과 화면을 다시 열어도 문장 없음 |
| 9 | US2-2, FR-015 | `MAINTENANCE` | `ERROR(HTTP_5XX)`, `ERROR(HTTP_5XX)` | 상태 | `attempts=2`, `FAILED`, `failureReason=HTTP_5XX`. 사용자 오류 메시지 없음 |
| 10 | US2-2 | `MAINTENANCE` | `ERROR(HTTP_5XX)`, `OK([...])` | 상태 | 두 번째 시도에서 `GENERATED` |
| 11 | R7 | `MAINTENANCE` | `SLOW(25000)`, `SLOW(25000)` | 상태 | `TIMED_OUT` |
| 12 | US2-3, FR-002 | `OFFLINE_PENDING` | – | 비행기 모드로 종료 → 복구 | 오프라인 동안 `feedback_requests` 행 없음, polling 없음. sync ack 뒤 요청 생성 |
| 13 | US2-4, FR-009·010 | `MAINTENANCE` | 61자 문장 / `["무릎 염증 때문에 느려졌어요."]` / `RAW("")` / `RAW("Great job!")` | 상태 | 각각 `TOO_LONG`, `COACH_RULE` 또는 `PAIN_CAUSE`, `EMPTY`, `NOT_KOREAN`로 `REJECTED` |
| 14 | FR-011 | `MAINTENANCE`(거리 5.0km) | `OK(["오늘 7km를 잘 달렸어요."])` | 상태 | `NUMBER_MISMATCH` |
| 15 | Edge(3문장), FR-009 | `MAINTENANCE` | 통과 가능한 문장 3개 | 상태 | `REJECTED`, `TOO_MANY` |
| 16 | US2-5, FR-003, SC-006 | 1과 같은 runId | – | 같은 run을 두 기기에서 sync, `POST .../feedback` 3회 | 요청 행 1개, fake 호출 1회 |
| 17 | Edge(같은 시각) | `SAME_TIME_DIFFERENT_IDS` | `OK` ×2 | 행 수 | runId별로 1개씩, 총 2개 |
| 18 | US3-1, FR-019, SC-003 | `CONSENT_WITHDRAWN` | – | 상태·fake 호출 수 | 철회 뒤 run은 `NO_CONSENT`, fake 호출 0. 결과 화면에 "설정에서 AI 피드백을 켤 수 있어요". 철회 전 run 문장은 유지 |
| 19 | US3-2, FR-020 | `CONSENT_VERSION_CHANGED` | – | 상태 | 재동의 전 run은 `NO_CONSENT` |
| 20 | US3-3 | `RECONSENTED` | `OK` | 상태 | 재동의 뒤 시작한 run만 생성. 철회 기간 run에 소급 요청 0 |
| 21 | R2 대기 중 철회 | `MAINTENANCE`, fake `SLOW` 전에 worker 정지 | – | 요청 생성 → 철회 → worker 재개 | 호출 직전 재확인에서 `NO_CONSENT`, 호출 0 |
| 22 | Edge(측정) | `FIRST_VALID` / `INVALID_ASSESSMENT` | `OK` | input_summary·행 | 유효: 비율·통과·추천 null로 생성. 무효: 행 없음, 자리 미표시 |
| 23 | FR-017 | 아무 샘플 | – | `PUT /admin/feedback/settings {generationEnabled:false}` 후 러닝 | `PAUSED`, 호출 0. 재개 뒤에도 그 행은 `PAUSED` |
| 24 | US4-1, FR-021 | 1의 요청 | – | DB 조회 | 문장·입력 요약·`latencyMs`·상태·`promptVersion`·`validatorVersion`·`coachRulesVersion` 존재 |
| 25 | US4-2, FR-022 | 10건 생성 | – | `POST /admin/feedback/samples {size:10}` | 응답에 userId·runId·날짜 없음, `reviewItemId`만 |
| 26 | US4-3, FR-023 | 생성 시각을 91일 전으로 바꾼 행 | – | `FeedbackRetentionJob` 수동 실행 | `inputSummary`·`rawResponse`·`validation` null, `feedback_results.sentences` 유지 |
| 27 | US4-4, FR-024 | 25의 항목 | – | `PUT /admin/feedback/review-items/{id} {verdict:UNSUITABLE, hide:true}` | 결과 `HIDDEN`. 앱 다음 조회에서 자리 비움, 011에도 안 보임 |
| 28 | SC-001·SC-007 | 1의 결과 | – | 결과 화면에서 "도움이 됐어요" 누름(오프라인 포함) | 연결 뒤 `feedback_reactions`에 `resultOpenedAt`·`shownOnResultAt`·`helpfulAt`. 두 번 눌러도 값 하나. 011 상세에서는 반응 행이 생기지 않음 |
| 29 | R4 | 동의 문구 버전만 올린 서버 설정 | – | 서버 재기동 | `generationEnabled=false`, `reason=INPUT_ITEMS_VERSION_MISMATCH` |
| 30 | US1-8, FR-006 | `INTERVAL`(계획 6, 끝낸 5, 빠른 구간 평균 0.75, 통과) | `OK(["빠른 구간을 평균 75% 지켰어요."], MAINTENANCE)` | input_summary | `intervalFastAverageRatio=0.75`, `intervalPassed=true`, `intervalFinishedSegments=5`, `intervalPlannedSegments=6`, `intervalCompleted=true`. 인터벌이 아닌 샘플은 다섯 값 모두 null. `judgeable=false` 인터벌 샘플은 `intervalFastAverageRatio`·`intervalPassed`가 null이고 문장에 달성 여부가 없다(있으면 `NUMBER_MISMATCH`·`ACTION_MISMATCH`로 탈락) |
| 31 | US3-5, FR-023, SC-008 | 1의 결과가 있는 계정 | – | `AI_FEEDBACK` 철회 → `FeedbackRetentionJob` 수동 실행 | 그 계정 요청의 `inputSummary`·`rawResponse`·`validation`·표본 링크 null/삭제, `purgeReason=CONSENT_WITHDRAWN`. `feedback_results.sentences`·상태 유지. 다른 계정 행은 그대로 |
| 32 | US2-3, FR-014 | `OFFLINE_PENDING`, 결과 화면 진입 20초 뒤 sync | `OK` 300ms | 결과 화면 | 진입 15초에 자리 접힘. 그 뒤 생성된 문장은 결과 화면에 뜨지 않고 011에서만 보임 |
| 33 | US3-5, FR-023 | 31과 같은 계정이 철회 뒤 재동의하고 새 run을 끝냄 | `OK` | 정리 실행 | 철회한 동의 행에 묶인 옛 요청만 `CONSENT_WITHDRAWN`으로 정리, 재동의 뒤 새 동의 행으로 만든 요청의 `inputSummary`는 남음 |
| 34 | FR-008, R4 | 아무 샘플, provider=`gms` 설정, `pendingConsentUpdate`가 남은 항목 파일 | – | 서버 기동 뒤 러닝 | `generationEnabled=false`, `reason=INPUT_ITEMS_PENDING_CONSENT`, 외부 호출 0, 요청 `PAUSED` |

## 수동 API 확인 예

```bash
curl -s -H "Authorization: Bearer $TOKEN" \
  http://localhost:8080/api/v1/me/runs/$RUN_ID/feedback
# 기대: {"runId":"...","status":"GENERATED","sentences":["..."],"displayOnResult":true,...}
```

## US4 감춤 자동 검증

기기 없이 실행하는 선택 테스트다. fake API 감춤 응답·실제 Room 저장소·응답 순서 보존을 확인하고, 009·011의 기존 UI 테스트로 문장 제거를 확인한다. 서버 운영자 API 검증이나 1~34 시나리오 전체 실행을 대신하지 않는다.

```bash
cd android
./gradlew :core:data:testFakeDebugUnitTest --tests 'com.learnrun.core.data.feedback.*' --tests '*RecordDetailAssemblerTest.LATE_FEEDBACK*'
./gradlew :core:data:testServerDebugUnitTest --tests 'com.learnrun.core.data.feedback.*'
./gradlew :feature:feedback:testDebugUnitTest
./gradlew :feature:report:testDebugUnitTest --tests '*ResultSectionsTest'
./gradlew :feature:records:testDebugUnitTest --tests '*RecordsListDetailTest.LATE_FEEDBACK*'
```

`FeedbackHiddenTest`는 fake flavor 전용이라 `src/testFake/`에 둔다. `FeedbackResultOrderingTest`는 두 variant에서 지연된 polling 응답·동일/낮은 revision·감춤 해제 차단을 확인한다. `serverDebug` 역시 Android 로컬 테스트이며 실제 서버 HTTP 왕복을 뜻하지 않는다. 결과는 [verification.md](verification.md)에 기록한다.

## US4 서버 자동 검증과 운영자 설정

```bash
cd server
./gradlew spotlessCheck test --tests 'com.learnrun.feedback.*' bootJar
```

테스트는 embedded PostgreSQL에서 실제 migration·JWT 권한·운영 설정 이력·표본 추출과 감춤·90일 정리·상태별 저장 버전을 확인한다. Docker나 실기기는 필요하지 않다. 외부 GMS 호출과 아래 지표의 운영 측정을 대신하지 않는다.

운영자 인증은 016 어드민 웹이 tailnet 신원으로 `POST /api/v1/admin/auth/tailnet`에서 받은 운영자 토큰을 쓴다(016 research R2). 허용 목록은 `learnrun.operator.logins`이며 환경변수 `LEARNRUN_OPERATOR_LOGINS=<tailnet login 이메일>`(쉼표로 여러 개, 대소문자 무시)로 설정한다. 서버의 `LEARNRUN_OPERATOR_WEB_SECRET`과 어드민 웹의 `ADMIN_WEB_SECRET`에는 같은 공유 비밀값을 넣는다. 둘 중 하나라도 비어 있으면 운영자 로그인을 허용하지 않는다. 앱 access token은 운영자 API에서 401 `OPERATOR_UNAUTHENTICATED`로 거부한다. 변경·판정 이력에는 원문 login 대신 SHA-256 해시를 남긴다. 설정 절차는 `infra/README.md`의 어드민 웹 절을 따른다. 실제 운영 허용 목록은 이 작업에서 설정하지 않았다.

입력 항목과 동의 문구 버전이 다르면 기동 시 생성을 중지하고, worker의 외부 호출과 운영자 재개 요청도 차단한다. 실제 동의 문구 개정은 별도 작업이다.

## 지표 확인

- SC-001: `resultOpenedAt`이 있는 run 중 `shownOnResultAt - resultOpenedAt ≤ 15초` 비율(결과 화면 진입부터 문장 표시까지). 원인 분석용으로 서버 기준 `displayOnResult=true` 비율과 서버 반영 지연(`feedback_requests.createdAt - run 종료`)을 따로 본다. 한도는 2026-10-30(T084)부터 15초다. 서버 보조 지표 `displayOnResult`는 생성 때 한 번 정해져 그 전 행은 8초 기준이므로 전후 비교 때 배포 시각으로 나눈다(`metrics.sql` 주석).
- SC-004: 운영 표본 50건의 `UNSUITABLE` 비율 ≤ 5%.
- SC-005: 8·9·11·13 시나리오에서 결과 화면의 다른 항목이 모두 정상인지 Compose UI test로 확인.
- SC-007: `helpfulAt` 수 ÷ `shownOnResultAt` 수.
