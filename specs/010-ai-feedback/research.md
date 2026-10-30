# 010 기술 결정

기준일: 2026-10-19. 001 research의 공통 결정(서버 전용 GMS 호출, `FeedbackProvider` port, 동의 이력 모델, outbox 동기화)은 다시 정하지 않고 010에 필요한 부분만 정한다. 001 계약 1.1.0은 `FeedbackProvider` port 선언만 두고, 시그니처(`ProviderOutcome generate(ProviderRequest request)`, 동기 호출)는 010 [contracts/feedback-provider.md](contracts/feedback-provider.md)를 따른다. 구현·fake·`ConsentGate`·설정 키 `feedback.provider`는 010이 만든다.

## R1. 요청 시점과 트리거

- **Decision**: 001 `RunAreaApplied(REPORT)` 이벤트를 `AFTER_COMMIT`에서 받아 `FeedbackRequestService.ensure`의 새 트랜잭션으로 `feedback_requests` 행을 만든다(runId unique). 요청 행 커밋 뒤 worker를 바로 깨우고, 놓친 대기 행은 1초 간격 poller가 집는다. report 커밋과 요청 행 생성 사이에 서버가 멈추면 poller만으로 복구할 수 없으므로 앱의 `POST /me/runs/{runId}/feedback` 멱등 보강 경로를 사용한다.
- **Rationale**: FR-002는 결과가 저장되고 서버에 반영된 뒤 요청하라고 한다. 고칠 점·추천·범위 안 시간 비율이 `report`에 있으므로 `start`·`tracking`만 반영된 시점에는 입력을 만들 수 없다. 001의 커밋 뒤 이벤트 계약을 따르고, 피드백 요청 생성 실패가 run 동기화 트랜잭션을 되돌리지 않게 분리한다. 요청 누락은 앱 보강 경로로 복구한다.
- **Alternatives considered**: 앱이 동기화 ack 뒤에 요청하는 방식은 앱이 꺼지면 요청이 빠진다. message broker(Kafka·RabbitMQ)는 단일 서버 규모에서 운영 부담만 늘린다.

`report` 반영 시 `perceivedExertion`이 아직 null일 수 있다(체감 강도 입력이 결과 화면 맨 아래에 있다). 입력을 기다리면 15초 안에 보여 줄 수 없으므로 null인 채로 보낸다. 체감 강도가 나중에 들어와도 피드백을 다시 만들지 않는다(FR-003).

무효 측정은 행을 만들지 않는다. 판단은 같은 run의 `MeasurementResult.valid`로 하며, 측정 결과가 아직 서버에 없으면 `PENDING`(worker가 집지 않음)으로 두고 foundation sync에서 측정 결과가 들어올 때 다시 판정한다.

## R2. 동의 판정

- **Decision**: `ConsentGate`가 두 번 판정한다. (1) 요청 행 생성 때, (2) GMS 호출 직전. 통과 조건은 모두 만족해야 한다.
  1. run `start.aiConsentId`가 null이 아니고 같은 계정의 `AI_FEEDBACK` 동의 행이다.
  2. 그 행의 `agreedAt` ≤ run `startedAt`이고, 시작 시점에 철회되지 않았다.
  3. 판정 시점에 그 행이 철회되지 않았다(`withdrawnAt` null).
  4. 판정 시점의 effective 상태가 `GRANTED`다. 문구 버전이 바뀌어 `RECONSENT_REQUIRED`면 막는다.
  하나라도 실패하면 결과 상태를 `NO_CONSENT`로 저장하고 외부 호출을 하지 않는다.
- **Rationale**: FR-001·FR-019·FR-020과 001 research 7의 보수적 기본값(철회 시 미발송 요청도 차단)을 그대로 적용한다. 앱이 보낸 boolean이 아니라 서버 이력만 믿는다. 재동의 후 시작한 run만 새 consent id를 가지므로 철회 기간 run에 소급 생성하지 않는다.
- **Alternatives considered**: 생성 시점 한 번만 확인하면 대기 중 철회를 놓친다. 현재 상태만 보는 방식은 철회 기간 run에 소급 전송한다.

offline 철회는 001 SyncCoordinator가 동의 outbox를 run보다 먼저 보내므로 대부분 (1) 단계에서 막힌다. 서버가 아직 모르는 철회는 집행할 수 없고, 앱은 001 규칙대로 전송 대기 상태를 보여 준다.

## R3. 입력 요약 허용 목록

- **Decision**: `FeedbackInput`은 아래 필드만 갖는 DTO다. 이 밖의 정보를 담을 필드 자체가 없다. 시각은 모두 러닝 시작 기준 offset(초)이다.

| 그룹 | 필드 | 출처 |
| --- | --- | --- |
| 러닝 | `runKind`, `stageNumber`(선택 스테이지), `stageRunOrdinal`, `axis` | 001 start |
| 목표 | `goalDurationMs?`, `goalDistanceMeters?`, `goalTargetTimeMs?`, `targetPaceFastSecPerKm`, `targetPaceSlowSecPerKm` | 001 start(goal·targetPace) |
| 수행 | `gapSplitPacesSecPerKm[]`, `cadenceAvgSpm?`, `cadenceEarlySpm?`, `cadenceLateSpm?`, `distanceMeters`, `movingMs` | 001 tracking |
| 결과 | `inRangeTimeRatio?`, `passed?`, `perceivedExertion?` | 009 report |
| 체크인 | `pain`, `painAreas[]`(005 고정 코드), `fatigue` | 001 계약 1.1.0 `CheckIn.painAreas`(deprecated `painArea`는 읽지 않는다) |
| 피로 | `fatigueSignals[]{kind, startOffsetSec, causes[]}` | 008 |
| 심박(워치만) | `heartRateDriftPercent?`, `overloadMs?` | 001 계약 1.1.0 `Tracking.fatigueEvaluation`(008이 씀) |
| 인터벌(인터벌만) | `intervalFastAverageRatio?`, `intervalPassed?`, `intervalFinishedSegments?`, `intervalPlannedSegments?`, `intervalCompleted?` | 001 계약 1.1.0 `Tracking.intervalSummary`(007이 씀)의 `fastAverageRatio`·`passed`·`finishedWorkSegments`·`plannedWorkSegments`·`completed` |
| 코칭 기준 | `improvementKind`, `improvementEvidence{}`, `recommendationKind` | 001 계약 1.1.0 `Report.improvement`(009가 씀), report 추천 |
| 사용자 | `experience` | 001 profile |

- **Rationale**: FR-005·FR-006을 그대로 옮겼다. FR-007의 날짜 금지 때문에 피로 시작 시각도 offset으로 바꾼다. 목표 체중(`targetWeightKg`)은 FR-005의 "시간·거리·목표 페이스 범위"에 없고 민감도가 높아 뺀다. 고칠 점은 009가 만든 문구 대신 종류와 근거 숫자만 보낸다. 문구는 앱에서 만든 문자열이라 서버가 내용을 보장할 수 없다.
- **Alternatives considered**: RunRecord를 통째로 보내고 provider adapter에서 지우는 방식은 누락 한 번이 곧 유출이라 제외했다. 날짜를 "n일 전"으로 바꿔 보내는 방식도 FR-007 취지에 어긋난다.

세부 산출 규칙(초안):

- `stageRunOrdinal`: 같은 계정에서 `kind`가 MAINTENANCE·CHALLENGE·INTERVAL인 run을 `startedAt` 순으로 센 이 run의 순번(1부터). 측정은 세지 않는다.
- 케이던스 초반·후반: 이동 시간 앞 1/3, 뒤 1/3 구간의 평균 spm. 케이던스 표본이 없으면 셋 다 null.
- `gapSplitPacesSecPerKm`: 1km 완주 구간만. GAP 미계산이면 빈 목록.
- 측정(ASSESSMENT): `inRangeTimeRatio`·`passed`는 null, `stageNumber`·`stageRunOrdinal`·`recommendationKind`도 null(spec Edge Cases).
- 인터벌 다섯 값은 `kind=INTERVAL`이고 `tracking.intervalSummary`가 있을 때만 넣고, 그 밖의 run은 모두 null이다. 인터벌 run은 001 규칙상 `report.inRangeTimeRatio`가 null이므로 페이스 범위 판단은 이 값들로만 한다(spec Clarifications 2026-10-22). 이 항목을 넣은 입력 목록은 `input-items-v1.json`부터 포함한다(아직 배포 전이라 v1에 바로 넣었다. 배포 뒤 항목이 바뀌면 v2로 올린다).
- 인터벌을 판정할 수 없는 run(`intervalSummary.judgeable=false`, 구간을 거의 못 끝낸 중도 종료 등)은 `intervalFastAverageRatio`·`intervalPassed`가 null로 들어간다. 다른 값을 지어 채우지 않는다. 이때 R5 지시문은 "인터벌 달성 여부·페이스 평가를 말하지 않는다"를 따르고, 숫자 일치 검사는 입력에 있는 값(계획·끝낸 구간 수 등)만 허용한다.
- 심박 두 값은 run `mode`가 PHONE_WATCH·WATCH이고 `Tracking.fatigueEvaluation`의 디커플링·과강도 누적 값이 있을 때만 넣는다. `fatigueEvaluation`이 null이거나(008 판정 제외·워치 없음) 값이 비어 있으면 null로 보낸다.
- `Report.improvement`가 null이면(측정 등 009가 고칠 점을 만들지 않은 run) `improvementKind`는 null, `improvementEvidence`는 빈 객체다. 문구 키는 보내지 않고 종류와 근거 숫자만 보낸다.

검증: 계약 테스트가 `FeedbackInput` JSON의 key 집합을 `feedback/input-items-v1.json`과 비교하고, 금지 패턴(위도·경도 범위의 소수 쌍, `@`, 전화번호, UUID, ISO 날짜)이 직렬화 결과에 없는지 전수 검사한다(SC-002). 로그에는 requestId·상태·지연만 남기고 입력·응답 본문은 남기지 않는다.

## R4. 입력 항목과 동의 문구 맞추기(FR-008)

- **Decision**: `input-items-v1.json`에 입력 항목 목록과 대응하는 `AI_FEEDBACK` 동의 문구 버전을 함께 적는다. 서버 기동 시 현재 effective 동의 문서 버전과 항목 파일의 버전이 다르면 피드백 생성을 `PAUSED`로 시작하고 경고한다. 항목을 늘리면 001 동의 문구 버전도 올린다. clarify(2026-10-22)로 인터벌 항목이 처음부터 들어가므로, 001 `AI_FEEDBACK` 동의 문구에 인터벌 결과 항목이 들어간 버전이 생길 때까지 외부 전송을 막는다. 버전 비교만으로는 막지 못하므로(항목 파일과 현재 문구가 둘 다 `1.0.0`) 항목 파일의 `pendingConsentUpdate`에 항목이 남아 있고 provider가 외부 전송(`gms`)이면 `InputItemsPendingConsentGuard`가 기동 때 `generationEnabled=false`, `reason=INPUT_ITEMS_PENDING_CONSENT`로 바꾸고, worker도 호출 직전 같은 조건이면 `PAUSED`로 끝낸다. fake provider는 외부로 보내지 않으므로 막지 않는다. 001이 문구를 올리면 항목 파일의 `consentTextVersion`을 그 버전으로 바꾸고 `pendingConsentUpdate`를 지운다(tasks T073·T074). **반영(2026-10-28, S15P31E104-279)**: 001 `AI_FEEDBACK` 1.1.0(V36)이 실제 입력 31개 항목을 모두 '보내는 항목'으로 적었다. 1.0.0이 빠뜨렸던 인터벌 결과뿐 아니라 스테이지 단계, 목표 범위 안 시간 비율, 통증 부위, 피로 신호, 러닝 경험, 심박 변화·과강도 시간, 다음 러닝 코칭 기준도 넣었다. 항목 파일은 `consentTextVersion: 1.1.0`이고 `pendingConsentUpdate`를 지웠다. 버전 불일치 차단(`InputItemsVersionPolicy`)과 대기 항목 가드는 그대로 두어, 다음에 항목을 늘릴 때 같은 방식으로 막는다.
- **Rationale**: 항목과 고지가 어긋난 채로 전송하는 상황을 배포 단계에서 막는다.
- **Alternatives considered**: 문서 리뷰만으로 맞추는 방식은 누락을 막지 못한다.

## R5. 프롬프트 템플릿과 버전

- **Decision**: 템플릿은 `feedback/prompts/{promptVersion}/system.txt`, `user.txt`로 서버 resource에 둔다. 초기값 `feedback-v1`. 활성 버전은 설정값이고 요청마다 `promptVersion`, `coachRulesVersion`, `validatorVersion`, `inputItemsVersion`을 저장한다(FR-021의 "판정 기준 버전"). 모델에는 JSON `{"sentences": [..], "nextAction": "..."}`만 돌려 달라고 요청한다. 시스템 지시에는 코치 이름·해요체·1~2문장·각 60자·입력에 있는 숫자만·원인·질환 금지·고칠 점/추천과 같은 방향의 행동만 권하기를 넣는다. 인터벌 값이 null이면 인터벌 달성 여부와 페이스 평가를 말하지 않는다는 지시도 넣는다(R3).
- **Rationale**: 버전을 남겨야 표본 검토에서 문제가 난 템플릿을 찾을 수 있다. 구조화된 응답이 있어야 문장 수와 행동 일치를 기계적으로 검사할 수 있다.
- **Alternatives considered**: DB에 템플릿을 두고 운영 중 수정하는 방식은 리뷰 없이 바뀐다. 자유 텍스트 응답은 문장 분리가 불안정하다.

GMS가 JSON 모드를 지원하는지는 R10의 확인 항목이다. 지원하지 않으면 지시문으로만 JSON을 요구하고, 파싱 실패는 `REJECTED`(사유 `FORMAT`)로 처리한다.

## R6. 출력 검사

- **Decision**: `FeedbackOutputValidator`가 아래 순서로 검사하고 처음 실패한 항목을 사유로 남긴다. 실패하면 다시 생성하지 않는다(검사 탈락은 재시도 대상이 아니다).

| 순서 | 검사 | 규칙(초안) | 사유 코드 |
| --- | --- | --- | --- |
| 1 | 형식 | JSON 파싱, `sentences` 배열 | `FORMAT` |
| 2 | 개수 | 공백 제거 후 빈 문장 제외. 0개면 `EMPTY`, 3개 이상이면 `TOO_MANY`로 탈락(spec FR-009, 앞 2개만 골라 쓰지 않는다) | `EMPTY`, `TOO_MANY` |
| 3 | 길이 | NFC 정규화 후 문장별 60자(code point) 이하 | `TOO_LONG` |
| 4 | 언어 | 문자 중 한글 비율 0.6 이상, 허용 라틴 토큰은 `km`, `bpm`, `GAP`뿐 | `NOT_KOREAN` |
| 5 | 코치 규칙 | 001 `CoachPhraseRuleChecker.check(text, AI_FEEDBACK, rules)` 실패 0건(이름·해요체·금지 표현·원인 단정·질환명) | `COACH_RULE` |
| 6 | 통증 원인 | 통증 부위 단어와 원인 표현(`때문`, `탓`, `원인`, `부상`, `염증` 등 lexicon)이 함께 나오면 탈락 | `PAIN_CAUSE` |
| 7 | 숫자 일치 | 문장의 모든 숫자가 입력에서 만든 허용 숫자 집합에 있어야 한다 | `NUMBER_MISMATCH` |
| 8 | 행동 일치 | 아래 행동 충돌표에 걸리면 탈락 | `ACTION_MISMATCH` |

- **Rationale**: FR-009~FR-013을 결정적으로 검사할 수 있는 규칙으로 바꿨다. 다시 생성하지 않는 이유는 15초 안에 두 번 생성할 여유가 없고, GMS quota가 확인되지 않았기 때문이다.
- **Alternatives considered**: 두 번째 LLM으로 검사하는 방식은 비용·지연이 두 배이고 결과도 비결정적이다. 금지 문자열만 보는 방식은 숫자·행동 불일치를 못 잡는다.

### 5단계 코치 규칙: 앱·서버 일관성(S15P31E104-280)

- **비교 결과(2026-10-28, dev `ce747366`)**
  - 규칙 원본은 양쪽 모두 `shared/coach/coach-rules.json` 1.0.0 하나다. 서버는 `processResources`로 resource에 넣고 `CoachRulesTest`가 바이트·SHA-256 일치를 본다. 앱은 `checkCoachPhrases`가 phone·watch 사본의 버전·SHA-256을 확인한다. 실행 중에 양쪽 버전이 같은지는 따로 확인하지 않고 같은 커밋에서 빌드하는 것에 기댄다.
  - 서버 `CoachRuleCheck`는 앱 `DefaultCoachPhraseRuleChecker`의 세 규칙(표시명 외 이름, 해요체, 금지 표현)을 옮긴 별도 구현이다. 판정 기준은 같지만 출력이 다르다. 앱은 위반을 모두 종류별로 내고, 서버는 첫 위반 하나를 `COACH_RULE`과 상세(`NAME_MISMATCH`·`SPEECH_LEVEL_MISMATCH`·`FORBIDDEN_EXPRESSION:<표현>`)로 낸다.
  - 버그 1건을 고쳤다. 서버 Java 문자열의 `"\s+"`는 Java 15부터 공백 한 칸(U+0020)으로 해석돼 탭·줄바꿈을 공백으로 보지 않았다. 그래서 `약을\t드세요` 같은 금지 표현을 놓치고 `잘했다.\t좋아요`를 한 문장으로 봐 해요체로 통과시켰다. Java 소스에서 `"\\s"`로 고쳐 앱과 같게 했다.
  - 검사 대상이 다르다. 앱은 빌드·테스트 때 등록된 정적 문구(자리표시자 포함)를 채널별로 보고, 서버는 실행 중 AI가 만든 1~2문장을 본다. 앱 `CoachChannel`에는 `AI_FEEDBACK`이 없고, 서버 검사는 숫자 예외·음성 규칙이 없는 앱 `NOTIFICATION` 채널과 같은 범위다.
- **Decision**: 언어가 다른 두 구현을 하나로 합치지 않는다. 001은 서버 공용 검사기를 따로 두지 않는다. 대신 001 규칙 원본과 함께 앱·서버 공용 판정 사례 `shared/coach/coach-phrase-cases.json`(`schemaVersion`, `rulesVersion`)을 유지하고, 앱 `CoachPhraseCasesParityTest`(NOTIFICATION 채널)와 서버 `CoachRuleCheckParityTest`가 같은 사례를 읽어 판정이 같은지 확인한다. 앱은 기대 위반 종류를 모두, 서버는 검사 순서(이름 → 해요체 → 금지 표현)의 첫 위반을 비교한다. 사례의 `rulesVersion`이 규칙 원본 버전과 다르면 두 테스트가 모두 실패해 규칙을 바꿀 때 사례도 함께 고치게 한다.
- **회귀 검증 범위**: 정상 해요체(물음표·'죠'·끝 이모지·쉼표와 숫자·소수점 `1.5km`), 이름 절과 '코치'를 붙인 다른 이름(공백·탭·줄바꿈 변형), 합쇼체·해라체·반말과 공백·탭·줄바꿈·NBSP 문장 경계, 금지 표현 14개 전부와 공백 두 칸·탭·줄바꿈·띄어쓰기 없는 변형. 한쪽에만 있는 규칙은 비교에서 뺀다: 앱의 음성 문장 수·글자 수·TTS 길이·화면 숫자 예외, 서버의 NFC 정규화·60자·한글 비율·통증 원인·숫자·행동 검사.
- **Rationale**: Kotlin과 Java 구현을 하나로 만들려면 공용 모듈이나 JVM 라이브러리 배포가 필요한데, 서버가 앱 모듈에 기대게 되거나 빌드가 무거워진다. 012 XP 규칙(`shared/engagement/xp-rule-cases.json`)처럼 사례 파일을 함께 쓰면 각자 구현을 두고도 판정 차이를 테스트에서 바로 잡을 수 있다. 이번 비교에서 찾은 정규식 버그도 이 사례의 탭·줄바꿈 변형으로 다시 생기지 않게 막는다.
- **Alternatives considered**: 서버가 앱 `core:domain`을 의존해 같은 클래스를 쓰는 방식은 Android 모듈 구조를 서버 빌드에 끌어들인다. 규칙을 문장 패턴 DSL로 원본에 적어 양쪽이 해석하는 방식은 지금 규칙 세 개에 비해 과하다.

허용 숫자 집합: 입력의 모든 수치를 화면에 쓰는 표현으로 바꿔 만든다. 시간은 분 단위 정수(내림·반올림 둘 다), 거리는 km 소수 1자리와 정수, 비율은 % 정수, 페이스는 분:초와 분, 심박 드리프트는 % 정수, 단계 번호·순번·구간 번호·문장에 흔한 `1`, `2`(구간 서수)는 허용한다. 한글 수사("세 번째")는 지시문으로 숫자 사용을 요구하고, 놓친 경우는 표본 검토(US4)가 잡는다.

행동 충돌표(`action-lexicon-v1.json`, 초안):

| 009 기준 | 문장에 나오면 탈락하는 행동 표현 |
| --- | --- |
| 추천 MAINTENANCE 또는 NONE | 기록 도전·스테이지 올리기 권유(`도전해`, `다음 단계`, `올려 봐요`) |
| 추천 CHALLENGE | 쉬기·낮은 스테이지 권유(`낮은 단계`, `쉬어 가요`) |
| 고칠 점 FATIGUE·FAST | 속도 올리기 권유(`더 빠르게`, `속도를 올려`) |
| 고칠 점 SLOW | 속도 낮추기 권유(`더 천천히`) |
| 고칠 점 VARIATION | 구간마다 다르게 달리라는 권유(`후반에 올려`, `막판 스퍼트`) |

모델이 돌려준 `nextAction`은 표현 표가 아니라 아래 `nextAction` 충돌표로 따로 비교한다. 문장 표현과 `nextAction` 중 하나라도 충돌하면 탈락이다. 고칠 점 종류 이름은 001 계약 1.1.0 `Report.improvement`의 종류(피로/변동/빠름/느림/없음)를 따르며 enum 철자는 009 plan과 맞춘다.

`nextAction` 충돌표(`action-lexicon-v1.json`의 `nextActionConflicts`, 초안):

| 009 기준 | 탈락하는 `nextAction` |
| --- | --- |
| 추천 MAINTENANCE 또는 NONE | `CHALLENGE` |
| 추천 CHALLENGE | `REST`, `MAINTENANCE` |
| 추천 null(측정) | `CHALLENGE` |
| 고칠 점 SLOW | `SLOW_DOWN` |
| 고칠 점 FATIGUE·FAST·VARIATION·NONE | 없음(속도 올리기 값이 enum에 없으므로 표현 표로만 본다) |

- `nextAction`이 null이면 이 표는 건너뛰고 문장 표현만 본다.
- `nextAction`이 enum(`MAINTENANCE`, `CHALLENGE`, `PACE_EVEN`, `SLOW_DOWN`, `REST`, `NONE`) 밖의 값이면 1단계 형식 검사에서 `FORMAT`으로 탈락한다.

## R7. 시간 한도·재시도·결과 화면 표시

- **Decision**: 시도별 hard timeout 20초(초안), 결과 화면 표시 한도 15초(spec 초안 값, 2026-10-30 8초에서 늘림)를 분리한다. 표시 한도는 **앱이 결과 화면에 들어온 시각(`resultOpenedAt`)부터** 센다(spec Clarifications 2026-10-22). 앱은 `resultOpenedAt + 15초` 안에 `GENERATED`를 받으면 문장을 띄우고 그 시각을 `shownOnResultAt`으로 남긴다. 그때까지 못 받으면 자리를 접고, 그 뒤 도착한 문장은 011 상세에서만 보인다. 결과 화면을 다시 열면 `shownOnResultAt`이 있는 run만 문장을 다시 보여 준다(US2-5). 재시도는 1회(spec 초안 값)이며 대상은 timeout·연결 오류·5xx·429다. 429는 `Retry-After`가 남은 hard timeout 안이면 기다리고, 아니면 바로 실패로 본다. 4xx(429 제외)는 재시도하지 않는다. 최종 상태는 두 시도 모두 timeout이면 `TIMED_OUT`, 그 외 실패면 `FAILED`다. 서버의 `displayOnResult`(`latencyMs ≤ 15000`)는 원인 분석용 보조 지표로만 남기고 표시 판단에 쓰지 않는다.
- **Rationale**: US2-1은 늦게 도착한 문장을 011에서 보여 주라고 하므로 15초에서 연결을 끊으면 안 된다. 사용자가 체감하는 시간은 결과 화면 진입부터라서 FR-014와 SC-001을 같은 기준으로 맞췄다. 서버 반영이 늦어 요청이 늦게 나가도 결과 화면에서 문장이 한참 뒤 튀어나오지 않는다. 재열람 때 같은 판단이 나오도록 처음 띄운 시각(`shownOnResultAt`)을 기준으로 삼는다.
- **Alternatives considered**: 15초에서 요청을 취소하면 늦은 문장을 잃는다. 첫 요청 시각(`firstSentAt`) 기준은 동기화가 늦을 때 화면 진입 수십 초 뒤에도 문장이 뜰 수 있어 clarify에서 버렸다.
- **측정 러닝(2026-10-30 결정)**: 측정(`ASSESSMENT`) run은 009 결과 화면이 곧바로 003 측정 결과 화면으로 넘기고, 003 화면에는 AI 자리가 없다. 서버 worker도 측정 결과(`measurement_results`, 체감 강도 입력 뒤 저장)가 서버에 올라올 때까지 그 요청을 집지 않으므로(T029) 결과 화면 진입 15초 안에 문장이 올 수 없다. 그래서 측정 run은 결과 화면 15초 기준을 쓰지 않는다. 앱은 측정 run에 `resultOpenedAt`·`shownOnResultAt`과 결과 화면 polling을 만들지 않고, 유효 측정의 문장은 011 상세(증분 조회)에서만 보인다. SC-001 분모에서도 빠진다(`resultOpenedAt`이 없으므로 R13 집계식 그대로). 기기에 저장된 측정 결과가 무효면 서버 응답을 기다리지 않고 `NOT_APPLICABLE`로 본다(spec Edge Cases). 검토한 다른 방법: 15초 기준점을 측정 결과 저장 시각으로 옮기는 안은 003 측정 결과 화면에 AI 자리를 새로 그려야 해서(003 화면 소유) 이번 범위에서 뺐다. 003에 자리를 두기로 하면 그때 기준점을 측정 결과 저장 시각으로 잡는다.

## R8. 멱등과 worker 복구

- **Decision**: `feedback_requests.runId` unique, `feedback_results.runId` PK. worker는 `SELECT ... FOR UPDATE SKIP LOCKED`로 한 행을 집고 `leaseUntil`(60초)을 건다. lease가 지난 `REQUESTING` 행은 진행 중 시도를 실패 1회로 세고 재시도 규칙을 적용한다. 시도 수는 최대 2이며 3번째 외부 호출은 없다. 같은 계정의 대기 행은 `createdAt` 순으로 처리한다(서버 반영 순서, spec Edge Cases). 같은 계정은 한 번에 한 행만 `REQUESTING`이 되도록 claim 트랜잭션에서 계정 advisory lock(`pg_try_advisory_xact_lock`)을 잡은 뒤 `REQUESTING` 여부를 다시 본다. 후보 조회의 `NOT EXISTS`만으로는 동시 claim을 막지 못한다.
- **Rationale**: FR-003·SC-006. 재전송·다른 기기 업로드로 같은 runId가 여러 번 와도 unique 제약에서 멈춘다. 다른 runId는 시작 시각이 같아도 각각 만든다.
- **Alternatives considered**: 애플리케이션 메모리 lock은 서버 재시작에서 깨진다.

## R9. 앱으로 결과 전달

- **Decision**: FCM을 쓰지 않는다. 결과 화면(009)에 AI 자리가 보이는 동안만 `GET /me/runs/{runId}/feedback`을 1초 간격으로 부른다(한도 15초라 결과 화면 하나에 최대 15회 남짓). 종료 조건은 최종 상태 수신, `resultOpenedAt + 15초` 경과, 화면 이탈 중 먼저 오는 것이다. 15초가 지나면 AI 자리를 접고 polling을 멈춘다. run이 아직 서버에 반영되지 않았으면 polling하지 않고 `SyncCoordinator` ack를 기다린다. "반영"은 그 run의 run 영역(start·tracking·report·judgement) outbox 행이 모두 ack된 상태다. 같은 run을 `entityId`로 쓰는 다른 종류 행(010 반응)이 남아 있어도 run은 `SYNCED`가 된다(2026-10-30, 반응 행이 run을 `PENDING`에 묶어 polling이 시작되지 않던 문제 수정). 그 밖의 시점에는 011 상세 진입, 앱 시작 증분 동기화(`GET /me/feedback?cursor`)로 Room을 채운다.
- **Rationale**: 피드백은 사용자에게 알리는 알림이 아니라 열려 있는 화면을 채우는 데이터다. 길어야 10초 남짓의 polling이 FCM token 관리·전달 지연보다 단순하다. 화면이 닫힌 뒤 도착한 문장은 011에서 열 때 받아도 FR-004를 만족한다.
- **늦게 온 결과 다시 받기(2026-10-30)**: 결과 화면 polling이 한도(15초)에 끝나면 그 뒤 생성된 결과는 증분 조회(`GET /me/feedback?cursor`)가 다음 동기화 때 받지만, 동기화가 다시 돌 때까지(실측에서는 앱 재시작까지) 011 상세에 대기 문구가 남았다. 그래서 (1) 011 상세를 열 때 그 run의 결과가 없거나 `PENDING`·`REQUESTING`이면 `GET /me/runs/{runId}/feedback`을 한 번 부르고, (2) 증분 조회 뒤 끝난 지 24시간 안의 동기화된 동의 run 중 결과가 없거나 진행 중인 최근 3개를 같은 방식으로 한 번씩 받는다. 같은 run은 30초 안에 다시 묻지 않는다(기기 메모리 기준). 측정 무효 run과 AI 동의 참조가 없는 run은 묻지 않는다. 증분 조회만으로 충분하지 않은 이유는 그사이 동기화가 돌지 않으면 받을 기회가 없기 때문이다.
- **Alternatives considered**: FCM data message는 token 등록(012 담당)과 Doze 지연이 끼고, 화면이 떠 있을 때의 15초 경험을 더 좋게 만들지 못한다. long polling은 Spring MVC thread를 오래 잡고 이득이 작다. SSE·WebSocket은 이 기능 하나에는 과하다.

## R10. GMS provider 확인 항목과 임시 기본값

| 항목 | 확인 결과(2026-10-28, S15P31E104-281) | 근거 | 설정·다음 할 일 |
| --- | --- | --- | --- |
| endpoint·인증 | **확인됨**. SSAFY GMS는 원 공급자 API 앞에 경로를 붙인 프록시다. OpenAI 모델은 `https://gms.ssafy.io/gmsapi/api.openai.com/v1` 아래 Chat Completions(`/chat/completions`)·Responses(`/responses`)를 그대로 받는다. 인증은 `Authorization: Bearer <GMS 키>`이며 키는 외부에 노출하지 않는다. | GMS 공식 가이드 `https://gms.ssafy.io/api/v1/guides`, `https://gms.ssafy.io/api/v1/guides/gpt-4o-mini`. 2026-10-28 실제 호출로도 확인했다(아래 동작 확인). | **2026-10-30 변경**: `feedback.gms.base-url`은 전체 POST endpoint이고 기본값은 `https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses`다. 전에는 기본값이 `.../v1`에서 끝나 adapter가 경로 없이 POST해 호출이 실패했다. 키는 `LEARNRUN_FEEDBACK_GMS_API_KEY` 환경 변수로만 받는다. |
| 요청 형식 | **확인됨, 2026-10-30 Responses API로 변경**. 팀이 실제로 쓰는 호출은 `POST .../v1/responses`에 `{"model":"gpt-6-luna","input":"..."}`다. OpenAI Responses API와 같은 파라미터를 받는다. | 같은 가이드, 팀 사용 예(2026-10-30) | adapter는 Responses 형식으로 보낸다: `model`, `instructions`(지시문 = `RenderedPrompt.system`), `input`(입력 요약 = `RenderedPrompt.user`), `max_output_tokens` 1000(추론 모델은 추론 토큰도 여기에 넣는다). 응답은 `output[]` 중 `type=message`의 `content[]`에서 `type=output_text`인 `text`를 순서대로 이어 붙여 `ProviderOutputParser`에 넘긴다. `temperature`는 추론 모델이 받지 않을 수 있어 보내지 않는다. 계약(port)은 바꾸지 않는다. |
| 모델 | **목록 확인, 팀 사용 모델 `gpt-6-luna`(2026-10-30)**. 가이드 목록은 수시로 바뀐다. 큰 모델·pro 모델은 크레딧 소모가 크고 응답이 길다는 경고가 있다. | 같은 가이드, 팀 사용 예 | 코드 기본값은 비워 두고 서버 환경 변수 `LEARNRUN_FEEDBACK_GMS_MODEL=gpt-6-luna`로 정한다(`infra/dev-server/server.env.example` 주석). 한국어 품질·p95 지연(15초 안, SC-001)은 켠 뒤 지표로 본다. |
| JSON 응답 모드 | **미확인**. GMS 문서에 Responses API의 `text.format`(json_object·json_schema) 언급은 없다. | 같은 가이드(언급 없음) | 확인 전까지 지시문으로 JSON을 요청하고 파싱 실패는 `FORMAT`으로 탈락시킨다(R5). `text.format`은 지원하지 않는 모델이 400을 돌려주면 피드백 전체가 `FAILED`가 되므로 보내지 않는다. 실제 호출로 확인하면 adapter에서만 켠다. |
| rate limit·quota·비용 | **일부 확인**. 분당 요청·토큰 한도는 공개되지 않았다. 키마다 크레딧과 만료 시각이 있고 `GET https://gms.ssafy.io/gmsapi/key-info`로 총량·사용량·잔량·만료 시각(KST)을 볼 수 있다. 팀 키는 총 1,372,000 크레딧, 만료 2026-12-11 23:00 KST다(2026-10-28 조회). 크레딧 단위와 집계 시점은 공개되지 않았다. 23토큰 호출 뒤에도 사용량이 0으로 보여, 소량은 반올림되거나 늦게 집계되는 것으로 보인다. | 같은 가이드(Quickstart) | 공식 한도가 없어 "공식 한도의 70%"를 계산할 수 없다. 지금 초안 값(worker 동시 실행 2, 초당 1회, 일일 상한 없음)을 유지하고, 운영 전에 키의 크레딧 양·만료일과 한도를 SSAFY 운영 측에 확인한다. 키 만료(2026-12-11)는 운영 위험이라 출시 일정과 비교하고, 만료 전 키 갱신 절차를 운영 문서에 남긴다. |
| 입력 보관·학습 사용·국외 처리 | **미확인**. 가이드 어디에도 보관 기간·로그·학습 사용·국외 이전 문구가 없다. endpoint 경로(`/gmsapi/api.openai.com/...`)로 보아 요청은 원 공급자(미국 OpenAI 등)로 넘어가 국외에서 처리될 것으로 추정된다. | 가이드(언급 없음), endpoint 구조로 추정 | SSAFY 운영 측 확인이 필요하다(001 research 9와 같은 항목). 확인 전에는 운영 환경에서 외부 호출을 켜지 않는다. 국외 처리가 맞으면 001 동의 문구의 수신자·국외 이전 고지를 바꾸고 R4 파일 버전도 올린다(S15P31E104-279와 함께 본다). |
| 한국어 품질·응답 시간 | **미확인**. | - | 모델 후보로 실제 호출을 해 봐야 한다. p95가 15초를 넘으면 SC-001을 못 맞추므로 모델 교체나 출력 길이 축소를 검토한다. |

- **동작 확인(2026-10-28)**: 팀 GMS 키로 최소 호출을 했다. `key-info`는 HTTP 200(0.1초)이었다. gpt-4o-mini Chat Completions 1회(개인정보 없는 고정 문장 "'확인'이라는 한 단어로만 답해 주세요.", `max_tokens` 10, temperature 0)는 HTTP 200, 1.78초, 실제 모델 `gpt-4o-mini-2024-07-18`, 토큰 입력 21·출력 2로 "확인"이라고 답했다. endpoint·Bearer 인증·OpenAI 형식 요청이 그대로 동작한다. JSON 응답 모드·한국어 해요체 품질·응답 시간 분포는 이 호출로 확인하지 않았다. 키 값은 저장소·문서·로그에 남기지 않는다.
- **운영 활성화 조건**: 위 표의 미확인 항목 중 보관·학습 사용·국외 처리(법무·운영 확인)와 JSON 응답 모드·모델 품질(실제 호출 확인)이 끝나기 전에는 `feedback.provider=fake`를 유지한다. `LEARNRUN_FEEDBACK_PROVIDER=gms`와 `LEARNRUN_FEEDBACK_GMS_MODEL`·`LEARNRUN_FEEDBACK_GMS_API_KEY`가 모두 있어야 `FeedbackProviderConfig`가 GMS adapter를 고르고, 하나라도 비면 기동 경고 뒤 fake를 쓴다(`FeedbackProviderConfigTest`). provider와 별개로, 입력 항목 파일이 현재 `AI_FEEDBACK` 동의 문구와 맞지 않으면 기동 가드와 worker가 피드백 생성을 멈춘다(R4). 개발 서버에서 켜는 일은 사람이 서버 `server.env`에 값을 넣어 한다(레포에 키를 두지 않는다).
- **공개 자료로 확인하지 못한 항목**: rate limit, 크레딧 양, 보관·학습 사용·국외 처리는 공개 문서가 없다. 다른 SSAFY 팀 저장소의 "하루 200회" 같은 값은 그 팀이 정한 자체 상한이지 GMS 한도가 아니다.
- **Rationale**: 001 research 7·9가 GMS 세부 값을 010으로 넘겼다. 임의 모델·quota를 추정하지 않고 adapter 설정으로 격리한다.
- **Alternatives considered**: 공급자 비교(spec Assumptions)는 GMS가 사용자 확정 선택이므로 port 뒤 교체 가능성만 남긴다.

## R11. 운영자 기능과 인증

- **Decision**: `/api/v1/admin/feedback/**`에 일시 중지·재개, 표본 추출, 표본 판정, 감춤을 둔다. 운영자 인증은 016 운영자 인증(016 research R2)을 그대로 쓴다. 어드민 웹 서버가 `tailscale serve`가 붙인 `Tailscale-User-Login`을 공유 비밀값(`X-Admin-Web-Secret` = `learnrun.operator.web-secret`)과 함께 `POST /api/v1/admin/auth/tailnet`으로 넘기면, 서버가 login(소문자)이 `learnrun.operator.logins` 허용 목록에 있을 때만 운영자 JWT(`token_use=operator`, 8시간)를 발급한다. 이 토큰을 받은 요청에만 `ROLE_OPERATOR`가 붙는다. `/api/v1/admin/**` 전체는 016 `AdminSecurityConfig`(`@Order(1)`)가 잡으므로 010은 인증 설정을 따로 두지 않는다. 앱 가입 계정이나 앱 access token은 운영자 인증으로 인정하지 않고, 토큰이 없거나 앱 토큰이면 401 `OPERATOR_UNAUTHENTICATED`다(권한 부족도 403이 아니라 401로 돌려준다). 운영 API는 공개 nginx에서 404라 tailnet 안의 어드민 웹 서버만 부를 수 있다. 지금 어드민 웹에는 010 화면이 없다. 일시 중지 중 새 요청은 `PAUSED`로 끝나고, 재개해도 `PAUSED` 행을 다시 만들지 않는다.
- **Rationale**: FR-017·FR-022·FR-024. 별도 운영 콘솔 없이 API로 시작한다. 재개 뒤 밀린 요청을 한꺼번에 보내면 quota를 넘기고, 생성돼도 결과 화면에는 보이지 않아 이득이 작다.
- **Alternatives considered**: 정적 API key는 사람별 이력이 남지 않는다. 010 전용 인증 체인은 016과 경로·우선순위가 겹치므로 제거하고 공통 인증을 사용한다. 판정·감춤 이력은 사용자 식별자 없이 표본 항목 ID·수행자 해시·시각·판정·감춤 요청 여부를 추가 전용 표에 남긴다. 수행자 해시는 tailnet login(소문자)의 SHA-256 hex로, 016 `operator_sessions.subject_hash`와 같은 값(`AuthenticatedOperator.subjectHash()`)이다. 2026-10-28 이전 Google subject 해시로 남은 개발 DB 이력은 이 값과 이어지지 않는다.

표본은 `reviewItemId`(무작위 UUID)로만 노출한다. runId·userId와의 대응은 서버 내부 표에만 있고 표본 응답에 넣지 않는다(FR-022). 감춤은 `feedback_results.status=HIDDEN`, `hiddenAt` 기록이며 앱은 다음 조회에서 자리를 비우고 RP-02만 보여 준다.

표본 추출과 보관 정리는 요청 잠금에 `SKIP LOCKED`를 적용한다. 추출은 잠긴 요청을 제외하므로 요청한 크기보다 적을 수 있다. 보관 정리는 요청 ID 순으로 최대 200건씩 별도 트랜잭션에서 커밋하고, 잠긴 요청은 다음 매시 실행에서 재시도한다. 200건은 운영 초안이며 부하 검증 뒤 조정한다. 부분 실패 시 이미 커밋한 정리는 유지하고 실패를 호출자에 전달한다.

## R12. 보관 기간

- **Decision**: `FeedbackPurgeService`가 `feedback_requests`의 `inputSummary`, `rawResponse`, 검사 상세, 표본 대응표(`feedback_review_links`와 그 항목의 `inputSummary`)를 지운다. 대상은 민감 컬럼이 하나라도 남아 있는 행 중 (1) `createdAt`이 90일(spec 초안 값) 지난 행, (2) 요청의 `consentId`가 가리키는 `AI_FEEDBACK` 동의 행이 철회된(`withdrawnAt` 있음) 행이다(spec Clarifications 2026-10-22, 철회 후 24시간 안). 계정 단위가 아니라 그 동의 행에 묶인 요청만 지우므로, 철회 뒤 재동의하고 새 동의 행으로 만든 요청은 지우지 않는다. 실행은 001 `ConsentWithdrawn` 이벤트(001 T071·T122, 커밋 뒤)를 받아 바로 정리하고, 이벤트를 놓친 경우를 위해 `FeedbackRetentionJob`이 매시 같은 조건으로 다시 훑는다. 정리할 때 `purgedAt`·`purgeReason`은 처음 정리한 값을 유지한다(이미 `RETENTION`으로 정리된 행은 그대로 둔다). 철회 순간 외부 호출 중이던 요청은 worker가 응답을 저장하기 직전 `ConsentGate`를 다시 확인해 철회됐으면 `rawResponse`·`validation`·문장을 저장하지 않고 `NO_CONSENT`로 끝낸다. 정리가 밀리는지 보려고 미정리 철회 요청 수와 가장 오래된 철회 시각을 운영 지표로 둔다. 행 자체는 상태·버전·지연 통계용으로 남긴다. `feedback_results`의 문장은 run과 같은 수명이며 탈퇴(001 FR-004) 때 함께 지운다. 재동의해도 지운 값은 되살리지 않는다.
- **Rationale**: FR-023·SC-008. 운영 점검용 입력 요약은 동의를 근거로 모은 건강 정보라 철회하면 지운다. 이벤트로 바로 지우고 매시 재확인하므로 이벤트를 놓쳐도 철회 뒤 1시간 남짓에 지워져 24시간 기준을 넉넉히 지킨다. 계정 단위로 지우면 재동의 뒤 새 요청까지 지우게 되어 동의 행 단위로 잡았다. 사용자에게 보인 문장은 기록의 일부다.
- **Alternatives considered**: 행 전체 삭제는 SC-001·SC-004 장기 추이를 잃는다.

## R13. "도움이 됐어요" 측정(SC-007)

- **Decision**: 009 AI 자리에 "도움이 됐어요" 버튼 하나를 둔다. 앱은 동의 상태 run의 AI 자리가 결과 화면에 처음 들어온 시각(`resultOpenedAt`), 문장이 결과 화면에 처음 보인 시각(`shownOnResultAt`), 버튼을 누른 시각(`helpfulAt`)을 `feedback_reactions`에 저장하고 outbox로 `PUT /me/runs/{runId}/feedback/reaction`에 올린다. 한 번 누르면 되돌리지 않는다(초안). SC-007은 `helpfulAt != null` 수 ÷ `shownOnResultAt != null` 수다. 011 상세에서만 본 문장은 분모에 넣지 않는다. SC-001은 `resultOpenedAt != null`인 run 중 `shownOnResultAt - resultOpenedAt ≤ 15초`인 비율이다. 15초 전에 화면을 나가 문장을 못 본 run도 분모에 넣는다(보수적 집계, 초안).
- **Rationale**: SC-007은 "결과 화면에서 문장을 본 사용자 중" 비율이라 노출 기록이 분모로 필요하다. SC-001은 결과 화면 진입 시각이 있어야 체감 시간을 잴 수 있다. offline에서도 잃지 않도록 001 outbox를 탄다. 서버에 요청 행이 아직 없으면 409 `FEEDBACK_NOT_READY`로 거절하고, 앱은 그 반응 행만 따로 늦춰 다시 보낸다(행 단위 대기). 이 대기는 계정의 다른 outbox 전송을 막지 않는다. 8번 넘게 거절되면 그 반응은 버린다(2026-10-30). 측정 run은 결과 화면에 AI 자리가 없어 반응을 만들지 않는다(R7). 무효 측정 run에 이미 쌓인 반응 행은 보내지 않고 지운다(서버가 요청 행을 지우므로 영원히 409다).
- **Alternatives considered**: 좋아요·싫어요 두 버튼은 spec에 없는 UI다. 외부 analytics SDK는 건강 관련 문맥을 제3자에게 보내게 되어 제외했다.

## R14. 초안 값 정리

| 값 | 초안 | 위치 |
| --- | --- | --- |
| 결과 화면 표시 한도 | 15초(결과 화면 진입부터) | 앱 설정 `FeedbackConfig.displayDeadline`. 서버 `feedback.display-deadline`은 보조 지표 `displayOnResult` 계산에만 쓴다 |
| 시도별 hard timeout | 20초 | `feedback.gms.timeout` |
| 재시도 | 1회 | `feedback.max-attempts=2` |
| 문장 수·길이 | 1~2개, 각 60자 | validator 설정 |
| 한글 비율 | 0.6 | validator 설정 |
| 보관 기간 | 90일, 동의 철회 시 24시간 안 | retention 설정(매시 실행) |
| 표본 크기·부적합 상한 | 50건, 5% | 운영 절차 |
| 도움 비율 목표 | 60% | 지표 |
| worker lease | 60초 | worker 설정 |

모든 값은 설정으로 빼고 바꾸면 `validatorVersion` 또는 설정 이력으로 남긴다.
