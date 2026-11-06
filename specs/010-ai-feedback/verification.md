> 과거 검증 이력: 아래 결과는 당시 구현 기준이다. 2026-11-05 인터벌 제거·2026-11-06 자동 일시정지 제거 이후의 요구사항이나 제거 완료 증거로 쓰지 않는다. 현재 기준은 각 spec.md를 따른다.

# 010 검증 결과

## 2026-11-02 P7 — T075 quickstart 12·22·28 재실행

환경: 에뮬레이터 `learnrun_s25plus`(API 36, Google Play 이미지, `-gpu host -dns-server 8.8.8.8,1.1.1.1`), serverDebug(`-Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/`), 로컬 PostgreSQL 16·서버 컨테이너(같은 커밋 WSL `bootJar`를 Docker Desktop `eclipse-temurin:21-jdk`에서 `--spring.profiles.active=local`, `LEARNRUN_FEEDBACK_PROVIDER=fake`). 외부 LLM·개발 서버·운영 키는 쓰지 않았다.

- 기준 커밋: 12·28은 dev `f6fcd9008`(Bug S15P31E104-371 stage 도달 시각 정밀도 수정 !341·!342, 반응 행 대기 !329·!345 포함). 22는 노트북 재부팅 뒤 dev `b3c2e36f2`(앞 커밋과 phone 앱 차이는 `WatchPrepReceiver.kt` 3줄·wear 모듈뿐)로 다시 빌드해 확인했다.
- 확인 일시: 12·28 2026-11-02 10:16~10:44 KST, 22 11:00~11:08 KST.
- 로그인: 에뮬레이터에 Google 계정이 없어 `scripts/dev_token.py`로 로컬 사용자·세션(동의 포함)을 만들고, 커밋하지 않은 임시 계측 테스트로 토큰을 앱 `TokenStore`에 넣었다. 계정마다 온보딩 → 첫 측정 → 스테이지 1 기록 유지를 앱에서 했다.
- 위치: 1초마다 `adb emu geo fix <lon> <lat> 30 10 <knots>`(속도 포함)로 북쪽으로 이동시켰다.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 12 | 통과 | 스테이지 1(3분) 기록 유지를 4분 12초 달린 뒤 비행기 모드 → 길게 눌러 종료(10:32:09). 결과 화면에 코치 한마디 자리 없음. 1분 뒤(10:33:32) 그 run의 `feedback_requests` 0행, 서버 access 로그 2분 동안 요청 0건(`/feedback` GET 없음). 비행기 모드 해제(10:33:39) 3초 뒤 `foundation:sync`·`runs:sync`·`feedback/reaction` 200, 요청 행 `GENERATED`(`created_at` 10:33:42, `runKind=MAINTENANCE`). 2026-10-30에 막혔던 `FOUNDATION sync CONFLICT(INVALID_TRANSITION)`은 재현되지 않았다(`stage_states.reached_at`이 밀리초로 저장됨) |
| 22 | 통과 | 새 계정 첫 측정을 17초 만에 "더 이상 못 뛰겠어요"로 끝냄 → "측정이 인정되지 않았어요"(3분 미만) 화면, 코치 한마디 자리 없음. 그 run의 `feedback_requests`·`feedback_reactions` 0행. 이어 "다시 재기"로 3분 37초 유효 측정 → 요청 `GENERATED`, `input_summary.runKind=ASSESSMENT`, `passed` 키는 있고 값 null, `recommendationKind`·`inRangeTimeRatio` null |
| 28 | 통과 | 온라인으로 스테이지 1을 3분 49초 달리고 종료 → 결과 화면에 "오늘도 끝까지 잘 달렸어요."와 "도움이 됐어요". 비행기 모드 → "도움이 됐어요" 2번(첫 누름 뒤 버튼이 비활성 회색) → 비행기 모드 해제, 1분 뒤 `feedback_reactions` 한 행: `result_opened_at` 01:39:52.627Z, `shown_on_result_at` 01:39:55.042Z, `helpful_at` 01:40:36.164Z(첫 누름 시각 하나), `revision` 2. 이어 기록 탭 → 같은 run 상세(AI 피드백에 같은 문장) 열람 뒤 `updated_at`(01:41:37.157Z)·`revision` 2 그대로 |

참고(010 범위 밖, 고치지 않았다):

- 스테이지 1 기록 유지 두 번 모두 결과 화면은 "실패 · 이번엔 아쉽게 기준에 못 미쳤어요"(목표 페이스 시간 66%·0%)인데, 기록 탭 목록과 상세는 같은 run을 "판정 대상 아님"(상세에 "저장된 통과 실패", "승급 반영 안 됨")으로 보인다. 두 화면의 판정 표시가 다르다(004·009 확인 필요).
- 2026-10-30 발견 사항 3(연속 구간 카드 "목표 22분")은 재현되지 않았다. 카드가 "연속 구간 1 · 목표 3분 연속"으로 나온다.

T075는 12·22·28 모두 통과해 완료로 표시한다.

## 2026-10-30 P7 — T075 quickstart 12·22·28 앱·로컬 서버 확인

환경: 에뮬레이터 `learnrun_s25plus`(API 36, `-gpu host`), serverDebug(`-Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/`, debug cleartext는 001 T193으로 dev에 있음), 로컬 PostgreSQL 16·서버 컨테이너(같은 커밋 `bootJar`, `--spring.profiles.active=local`, `LEARNRUN_FEEDBACK_PROVIDER=fake`). 기준 커밋 dev `4b880c144`(!293 T188 포함). 확인 일시 2026-10-30 09:58~11:01 KST.

준비에서 바꾼 것:

- quickstart 준비 명령의 `fake-feedback` profile은 서버 코드에 없다(C3 확인). `FeedbackProviderConfig`가 `learnrun.feedback.provider` 기본값 fake로 `FakeFeedbackProvider`를 고르고, script가 비면 기본 응답("오늘도 끝까지 잘 달렸어요.")을 낸다. 그래서 `--spring.profiles.active=local`만 쓰고 script 파일은 넘기지 않았다. 외부 LLM 호출·운영 키는 쓰지 않았다.
- 에뮬레이터에 Google 계정이 없어 실제 로그인 대신 `scripts/dev_token.py`로 로컬 사용자·세션을 만들고, 커밋하지 않은 임시 계측 테스트로 토큰을 앱 `TokenStore`에 넣었다. 계정마다 새 사용자로 온보딩 → 첫 측정 → 스테이지 1 기록 유지를 했다.
- 위치는 `adb emu geo fix <lon> <lat> 30 10 <knots>`로 1초마다 넣었다. 속도(knots) 없이 넣으면 Doppler 속도가 0이라 측정이 20초 만에 "멈춤"으로 끝난다(`tracking_end_reason=STOP`). runbook A-2의 위치 루프는 속도를 넣지 않아 그대로 쓰면 유효 측정이 나오지 않는다.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 12 | 실패 | 스테이지 1(3분) 기록 유지를 3분 50초 달린 뒤 비행기 모드 → 종료. 결과 화면에 AI 자리 없음, 1분 뒤 서버 `feedback_requests` 없음, 서버 로그에 `/feedback` GET 없음(여기까지 기대대로). 비행기 모드를 끄고 1분·5분 뒤에도 run `report`가 서버에 없고 요청 행도 없다. 앱 outbox: `RUN tracking RETRY(OFFLINE)`, `FOUNDATION sync CONFLICT(REJECTED:INVALID_TRANSITION)`, 나머지 RUN judgement·tracking·report·feedback-reaction이 PENDING에서 멈춤. 앱을 다시 열어도 그대로다 |
| 22 | 통과(결함 동반) | 무효 측정 2건(속도 없는 위치로 둘 다 30초 안에 멈춤 종료, 3분 미만): 결과는 "측정이 인정되지 않았어요" 화면이고 AI 자리 없음, 서버 `feedback_requests` 행 없음. 이어 잰 유효 측정 run은 요청 행 `GENERATED`, `input_summary.runKind=ASSESSMENT`, `passed`·`recommendationKind`·`inRangeTimeRatio` null(`passed` 키는 있고 값 null). 다만 무효 측정 run의 feedback-reaction 행이 서버에서 409 `FEEDBACK_NOT_READY`를 받아 RETRY로 남고, 그 backoff 동안 같은 계정의 다른 outbox 행(유효 측정 run·FOUNDATION·사다리)이 전혀 전송되지 않았다(아래 발견 사항 1) |
| 28 | 미실행 | 온라인으로 스테이지 1을 끝낸 새 계정에서도 결과 화면에 코치 한마디 자리가 나오지 않았다. 종료 직후 outbox에 `FOUNDATION sync CONFLICT(INVALID_TRANSITION)`, `stage-guide CONFLICT(STAGE_RULE_VIOLATION)`가 생기고 run tracking·report·judgement가 PENDING에서 멈춰 서버에 report가 올라가지 않아 요청 행 자체가 없다. "도움이 됐어요"를 누를 화면이 없어 `helpfulAt` 왕복을 확인하지 못했다 |

발견 사항(010 범위 밖 포함, 고치지 않았다):

1. (`4b880c144` 기준, 아래 재확인에서 해소) 무효 측정 결과 화면도 `feedback-reaction` outbox 행(`resultOpenedAt`)을 만든다. 서버는 무효 측정에 요청을 만들지 않아(`NOT_APPLICABLE`) 이 행은 계속 409 `FEEDBACK_NOT_READY` → RETRY다. `SyncCoordinatorImpl`은 RETRY 행의 `nextAttemptAt` 전에는 전송 전체를 멈추므로, 무효 측정 한 번 뒤 같은 계정의 모든 동기화가 backoff(6회째 약 7분, 7회째 약 21분)만큼 막힌다. 비행기 모드 끄기·켜기(CONNECTIVITY_RESTORED)와 앱 재시작으로도 풀리지 않았다. backoff가 지난 한 번의 라운드에서 다른 행은 보냈지만 이 행은 다시 RETRY가 됐다.
2. 스테이지 1 기록 유지를 끝내면 앱이 보내는 `foundation:sync`(stage `weeklyCompletedRuns=1`)가 422 `INVALID_TRANSITION`으로 CONFLICT가 되고, `stage-guide`(`recognizedRunIds`=그 run)도 `STAGE_RULE_VIOLATION`으로 CONFLICT가 된 뒤 run tracking·judgement·report 행이 전송되지 않는다. 온라인·오프라인 종료 모두 같았다. 같은 payload를 서버 현재 revision으로 다시 보내 본 이유는 `details.reason=STAGE_REACHED_AT`("단계가 그대로면 도달 시각도 그대로예요")다. 서버 `stage_states.reached_at`은 `02:53:12.25548`(마이크로초)인데 앱은 같은 스테이지의 `reachedAt`을 `02:53:12.255Z`(밀리초)로 보낸다. 시각 정밀도 차이로 "도달 시각이 바뀌었다"고 판정되는 것으로 보인다(001·004 범위).
3. 러닝 화면의 연속 구간 카드가 1단계(3분) 목표인데 "목표 22분 연속", "이어 달린 시간 19:13"(시작 10초 뒤)처럼 실제와 다른 값을 보이고, 3분이 지나면 "22:00 달성"이 뜬다. 남은 시간(02:48)과 결과 판정은 3분 기준으로 맞다.
4. `WatchSyncWorker` 생성 실패(`Could not create Worker com.learnrun.app.watch.WatchSyncWorker`)가 logcat에 반복된다.

### 최신 dev 재확인(11:47~12:03 KST)

위 확인 뒤 !329(T079 반응 409 행만 대기, T080 반응 행이 남은 run도 SYNCED)와 T081(측정 run은 반응·조회를 만들지 않음)이 dev에 들어와(11:03 KST 머지), dev `ef5c7982f`로 serverDebug·서버를 다시 빌드해 새 계정으로 확인했다.

- 22: 무효 측정 결과에서 feedback-reaction 행이 생기지 않고 outbox가 바로 비었다. 이어 잰 유효 측정은 요청 `GENERATED`. 발견 사항 1은 이 수정으로 재현되지 않는다.
- 28: 온라인으로 1단계를 끝내도 발견 사항 2가 그대로라(`FOUNDATION sync CONFLICT(INVALID_TRANSITION)`, run report 미전송) 결과 화면에 코치 한마디 자리가 없다. 미실행 유지.
- 12: 같은 원인으로 막혀 다시 하지 않았다.

T075는 12 실패, 28 미실행이라 미완료로 둔다. 발견 사항 2(stage `reachedAt` 정밀도)를 고친 뒤 12·28을 다시 해야 한다.

## 2026-10-28 P7 — T070 quickstart 1~29 실행

로컬 PostgreSQL(compose)과 fake provider 서버(local profile, `fake.script`는 시나리오 순서대로 둔 응답 목록)를 띄우고 실행했다. 화면이 필요한 1·7·8·28번 일부는 아래 "앱·로컬 서버 왕복"의 에뮬레이터 결과를 쓰고, 나머지는 앱 sync와 같은 `POST /me/runs:sync`로 서버 테스트 표본(`RunSamples`: 5km 유지, 목표 페이스 비율 0.82, 추천 MAINTENANCE, 고칠 점 VARIATION)을 올린 뒤 API·DB로 확인했다. 토큰은 로컬 서버 서명 키로 실제 계정·세션에 맞춰 만들었고, 운영자 API는 로컬 전용 운영자 설정으로 로그인했다. 확인 일시는 2026-10-28 16:05~16:20 KST. 샘플 주입 화면(`SampleInjectorScreen`)은 DB에 넣지 않아(TODO) 쓰지 않았다.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 1 | 통과 | `GENERATED`, `displayOnResult=true`, latency 346ms, `GET /me/runs/{id}/feedback` 문장 1개. 결과 화면 표시는 에뮬레이터에서 진입 2.4초 뒤 확인 |
| 2 | 통과 | 피로 신호(20분 시작) 표본의 입력 요약 `fatigueSignals=[{kind: FATIGUE, causes: [PACE_DROP], startOffsetSec: 1200}]`, 문장 통과 |
| 3 | 통과 | `PHONE_WATCH` run에 008 평가(디커플링 6.5%, 과강도 180000ms)를 넣으면 입력 요약에 `heartRateDriftPercent=6.5`, `overloadMs=180000`. PHONE run(실제 첫 측정)은 둘 다 null. 실기기 워치 수집은 하지 않았다 |
| 4 | 통과 | 저장된 입력 요약 key 집합이 `input-items-v1.json`과 같고, 이메일·UUID·ISO 날짜·좌표 패턴 행 0개 |
| 5 | 통과 | `nextAction=CHALLENGE`(추천 MAINTENANCE) → `REJECTED`, `ACTION_MISMATCH`, 문장 없음 |
| 6 | 통과 | `SLOW(3000)`: 1초 뒤 `PENDING`, 3초 뒤 `GENERATED`. 이후 보강 요청 3회에도 요청 행 1개. 화면을 닫은 뒤 상세 표시는 에뮬레이터 8번에서 확인 |
| 7 | 통과 | 에뮬레이터: 대기 카드와 문장 카드에서 "코치 한마디"부터 "얼마나 힘들었나요?"까지 725px로 같음 |
| 8 | 통과 | 에뮬레이터: 진입 6초 대기 카드, 9.7초에 오류 문구 없이 접힘, 12초 뒤 `GENERATED`, 기록 상세에만 문장 |
| 9 | 통과 | 5xx 두 번 → `FAILED`, `HTTP_5XX`, attempts 2 |
| 10 | 통과 | 5xx 뒤 성공 → `GENERATED`, attempts 2 |
| 11 | 통과 | 25초 지연 두 번 → `TIMED_OUT`, attempts 2, latency 40057ms |
| 12 | 부분 | 앱에서 업로드 전(짧은 기록 보류)에는 요청 행이 없고 업로드 직후 요청이 생기는 것을 확인했다. 비행기 모드 전환은 하지 않았다 |
| 13 | 통과(1건 차이) | 61자 `TOO_LONG`, 무릎 염증 `PAIN_CAUSE`, 빈 응답 `EMPTY`. `RAW("Great job!")`은 quickstart의 `NOT_KOREAN`이 아니라 `FORMAT`이다. JSON이 아닌 원문이라 형식 검사에서 먼저 걸린다. 외국어 문장 검사는 자동 검증의 validator 테스트를 따른다 |
| 14 | 통과 | 입력에 없는 "7km" → `NUMBER_MISMATCH` |
| 15 | 통과 | 문장 세 개 → `REJECTED`, `TOO_MANY` |
| 16 | 통과 | 같은 run의 report 재전송(`CONFLICT`)과 보강 요청 3회 뒤에도 요청 행 1개, 호출 1회 |
| 17 | 통과 | 같은 시작 시각·다른 runId 두 개 → 각각 `GENERATED`, 행 2개 |
| 18 | 통과 | 철회 뒤 run `NO_CONSENT`(API 상태도 같음), 호출 0. 철회 전 run 문장 유지. 결과 화면 안내는 276 화면 테스트·내비게이션 테스트를 따른다 |
| 19 | 통과 | 현재 AI 동의 문서를 1.2.0으로 바꾸자 1.1.0 동의 계정의 새 run이 `NO_CONSENT`. 1.0.0 동의 기록은 서버가 `409 CONSENT_VERSION_CHANGED`로 거절 |
| 20 | 통과 | 재동의 뒤 시작한 run만 `GENERATED`. 재동의 전에 시작한 run은 `NO_CONSENT`(`CONSENT_AGREED_AFTER_START`), 철회 기간 run은 그대로 `NO_CONSENT` |
| 21 | 통과 | worker를 끈 서버에서 요청(`PENDING`, attempts 0)을 만든 뒤 철회하고 worker를 켜자 `NO_CONSENT`(`CONSENT_WITHDRAWN`), attempts 0, 전송 시각 없음 |
| 22 | 부분 | 실제 앱 첫 측정 run: 입력 요약 `runKind=ASSESSMENT`, `passed`·`recommendationKind`·`inRangeTimeRatio` null, 측정 결과가 올라온 뒤에만 worker가 집음. 무효 측정은 foundation 동기화 표본이 따로 필요해 하지 않았다 |
| 23 | 통과 | 운영자 `generationEnabled=false` 중 run `PAUSED`, 재개 뒤에도 `PAUSED`·attempts 0, 설정 이력 2건 |
| 24 | 통과 | `GENERATED` 행에 입력 요약·latency·`feedback-v1`·`input-items-v1`·`validator-v1`·coach rules `1.0.0` |
| 25 | 통과 | 표본 항목 key: reviewItemId·status·sentences·inputSummary·latencyMs·version·verdict 등. userId·runId·날짜 없음 |
| 26 | 통과 | 요청 생성 시각을 91일 전으로 바꾸고 정리 주기를 1분으로 줄이자 입력 요약·응답 원문·검사 상세 null, `purgeReason=RETENTION`, 결과 문장 유지 |
| 27 | 통과 | `UNSUITABLE`+감춤 → 결과 `HIDDEN`, 앱 조회 API는 문장 `[]`. 앱 감춤 표시는 자동 검증을 따른다 |
| 28 | 부분 | 반응 API: 표시 전 도움 422 `NOT_SHOWN_ON_RESULT`, 진입·표시·도움 저장, 도움 두 번에도 첫 값 유지, REJECTED에 표시 422 `NOT_GENERATED`. 에뮬레이터에서 진입·표시 시각 전송 확인. 앱 버튼으로 보낸 `helpfulAt` 왕복은 하지 않았다 |
| 29 | 통과 | 동의 문서 버전을 바꾼 채 기동하면 `generationEnabled=false`, `INPUT_ITEMS_VERSION_MISMATCH`, 운영자 재개 409. 확인 뒤 문서를 지우고 생성을 다시 켰다 |

26개 통과, 12·22·28번은 위 범위만 확인했다. 29개를 모두 실행하고 결과를 남겨 T070을 완료로 표시한다. 실제 러닝·기기 상태가 필요해 남긴 12번의 비행기 모드 전환, 22번의 무효 측정, 28번의 앱 버튼으로 보낸 `helpfulAt` 왕복은 후속 태스크 T075로 옮겼다. 종료 뒤 sync 요청 누락 수정 뒤에 확인한다. 확인용으로 DB에 바꾼 값(91일 전 시각, 임시 동의 문서)은 로컬 DB에만 있었고 문서는 지웠다. 프로젝트 파일은 바꾸지 않았다.

## 2026-10-28 P7 — T070 앱·로컬 서버 왕복

로컬 PostgreSQL(compose)과 fake provider 서버(`--spring.profiles.active=local`)를 띄우고, 에뮬레이터(API 35)에 `serverDebug`를 `-Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/`로 설치해 실제 Google 로그인·가입·첫 측정·스테이지 1 러닝을 했다. 위치는 `adb emu geo fix`로 1초마다 넣었다. 확인 일시는 2026-10-28 14:30~15:56 KST.

| # | 결과 | 근거 |
| --- | --- | --- |
| 1 | 통과 | 기본 fake 응답(300ms). 결과 화면 진입 2.4초 뒤 코치 한마디에 문장 표시, 서버 `GENERATED`·`displayOnResult=true`·`latencyMs=334`, `shownOnResultAt` 기록 |
| 7 | 통과 | 같은 스테이지 1 기록 화면에서 "코치 한마디" 제목과 "얼마나 힘들었나요?" 사이가 대기 카드일 때와 문장 카드일 때 모두 725px로 같았다 |
| 8 | 통과 | `SLOW(12000)`. 진입 6초에 대기 카드, 9.7초에 오류 문구 없이 AI 줄만 접힘(고칠 점·러닝 제안·체감 강도 유지). 서버는 12초 뒤 `GENERATED`, 앱 동기화 뒤 기록 상세에만 문장이 보였다(사용자 확인) |
| 13·14 | 부분 | 첫 측정 run이 샘플용 1번 응답("…92% 달렸어요")을 받아 `REJECTED`·`NUMBER_MISMATCH`. 실제 앱 기록의 숫자 검사는 확인했고 나머지 사유는 자동 검증 결과를 따른다 |
| 22 | 부분 | 실제 첫 측정 run의 입력 요약에 `runKind=ASSESSMENT`, `passed`·`recommendationKind`·`inRangeTimeRatio`가 null. 서버 worker는 측정 결과가 올라온 뒤에만 집었다 |
| 28 | 부분 | `resultOpenedAt`·`shownOnResultAt`는 서버에 기록됐다. "도움이 됐어요"는 누르기 전에 결과 화면을 닫아 `helpfulAt`·두 번 누르기는 확인하지 못했다 |
| 짧은 기록 | 통과 | 목표 전 종료한 기록은 "저장할까요?"에 답할 때까지 업로드·요청이 없고 반응도 PENDING. "보관" 직후 업로드, 요청 생성(371ms), `resultOpenedAt` 전송. 진입 8초가 지나 `shownOnResultAt`은 없다 |

함께 발견한 것(010 범위 밖, 별도 확인 필요):

- 로컬 서버(`http://10.0.2.2`)에 붙는 debug 빌드는 cleartext 허용 설정이 없어 로그인 전 challenge 호출이 `Offline`으로 실패한다. 확인 중에만 debug 전용 network security config를 넣었다가 되돌렸다.
- debug 샘플 주입(`SampleInjectorScreen`)은 샘플을 DB에 넣지 않아 quickstart의 샘플 시나리오를 앱에서 고를 수 없다.
- 첫 측정 스테이지 확정과 러닝 종료 뒤 outbox(FOUNDATION·stage·반응)가 쌓여도 다음 앱 재시작 전까지 `SyncWorker`가 돌지 않은 경우가 있었다.
- 결과 화면 진입부터 업로드·요청 생성까지 약 5.6초가 걸린 기록에서는 fake 지연 2초만으로 8초 표시 한도를 넘었다(문장은 상세에만 표시).
- GPS를 이어 붙인 기록 중 일부에서 자동 일시정지와 연속 시간 표시가 실제와 달랐다. 입력 방식 영향으로 보고 판정하지 않았다.

나머지 시나리오의 서버 실행 결과는 위 "T070 quickstart 1~29 실행"에 있다.

## 2026-10-28 P7 — T070 마무리

- 009 S15P31E104-276(미동의 안내)·277(대기·완료 높이 고정)과 S15P31E104-280(서버 코치 규칙 정규식·공용 사례), 279(AI 동의 문구 1.1.0)가 병합된 dev를 `010-ai-feedback/p7`에 merge했다. 009 결과 화면은 dev의 코치 카드 구조를 따르고, 그 안의 완료 카드에 P7의 "도움이 됐어요" 버튼을 둔다. 버튼은 277이 미리 잡은 높이 안에 들어간다.
- 279로 입력 항목 중 동의 문구 반영 대기 항목이 없어졌다. 그래서 GMS 값을 모두 채우면 GMS adapter가 선택된다. `FeedbackProviderConfigTest`의 "현재 설정은 미반영 항목이 있어 fake" 전제를 이 동작으로 고쳤다. 반영 대기 항목이 있을 때 GMS를 고르지 않는 검사(34번)는 그대로다. 기본 설정은 `provider=fake`이고 GMS 값이 비어 있어 운영에서 외부 호출은 켜지지 않는다.
- 서버 `spotlessCheck test --tests 'com.learnrun.feedback.*' --no-daemon --max-workers=2 --console=plain --no-configuration-cache`: **194개 통과**, 실패·오류·건너뜀 0개. 280의 공백 정규식 수정 뒤 13~15번 validator 검사도 여기에 포함된다.
- 앱 선택 검증: `feature:feedback` 18개, `core:data` fakeDebug(feedback·기록 상세·동기화·전송 보류) 107개, `core:data` serverDebug(feedback) 34개, `feature:report`(ResultSections·ResultScreen·ResultViewModel) 82개, `feature:records`(RecordsListDetail) 15개, `app` fakeDebug(`FeedbackConsentNavigationTest`·`ReportSlotsIntegrationTest`) 4개, 합계 **260개 통과**(실패·오류 0개). `:app:assembleFakeDebug`도 성공했다.
- 병합 중 P7 `FeedbackReactionTest`가 276 이전 생성자와 미동의 `HIDDEN` 기대값을 써서 실패했다. 동의 저장소 인자를 넣고 미동의는 `CONSENT_OFF`로 기대하도록 고쳤다. 반응을 만들지 않는지 확인하는 목적은 같다.
- 별도로 `feature:report`의 `CardImageTest` 2개(공유 FileProvider root, 사진 재인코딩)는 단독 실행에서도 실패한다. P7이 바꾸지 않은 dev의 카드 공유 코드이며 Windows 임시 경로에서 나는 오류다. 이번 기록의 82개에는 포함하지 않았다.
- 에뮬레이터 화면 확인은 하지 않았다. `learnrun_api35` AVD를 띄웠으나 adb가 15분 넘게 `offline`에서 벗어나지 않았다. fakeDebug 앱에는 fake 피드백 시나리오를 바꾸는 debug 메뉴도 아직 없어, 8·18번처럼 상태별 화면을 앱에서 고르려면 별도 작업이 필요하다.
- 이 시점에는 자동 검증과 Robolectric 화면 검증까지만 해 T070을 완료로 표시하지 않았다. 이후 로컬 서버 실행 결과와 완료 판단은 맨 위 "T070 quickstart 1~29 실행"에 있다.

## 2026-10-28 P7 — U4·dev 통합 검증

- `010-ai-feedback/p7`에 U4가 병합된 dev `6a54c215`를 merge했다. U4의 V35 migration·감춤·revision 병합과 P7의 반응 outbox를 함께 유지했다.
- 서버 `spotlessApply spotlessCheck test --tests 'com.learnrun.feedback.*' bootJar --no-daemon --max-workers=2 --console=plain --no-configuration-cache`: **150개 통과**, 실패·오류·건너뜀 0개. 실제 PostgreSQL(embedded)과 앱·운영자 인증을 사용했다. 서버 전체 테스트나 실제 운영 배포를 검증한 것은 아니다.
- GMS adapter는 MockWebServer로 공통 계약 6개와 전송 필드·호출 간격·동시 실행·리다이렉트 차단 4개를 검증했다. 실제 GMS endpoint·모델·인증·보관 정책은 미확정이다. 키를 조회하거나 서버 환경변수를 변경하지 않았으며 실제 GMS 호출은 0회다.
- U4 통합 직후 앱 테스트 2곳의 저장소 생성자에 새 outbox 의존성이 없어 컴파일이 실패했다. 테스트 구성을 맞춘 뒤 피드백·동기화·기록 상세 선택 검증이 성공했다. 버튼 UI를 추가한 최종 결과는 아래에 별도로 기록한다.
- 버튼·짧은 기록 경계의 최종 선택 검증: `core:data:testFakeDebugUnitTest` 피드백·동기화·기록 상세·전송 보류 **106개**, `feature:feedback:testDebugUnitTest` 상태/반응 **11개**, `feature:report:testDebugUnitTest` ViewModel·자리 Compose **57개**, 합계 **174개 통과**(실패·오류·건너뜀 0개). `ResultViewModel` 생성자 source를 메서드에서도 쓰도록 프로퍼티로 보관하지 않아 한 차례 컴파일 오류가 있었으며 수정 후 위 결과를 확인했다.
- 버튼은 사용자가 제공한 `Learn Run.zip`의 `결과.png`와 기존 공용 UI를 참조했다. Figma MCP는 권한 오류로 조회되지 않았고 원본은 수정하지 않았다. 문장·같은 run·미저장 상태에서만 반응 전달, 버튼 저장 후 비활성화, 011 무반응, outbox 원자성·중복 방지를 검증했다. 기기 설치·실제 서버 왕복·픽셀 일치 검증은 포함하지 않는다.
- 최종 `:app:assembleFakeDebug`와 변경 파일 대상 ktlint 검사(core:domain·core:data·feature:feedback·feature:report·app)도 성공했다. APK는 `android/app/build/outputs/apk/fake/debug/app-fake-debug.apk`다. 최초 빌드 중 추가한 경계 처리의 형식 검사 오류는 포맷 정리 후 재실행해 해소했다. 마지막 실행은 소스 수정 없이 테스트·형식 검사·패키징을 함께 끝냈다.
- 짧은 기록은 업로드가 끝나고 보류가 풀리기 전까지 반응을 PENDING으로 둔다. 명시적으로 버린 기록의 미전송 반응만 함께 삭제한다. 이를 위한 Room 테스트 2개와 공통 전송 보류 테스트 1개, 기존 `UploadHoldRepositoryTest` 15개가 최종 106개에 포함된다.

### T070 시나리오별 확인 범위

아래는 2026-10-28 KST 자동 검증과 소스 대조 결과다. **자동 통과**는 해당 서버·저장소·상태 계약을 fake provider로 확인했다는 뜻이며, 설치한 앱과 실제 서버를 연결해 전 과정을 실행했다는 뜻이 아니다. **부분**은 앱·서버 왕복을 실행하지 않은 항목이다. quickstart는 현재 34개 시나리오이며 tasks의 T070 원문은 1~29개다.

| # | 상태 | 근거 / 남은 확인 |
| --- | --- | --- |
| 1 | 부분 | `FeedbackFlowIntegrationTest` 생성·API 통과. 실제 결과 화면 배치·노출 시간은 미실행 |
| 2 | 부분 | `FeedbackInputContractTest`·`FeedbackInputAssemblerTest` 피로 입력 검사 통과. 지정 문장을 넣은 앱 왕복은 미실행 |
| 3 | 부분 | 같은 입력 테스트에서 심박 입력·모드별 제한 검사 통과. 실기기 워치 수집은 미실행 |
| 4 | 자동 통과 | 입력 key 집합·금지 정보·provider prompt 검사 통과 |
| 5 | 부분 | 행동 불일치 validator·재시도 제외 검사 통과. 지정 결과 화면은 미실행 |
| 6 | 부분 | 011 상세의 실제 저장소 조회·재열람 무반응 검사 통과. 화면 이탈 뒤 3초 왕복은 미실행 |
| 7 | 자동 통과 | 277 반영 뒤 `ResultSectionsTest`가 대기→한 문장·두 문장 완료에서 AI 카드 높이와 다음 항목 y 좌표가 같음을 320dp·280dp·글꼴 2배에서 확인. 버튼 포함 높이 예약. 설치 앱 스크린샷 비교는 미실행 |
| 8 | 부분 | `FeedbackAiSourceTest` 8초 접힘·재열람 검사 통과. 설치 앱의 011 이동은 미실행 |
| 9 | 자동 통과 | `FeedbackWorkerRetryTest` 5xx 두 번·최대 두 시도·FAILED 검사 통과 |
| 10 | 자동 통과 | 같은 테스트의 첫 실패 뒤 성공 검사 통과 |
| 11 | 자동 통과 | 같은 테스트의 두 번 timeout·TIMED_OUT 검사 통과 |
| 12 | 부분 | outbox 업로드 순서·실패 시 반응 보류 검사 통과. 비행기 모드 앱 왕복은 미실행 |
| 13 | 부분 | 출력 validator·재시도 제외 검사 통과. 결과 화면 전체 항목 보존은 미실행 |
| 14 | 부분 | 입력에 없는 숫자 validator 검사 통과. 지정 샘플 앱 왕복은 미실행 |
| 15 | 부분 | 문장 수 상한 validator 검사 통과. 지정 샘플 앱 왕복은 미실행 |
| 16 | 자동 통과 | `FeedbackFlowIntegrationTest` 동일 run 재전송·보강 세 번에도 요청/호출 한 번 검사 통과 |
| 17 | 자동 통과 | 같은 시각·다른 runId의 독립 요청 검사 통과 |
| 18 | 부분 | `FeedbackConsentIntegrationTest` 철회 전 문장 유지·철회 뒤 호출 차단 통과. 276 반영 뒤 `ResultScreenTest` 미동의 안내 표시·블록 순서 유지, `FeedbackConsentNavigationTest` 설정 이동·복귀 통과. 설치 앱 왕복은 미실행 |
| 19 | 자동 통과 | 같은 테스트의 문구 개정 뒤 재동의 전 NO_CONSENT 검사 통과 |
| 20 | 자동 통과 | 같은 테스트의 재동의 뒤 신규 run만 생성 검사 통과 |
| 21 | 자동 통과 | 요청 생성 후 철회·호출 직전 재확인 검사 통과 |
| 22 | 부분 | 유효 측정 입력·무효 측정 자리 미표시 검사 통과. 003부터 전체 앱 이동은 미실행 |
| 23 | 자동 통과 | `FeedbackPauseIntegrationTest` 중지·재개 API와 기존 PAUSED 보존 검사 통과 |
| 24 | 자동 통과 | `FeedbackStoredVersionsIntegrationTest` 저장 메타데이터·버전 검사 통과 |
| 25 | 자동 통과 | `FeedbackAdminIntegrationTest` 비식별 표본 응답 검사 통과 |
| 26 | 자동 통과 | retention 테스트의 만료 입력·원문·검사 상세 정리와 문장 유지 검사 통과 |
| 27 | 자동 통과 | 서버 감춤과 앱 `FeedbackHiddenTest`·`FeedbackResultOrderingTest`의 감춤·늦은 응답 역전 방지 검사 통과 |
| 28 | 부분 | 서버 반응 7개·Room/outbox 5개·011 무반응·버튼 Compose·ViewModel 검사 통과. 오프라인 앱 왕복 확인 필요 |
| 29 | 자동 통과 | `FeedbackPauseIntegrationTest`·`InputItemsVersionGuardTest` 문구 버전 불일치 중지 검사 통과 |
| 30 | 부분 | 입력 계약의 인터벌 필드·judgeable 제한 검사 통과. 지정 샘플 앱 왕복은 미실행 |
| 31 | 자동 통과 | `FeedbackConsentPurgeIntegrationTest` 철회한 동의 행의 민감 입력 정리·타 계정 보존 검사 통과 |
| 32 | 부분 | 상태/폴링 테스트의 진입 deadline 검사 통과. 20초 뒤 실제 동기화·상세 이동은 미실행 |
| 33 | 자동 통과 | 철회 후 재동의한 새 동의 행의 입력 보존 검사 통과 |
| 34 | 자동 통과 | `InputItemsVersionGuardTest` 미반영 동의 항목 차단 검사 통과. 실제 외부 호출 없음 |

009의 고정 높이·미동의 안내 연동은 276·277 병합으로 해결됐다(7·18번). 위 표의 **부분** 항목은 이후 맨 위 "T070 quickstart 1~29 실행"에서 로컬 서버로 다시 확인했다.

## 2026-10-27 MR !230 CI #298 — migration 번호 충돌 수정

- Jenkins가 U4와 최신 dev를 합친 결과에서 `V34__feedback_review_snapshot.sql`과 dev의 `V34__push_devices.sql`이 충돌했다. 로컬에서도 `AdminMigrationEmbeddedPostgresTest` 5개가 `Found more than one migration with version 34`로 실패하는 것을 재현했다.
- dev `6263f10b`를 U4에 병합하고, 미배포인 010 migration만 V35로 옮겼다. SQL 내용과 이미 dev에 있는 V34 푸시 migration은 유지했다. tasks·data-model의 현재 migration 참조도 맞췄다.
- 수정 후 `./gradlew clean spotlessCheck test bootJar --no-daemon --max-workers=2 --console=plain --no-configuration-cache` 실행: JUnit XML 기준 752개 중 711개 통과, 실패 4개, 건너뜀 37개. migration·감사·운영자 인증·피드백 migration 테스트 20개는 모두 통과했고 포맷 검사·배포용 빌드도 성공했다.
- 실패 4개는 기존 `TrainingCollectionTest`·`TrainingNextRunLinkTest`·`TrainingPrivacyTest`·`TrainingPurgeTest`의 Docker 환경 초기화 오류다. 테스트를 제외하거나 다른 spec 코드를 바꾸지 않았다. 서버 전체 테스트 통과로 보고하지 않는다.
- CI Android 오류는 서버 단계 실패 직후 Jenkins가 `Sending interrupt signal to process`를 출력하고, daemon이 사용자 interrupt에 의해 종료됐다고 기록한 뒤 발생했다. 현재 로그 근거로 failFast에 따른 중단으로 판단하며 메모리·Jenkins 설정은 변경하지 않았다.


## 2026-10-27 추가 리뷰 — 재개 검사 중앙화

- 컨트롤러에 있던 재개 검사를 `FeedbackSettingsService.enable`로 옮겨 설정 행을 잠근 뒤 버전을 확인한다. 읽기 전용 `InputItemsVersionPolicy`를 기동 가드와 공유해 순환 의존성과 비교 로직 중복을 피했다. worker의 호출 전 재검사와 기존 HTTP 409 오류 코드는 유지했다.
- 서비스 직접 호출은 버전이 달라도 재개되던 상태를 먼저 재현했다. 수정 후 직접 호출·HTTP 요청 모두 거부하고 설정·이력을 보존하며, 문구 버전이 다시 맞으면 재개와 이력 추가가 성공하는 것을 실제 DB에서 확인했다. 잠금→검사→감사 기록 순서도 단위 테스트로 확인했다. 테스트 도우미가 예상된 API 예외까지 실패 처리하던 부분은 정상 409 응답을 검증할 수 있도록 수정했다.
- `./gradlew spotlessApply spotlessCheck test --tests 'com.learnrun.feedback.*' --tests 'com.learnrun.admin.*' bootJar --no-daemon --max-workers=2 --console=plain --no-configuration-cache`: **151개 통과, 실패·오류·건너뜀 0개**, 포맷 검사와 배포용 빌드 성공.
- 설정 행 잠금이 동의 문서 변경·발효까지 막는 것은 아니다. 기동 시 기존 중지 사유를 기록하는 정책은 이번에 바꾸지 않았다. 전체 서버 테스트와 Android 테스트는 재실행하지 않았으며, 아래 전체 서버 Docker 초기화 오류 기록은 별도다.

## 2026-10-27 MR !230 리뷰 반영

- 최신 dev(`acd0f151`)의 V32 학습·V33 운영 콘솔 migration을 유지하고, 미배포 010 migration은 V34로 옮겼다. 이전 기록의 V32 중복 차단은 아래 과거 실행 당시 결과다.
- 010 전용 앱 JWT 보안 체인을 제거하고 016의 운영자 세션·허용 목록·principal을 재사용한다. 앱 access token과 폐기된 운영자 세션을 모두 거부하고 허용된 운영자 세션만 통과한다. 중복 보안 체인 우선순위와 설정 prefix 불일치도 없앴다.
- 표본 추출은 `FOR UPDATE OF r SKIP LOCKED`로 다른 트랜잭션이 잠근 요청을 건너뛴다. 실제 PostgreSQL의 다른 스레드에서 요청을 잠근 상태로 추출이 기다리지 않고 끝나고, 해제 후 다음 추출에 포함되는지 확인했다.
- 정리는 요청 ID 순으로 최대 200건씩 `REQUIRES_NEW` 트랜잭션에서 커밋한다. 외부 조정 메서드는 `NOT_SUPPORTED`여서 전체 정리를 한 트랜잭션으로 감싸지 않는다. 잠긴 만료 요청은 건너뛰고 다음 실행에 정리하는 실제 DB 테스트와, 트랜잭션 매니저 대역으로 배치별 커밋·다음 배치 실패 시 기존 커밋 보존을 확인하는 단위 테스트를 추가했다. 200건은 운영 초안이다.
- V34에 추가 전용 `feedback_review_history`를 두고 수행자 해시·판정 시각·사유·메모·감춤 요청 여부를 기록한다. 재판정으로 과거 감춤 이력을 덮어쓰지 않는다. 이력 저장 실패 시 결과 감춤·판정 변경도 함께 롤백되는 실제 DB 테스트를 추가했다. 정리 후 익명 표본의 이력은 유지하고, 계정 연결이 남은 표본은 탈퇴 시 함께 삭제되는지 각각 검증했다. 처음에 정리 후에도 탈퇴로 익명 이력을 찾을 수 있다고 가정한 테스트는 실패했으며, 계정 연결을 다시 만들지 않고 기존 비식별 보관 계약에 맞춰 테스트를 분리했다.
- 최종 선택 검증: `./gradlew spotlessApply spotlessCheck test --tests 'com.learnrun.feedback.*' --tests 'com.learnrun.admin.*' bootJar --no-daemon --max-workers=2 --console=plain --no-configuration-cache` 성공. **148개 통과, 실패·오류·건너뜀 0개**. 010과 새 016 인증·감사 기능을 함께 확인했다.
- 전체 서버 회귀(`spotlessApply spotlessCheck test bootJar`, 동일 실행 옵션): 총 660개 중 **619개 통과, 4개 실패, 37개 건너뜀**. 실패는 이번 MR에서 변경하지 않은 dev의 `TrainingCollectionTest`·`TrainingNextRunLinkTest`·`TrainingPrivacyTest`·`TrainingPurgeTest` 초기화 오류다. `TrainingTestSupport` 정적 초기화에서 Docker 사용 가능 여부와 관계없이 `postgres.start()`를 호출하며, 현재 환경에서 `Previous attempts to find a Docker environment failed`가 발생했다. 테스트를 제외하거나 다른 spec의 코드를 고치지 않았다. 포맷 검사·컴파일·`bootJar`는 성공했고, 서버 전체 테스트 통과로 보고하지 않는다.
- 이번 변경은 서버 코드이며 Android 코드 변경·재검증, 실기기·실제 GMS 호출은 포함하지 않는다.

## 2026-10-27 US4 운영 기능 — T052~T062

S15P31E104-214의 11개 task를 구현했다. 아래 감춤 처리 기록은 먼저 실행한 Android 검증이며, 당시 남아 있던 서버 운영 기능은 이번 검증 범위에 포함됐다. Polish(T063~T070) 완료를 뜻하지 않는다.

- 운영자 전용 보안 체인: 기존 JWT·활성 세션 검증을 재사용하고 Google subject 허용 목록을 검사한다. 미인증 401, 일반 계정 403, 허용된 운영자만 접근한다. 허용 목록은 기본적으로 비어 있다.
- 생성 설정 변경과 감사 이력: 동시 변경을 잠금으로 직렬화하고 동일 값 재요청에는 이력을 추가하지 않는다. actor는 원문 subject가 아닌 해시다. singleton boolean ID 엔티티에 불필요한 `save`를 호출해 설정 변경이 실패하던 문제도 수정했다.
- 입력 항목과 현재 동의 문구 버전 불일치 시 기동 중지·호출 차단·운영자 재개 차단을 검증했다. 중지 기간 요청은 재개 후에도 PAUSED로 남는다.
- 표본 API: 계정·run 식별자와 개별 날짜를 응답에서 제외하고 추출 시점의 입력·문장·상태·지연·버전을 복사한다. V33에서 기존 링크가 있는 표본의 메타데이터를 보완한다. 알 수 없는 과거 메타데이터는 지어내지 않는다. dev의 V31 체중·V32 운영 콘솔 및 학습 스키마와 겹치지 않도록 미배포인 010 migration을 V33으로 옮겼다.
- 부적합 문장 감춤: revision·changeSeq를 증가시키고 반복 감춤은 멱등 처리한다. 이후 적합 판정만으로 문장을 복구하지 않는다. 실제 감춤 응답은 문장을 노출하지 않는다.
- 90일 정리: 운영 입력·원문 응답·검증 상세·표본 연결은 지우고 결과 문장은 보존한다. 외부 호출 중 정리가 실행돼도 늦은 응답이 민감 필드를 복원하지 않는다. 기존 동의 철회 정리 테스트도 통과했다.
- 저장 기록: GENERATED·FAILED·REJECTED·TIMED_OUT의 상태별 문장·실패 사유·입력·지연·4개 버전을 검증했다. 재배포 전 대기 요청이 새 템플릿으로 처리되면서 예전 버전을 남기던 문제를 재현하고 실제 호출 직전 버전 갱신으로 수정했다.

### 자동 검증

- **과거 통합 차단 기록**: 추가 dev(`2ffa2fa0`) 병합 후 010 migration을 V33으로 옮겼다. `spotlessCheck`·`bootJar`는 성공했으나 `FeedbackMigrationEmbeddedPostgresTest` 4개는 `Found more than one migration with version 32`로 실패했다. 원인은 dev에 이미 있는 `V32__admin_console.sql`·`V32__training_schemas.sql` 중복이다. 두 파일은 당시 010 변경 범위에서 수정하지 않았다. 이후 해결과 재검증은 위 리뷰 반영 기록을 따른다.
- 최신 dev(`2af5b5a2`) 병합 후 V31 체중·V32 표본 migration을 함께 적용해 같은 전체 회귀 명령을 재실행했다. **614개 중 577개 통과, 실패·오류 0개, 건너뜀 37개**, 포맷 검사와 `bootJar` 성공. 기존 건너뜀 27개 외 WeightApiTest 9개·WeightMigrationTest 1개가 Docker 미사용 조건으로 추가 제외됐다. 아래 575개 결과는 병합 전 실행 기록이다.
- `cd server; ./gradlew spotlessApply spotlessCheck test --tests 'com.learnrun.feedback.*' --no-daemon --max-workers=2 --console=plain --no-configuration-cache`: **120개, 실패·오류·건너뜀 0건**.
- 서버 전체 회귀: `./gradlew spotlessCheck test bootJar --no-daemon --max-workers=2 --console=plain --no-configuration-cache` 성공. JUnit XML 총 575개 중 **548개 통과, 실패·오류 0개, 건너뜀 27개**다. 건너뜀은 CopernicusTileReadTest 2개(DEM 테스트 자료 미설정), DistanceMilestoneApiTest 7개·DistanceMilestoneMigrationTest 1개·FoundationContractTest 8개·FoundationSyncIntegrationTest 9개다. 건너뛴 검증을 통과로 간주하지 않는다.
- embedded PostgreSQL·실제 Flyway migration·MockMvc·실제 JWT를 사용했다. 외부 생성기는 fake이며 테스트용 새 템플릿도 실제 registry로 읽는다.
- Android 감춤 관련 88회 검증은 아래 선행 실행 기록을 따른다. 이번 서버 변경 후 Android 전체 테스트를 다시 실행한 것은 아니다.
- 실기기·실제 GMS·운영 허용 목록 설정·원격 CI·quickstart 1~34 전체 수동 검증은 포함하지 않았다. Jira 상태 변경과 push·MR 생성도 별도다.

## 2026-10-27 US4 감춤 처리 — T056·T062

이 선행 실행의 범위는 S15P31E104-214의 앱 감춤 처리다. 당시에는 서버 운영자 API·90일 보관 정리와 Polish가 남아 있었다. 이후 서버 검증은 위 기록을 참고한다.

### 수정 전 재현

- fake 감춤 응답을 실제 저장소로 받으면 Room 문장이 지워지고 `Empty(HIDDEN)`이 되는 기본 동작은 확인했다.
- 지연된 GENERATED polling 응답이 HIDDEN 증분 조회 뒤 도착하면 이전 문장이 되살아났다. 낮은 revision 응답과 같은 revision 재전송도 기존 값을 덮어썼다.
- `FeedbackResultOrderingTest`의 세 시나리오가 수정 전 assertion 실패, 수정 후 통과하는 것을 확인했다. 감춤은 해제하지 않는 API 계약도 함께 검증했다.
- Room의 실제 스레드 작업을 기다리는 polling 테스트는 `Dispatchers.Default`에서 실행했다. 가상 시간이 먼저 8초를 진행해 조회를 취소하던 초기 테스트 구성은 수정했다.

### 최종 자동 검증

[quickstart.md](quickstart.md)의 US4 감춤 자동 검증 명령으로 실행했다. 최종 JUnit XML 기준 총 **88회**, 실패·오류·건너뜀 0건이다. 공통 테스트를 두 Android variant에서 실행한 횟수를 포함하며, 중간 실패와 재실행 횟수는 합산하지 않았다.

| 모듈·variant | 실행 수 | 범위 |
| --- | ---: | --- |
| core:data / fakeDebug | 39 | feedback package 전체 37개, RecordDetailAssemblerTest의 LATE_FEEDBACK 2개 |
| core:data / serverDebug | 28 | feedback package의 공통 저장소·조회·동의·API·응답 순서 검증 |
| feature:feedback / debug | 12 | AI 자리 상태 전이·감춤·표시 시간 회귀 |
| feature:report / debug | 8 | ResultSectionsTest: READY 문장, HIDDEN·EXPIRED 접힘 등 |
| feature:records / debug | 1 | RecordsListDetailTest의 LATE_FEEDBACK: 표시된 문장이 감춤 후 제거됨 |

- core:data·feature:feedback의 이번 브랜치 변경 Kotlin 파일에 한정한 ktlint 검사 통과. 임시 init script로 검사 대상을 제한했으며 저장소 전체 검사 통과는 아니다.
- 저장소는 실제 DefaultFeedbackRepository·Room in-memory, API는 fake 또는 제어 가능한 대역, 화면은 Robolectric을 사용했다. 기록 상세의 실제 010 Room reader 연결도 확인했다.
- serverDebug는 Android 데이터 모듈 variant다. 서버 HTTP 왕복·운영자 감춤 API 호출·실기기 수동 검증·원격 CI는 실행하지 않았다.
- 이전 임시 Gradle 변환 캐시에서 결과 디렉터리 누락 경고가 반복돼 해당 실행을 중단했다. 새 임시 Gradle 사용자 홈에서 최종 검증했으며, 기존 캐시·사용자의 Gradle 설정·SDK 설정은 변경하지 않았다.

### 문서 정리

- plan·research·data-model의 요청 생성 시점을 report 커밋 뒤 새 트랜잭션으로 통일했다.
- 실제 migration V24, SC-008, 서버 CoachRuleCheck의 별도 구현과 일관성 확인 이슈를 반영했다.
- 이미 연결된 011 기록 상세의 미완료 연동 노트를 정정하고, 감춤 응답의 revision 병합 규칙을 Android 계약에 적었다.
- quickstart의 설정 prefix·variant 테스트 명령을 바로잡고 이번 선택 검증 명령을 추가했다.
