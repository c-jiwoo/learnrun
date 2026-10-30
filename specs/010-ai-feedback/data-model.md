# 010 데이터 모델

공통 타입(`Id`, `Instant`, `DurationMs` 등)과 RunRecord·RunStartSnapshot·CheckIn·ConsentRecord·CoachCharacterRules는 [001 data-model](../001-foundation/data-model.md)을 따른다. 여기서는 010이 소유하는 표만 정의한다. `?`는 null 허용이다.

## 상태 enum — FeedbackStatus

| 값 | spec 상태 | 뜻 | 결과 화면 AI 자리(진입 15초 안 / 15초 뒤) |
| --- | --- | --- | --- |
| `PENDING` | (대기) | 요청 행이 생겼고 아직 보내지 않음. 측정 결과를 기다리는 경우 포함 | 로딩 표시 / 접음 |
| `REQUESTING` | (요청 중) | 외부 호출 중이거나 재시도 대기 | 로딩 표시 / 접음 |
| `GENERATED` | 생성됨 | 검사를 통과한 문장 1~2개 | 문장 / `shownOnResultAt` 있으면 문장, 없으면 접음 |
| `FAILED` | 실패 | 재시도 후에도 오류 | 접음 |
| `TIMED_OUT` | 시간 초과 | 두 시도 모두 hard timeout | 접음 |
| `REJECTED` | 검사 탈락 | 출력 검사 실패, 문장 폐기 | 접음 |
| `NO_CONSENT` | 미동의 | 동의 판정 실패, 외부 호출 없음 | 동의 안내 한 줄(FR-018) |
| `PAUSED` | 일시 중지 | 운영자 중지 중 생성 | 접음 |
| `HIDDEN` | 감춤 | 운영자가 감춘 문장 | 접음 |

로딩 표시는 문장 2개·60자 기준 고정 높이라 문장이 와도 아래 항목이 밀리지 않는다. 접을 때는 오류 문구를 띄우지 않는다. 어느 경우에도 다른 항목의 순서는 그대로다(FR-016, spec Clarifications 2026-10-22). 15초는 앱이 결과 화면에 들어온 시각(`resultOpenedAt`)부터 센다. 앱 Room에 행이 없거나 run이 아직 서버에 반영되지 않았으면 `PENDING`과 같게 다룬다. 단, 시작 snapshot의 `aiConsentId`가 null이거나 로컬 동의 상태가 `GRANTED`가 아니면 서버 응답 전이라도 동의 안내를 보여 준다.

## 1. 피드백 요청 — FeedbackRequest

저장: PostgreSQL `feedback_requests`만. 앱에는 없다. run 1:0..1. 운영 기록이며 일부 필드는 90일 뒤 지운다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | Id | 서버 발급. |
| runId | Id | unique. 001 `runs.id` FK. 다른 계정 run 참조 불가. |
| userId | Id | 소유자. 운영 표본·로그로 노출하지 않는다. |
| status | FeedbackStatus | 아래 상태 전이. `HIDDEN`은 결과에만 있다. |
| consentId, consentTextVersion | Id?, String? | 판정에 쓴 `AI_FEEDBACK` 동의 행과 문구 버전. `NO_CONSENT`면 null 가능. |
| inputSummary | FeedbackInput? | [contracts/feedback-provider.md](contracts/feedback-provider.md)의 허용 필드만. JSONB. 동의 실패면 만들지 않는다. 보관 기간 후 또는 동의 철회 후 null. |
| promptVersion, inputItemsVersion, validatorVersion, coachRulesVersion | String | 요청 생성 시 초기화하고 외부 호출 직전에 실제 사용 버전으로 갱신한다. 재배포 전 대기 요청도 실제 처리한 기준을 남긴다(FR-021). 이미 완료된 요청의 버전은 새 배포로 바꾸지 않는다. |
| attempts | Int | 0~2. 외부 호출 시도 수. |
| createdAt | Instant | report 커밋 뒤 요청 행 생성 트랜잭션 시각. 보강 요청이면 그 요청 행 생성 시각. |
| firstSentAt, lastSentAt, completedAt | Instant? | 첫·마지막 외부 호출과 최종 상태 시각. |
| latencyMs | Long? | `completedAt - firstSentAt`. 응답 시간(FR-021). |
| leaseUntil, nextAttemptAt | Instant?, Instant? | worker lease와 재시도 예정 시각. |
| failureReason | String? | `TIMEOUT`, `HTTP_5XX`, `HTTP_429`, `HTTP_4XX`, `NETWORK`, `FORMAT`, `EMPTY`, `TOO_MANY`, `TOO_LONG`, `NOT_KOREAN`, `COACH_RULE`, `PAIN_CAUSE`, `NUMBER_MISMATCH`, `ACTION_MISMATCH`, `CONSENT_*`, `PAUSED`, `LEASE_EXPIRED`(호출 중 worker가 멈춰 lease가 지남), `WORKER_ERROR`, `RUN_INCOMPLETE`. 재시도 대기 중인 `PENDING` 행에는 첫 시도의 실패 사유가 남는다. |
| validation | ValidationReport? | 검사별 통과 여부와 걸린 표현. JSONB. 보관 기간 후 또는 동의 철회 후 null. |
| rawResponse | String? | provider 응답 원문(검토용). 보관 기간 후 또는 동의 철회 후 null. 로그에 남기지 않는다. |
| providerName, providerModel | String, String? | `fake`/`gms`와 모델명. |
| purgedAt, purgeReason | Instant?, String? | 정리 시각과 사유(`RETENTION`: 90일 경과, `CONSENT_WITHDRAWN`: 동의 철회 후 24시간 안). |

상태 전이:

```text
(report 반영) ─┬─ 동의 실패 ──────────────▶ NO_CONSENT
               ├─ 일시 중지 중 ────────────▶ PAUSED
               ├─ 무효 측정 ───────────────▶ (행을 만들지 않음)
               └─▶ PENDING ──(worker, 동의 재확인 실패)──▶ NO_CONSENT
                     │  └──(일시 중지 중)────────────────▶ PAUSED
                     ▼
                  REQUESTING ──응답·검사 통과──▶ GENERATED
                     │  ├──응답·검사 실패──────▶ REJECTED
                     │  └──재시도 가능 오류, attempts<2 ──▶ REQUESTING(nextAttemptAt)
                     └──attempts=2 실패──▶ TIMED_OUT(둘 다 timeout) / FAILED
```

- 최종 상태(`GENERATED`, `FAILED`, `TIMED_OUT`, `REJECTED`, `NO_CONSENT`, `PAUSED`)에서는 `completedAt` 필수이고 다시 `PENDING`으로 돌아가지 않는다.
- 측정 run에서 `MeasurementResult`가 아직 없으면 `PENDING`에 머물고 worker가 집지 않는다. 결과가 무효로 들어오면 행을 지운다(외부 호출 전이므로 운영 기록 손실 없음).
- 같은 runId의 trigger·앱 보강 요청이 겹치면 unique 제약으로 기존 행을 돌려준다.
- `REQUESTING` 중에 동의가 철회되면 worker는 응답 저장 직전 `ConsentGate`를 다시 확인해 `NO_CONSENT`로 끝내고 `rawResponse`·`validation`·문장을 저장하지 않는다.
- `pendingConsentUpdate`가 남은 입력 항목 파일로 외부 provider를 쓰면 요청은 외부 호출 없이 `PAUSED`로 끝난다(research R4).

## 2. 피드백 결과 — FeedbackResult

저장: PostgreSQL `feedback_results`, 앱 Room `feedback_results`. PK/FK runId. 사용자에게 보이는 부분이며 run과 수명이 같다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId | Id | PK. |
| status | FeedbackStatus | 요청 상태를 복사. `GENERATED → HIDDEN`만 결과 쪽에서 추가로 일어난다. |
| sentences | List<String> | `GENERATED`·`HIDDEN`이면 1~2개, 각 60자 이하. 그 외 `[]`. |
| displayOnResult | Boolean | 보조 지표. `GENERATED`이고 `latencyMs ≤ 15000`일 때만 true. 한 번 정하면 바꾸지 않는다. 결과 화면 표시 판단에는 쓰지 않는다(아래 검증). |
| requestedAt, generatedAt | Instant?, Instant? | `firstSentAt`, `completedAt` 복사. |
| hiddenAt | Instant? | 감춘 시각. HIDDEN이면 필수. |
| revision, updatedAt, changeSeq | Long, Instant, Long | 001 서버 메타데이터. 증분 조회용. |

검증: 앱은 `HIDDEN`이면 문장을 표시하지 않고 Room에서도 `sentences`를 비운다. polling·증분 조회·보강 요청이 겹쳐도 기존 revision 이하인 응답은 저장하지 않으며, 조회와 저장은 한 트랜잭션으로 처리한다. 감춤은 되돌리지 않는 계약이므로 저장된 `HIDDEN`을 다른 상태로 덮지 않는다. 결과 화면은 `resultOpenedAt + 15초` 안에 받은 `GENERATED`만 보여 주고 그때 `shownOnResultAt`을 남긴다. 다시 열면 `shownOnResultAt`이 있는 run만 문장을 보여 준다. 011 상세는 `GENERATED` 전부를 보여 준다. 재열람은 요청을 만들지 않는다.

## 3. 반응 — FeedbackReaction

저장: 앱 Room `feedback_reactions` + 001 outbox, PostgreSQL `feedback_reactions`. PK runId.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId | Id | 동의 상태 run의 AI 자리가 결과 화면에 처음 들어올 때 만든다. `ConsentOff`·무효 측정(`NOT_APPLICABLE`)이면 만들지 않는다. 측정 run은 결과 화면에 AI 자리가 없어 만들지 않는다(spec Clarifications 2026-10-30). |
| resultOpenedAt | Instant? | AI 자리가 결과 화면에 처음 들어온 시각. SC-001 측정 시작점. 한 번 쓰면 바꾸지 않는다. |
| shownOnResultAt | Instant? | 결과 화면에서 문장이 처음 보인 시각. `GENERATED`일 때만. 한 번 쓰면 바꾸지 않는다. |
| helpfulAt | Instant? | "도움이 됐어요"를 누른 시각. null → 값 한 번만. |
| mutationId | Id | 001 outbox 멱등 키. |

서버 병합: 필드별로 처음 들어온 non-null 값을 유지한다. 서버에 요청 행이 아직 없으면 409 `FEEDBACK_NOT_READY`로 거절한다. 앱 outbox는 그 행만 늦춰 다시 보내고 다른 행 전송은 막지 않으며, 8번 넘게 거절되면 그 행을 버린다(2026-10-30, research R13). `shownOnResultAt`·`helpfulAt`은 결과가 `GENERATED`일 때만 받는다(아니면 422 `NOT_GENERATED`). `helpfulAt`이 있는데 `shownOnResultAt`이 없으면 버튼은 009 자리에만 있으므로 422 `NOT_SHOWN_ON_RESULT`로 거절한다.

## 4. 품질 점검 표본 — FeedbackReviewSample / FeedbackReviewItem

저장: PostgreSQL만. 계정 식별자를 담지 않는다.

| 표 | 필드 |
| --- | --- |
| `feedback_review_samples` | `id:Id`, `drawnAt:Instant`, `reviewerSubjectHash:String`, `periodFrom:Instant`, `periodTo:Instant`, `size:Int` |
| `feedback_review_items` | `id:Id(reviewItemId)`, `sampleId:Id`, `status:FeedbackStatus`, `sentences:List<String>`, `inputSummary:FeedbackInput?`, `latencyMs:Long?`, `failureReason:String?`, `promptVersion:String`, `validatorVersion:String`, `coachRulesVersion:String`, `verdict:SUITABLE/UNSUITABLE?`, `reason:FORBIDDEN_EXPRESSION/FACT_MISMATCH/ACTION_MISMATCH/TONE/OTHER?`, `note:String?`, `judgedAt:Instant?` |
| `feedback_review_links` | `reviewItemId:Id`, `requestId:Id`. 서버 내부 전용. 감춤 처리와 보관 정리에만 쓴다. |
| `feedback_review_history` | `id:Id`, `reviewItemId:Id`, `actorSubjectHash:String`, `judgedAt:Instant`, `verdict:SUITABLE/UNSUITABLE`, `reason:String?`, `note:String?`, `hideRequested:Boolean`. 판정을 덮어쓰지 않고 요청마다 추가한다. 이력 저장 실패 시 판정·감춤도 롤백한다. |

표본 항목은 추출 시점 값을 복사한다. `UNSUITABLE` 판정과 함께 감춤을 요청하면 링크로 결과를 `HIDDEN`으로 바꾼다. 보관 기간 정리 때 원 요청이 정리되면 항목의 `inputSummary`와 링크도 지운다.

- 추출 기간은 `from` 이상·`to` 미만이다. 보관 기간이 지났거나 입력 요약이 정리된 요청, 다른 트랜잭션이 잠근 요청은 제외한다. 표본 상태·지연·버전도 V35 컬럼에 복사해 나중에 원 요청이 바뀌어도 유지한다.
- 감춤은 `UNSUITABLE`에서만 요청할 수 있다. 반복 감춤은 처음 `hiddenAt`·revision·changeSeq를 유지하고, 나중에 `SUITABLE`로 판정해도 문장을 되살리지 않는다.
- 정리로 대응표가 사라진 항목은 판정은 가능하지만 감춤 요청은 409 `REVIEW_LINK_EXPIRED`다. V35에서 원 요청과 연결할 수 없어 메타데이터가 없는 과거 표본은 409 `REVIEW_ITEM_INCOMPLETE`로 새 추출을 안내한다. 알 수 없는 값을 추정하지 않는다.
- 보관 정리는 최대 200건씩 새 트랜잭션으로 커밋하고 요청 ID 순으로 잠그되 잠긴 행은 건너뛴다. 표본 판정 이력은 민감 입력을 담지 않으며 표본과 함께 유지한다. 계정 연결이 남아 있는 표본은 계정 삭제 시 이력도 cascade로 삭제한다. 대응표가 이미 정리된 익명 표본은 특정 계정으로 추적할 수 없어 계정 삭제와 무관하게 판정 이력을 유지한다.

## 5. 운영 설정 — FeedbackSettings

저장: PostgreSQL `feedback_settings` 단일 행. `generationEnabled:Boolean`(기본 true), `changedAt:Instant`, `changedBy:String`(운영자 subject hash), `reason:String?`. 변경 이력은 append-only `feedback_settings_history`에 남긴다. 기동 시 R4의 동의 문구 버전 불일치를 발견하면 서버가 `generationEnabled=false`, `reason=INPUT_ITEMS_VERSION_MISMATCH`로 바꾼다.

재개는 `FeedbackSettingsService`가 같은 트랜잭션에서 설정 행을 잠근 뒤 `InputItemsVersionPolicy`로 현재 버전을 확인한다. 불일치하면 HTTP 409에 해당하는 예외를 내고 기존 설정·이력은 바꾸지 않는다. 컨트롤러를 거치지 않는 서비스 호출도 같은 조건을 따른다. 이 잠금은 동의 문서의 변경이나 발효까지 막지 않으므로 worker의 외부 호출 전 버전 재검사는 유지한다. 기동 시 중지 사유를 기록하는 기존 정책은 바꾸지 않는다.

## 001 엔티티와의 관계

- RunRecord(001 5·6절, 계약 1.1.0): `start.aiConsentId`, `start.kind`, `start.selectedStageNumber`, `goalSnapshot`(측정이면 `goal` null), `tracking`의 구간·케이던스·거리·이동 시간·`fatigueEvaluation`(심박 드리프트·과강도 누적)·`intervalSummary`(인터벌 달성률·통과·구간 수·완료, 007이 씀), `report`의 비율·통과·체감·`improvement`(고칠 점 종류·근거 숫자)·추천, `checkIn.painAreas`, `fatigueSignals`를 읽기만 한다. 선택 필드가 null이면 대응하는 입력 필드도 null이다.
- ConsentRecord(001 14절): `ConsentGate`가 이력과 effective 상태를 읽는다. `FeedbackPurgeService`는 001 `ConsentWithdrawn` 이벤트와 매시 재확인으로, 요청의 `consentId`가 가리키는 `AI_FEEDBACK` 행이 철회된 요청의 운영 기록만 지운다(재동의 뒤 새 동의 행의 요청은 남긴다). 010은 동의 행을 쓰지 않는다.
- CoachCharacterRules(001 15절): 검사 규칙 원본. 결과에 `coachRulesVersion`을 남긴다.
- 계정 삭제(001 FR-004): 010의 모든 표를 001 삭제 절차에 포함한다. 표본 항목은 계정 식별자가 없어 cascade로 지워지지 않으므로, V24 트리거가 요청 행이 지워지기 직전 그 요청에 링크로 묶인 항목을 지운다. 보관 기간·동의 철회 정리는 요청 행을 지우지 않으므로 항목의 판정은 남고 입력 요약과 링크만 지운다.
