# 010 Android 계약 1.0.0

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 `FeedbackRepository`(`observe(runId)`, `request(runId)`)를 구체화한다. 009 결과 화면과 011 기록 상세가 이 계약을 쓴다. 표현 규칙(`Flow`, `DomainResult`, 오류 분류)은 001을 따른다.

## FeedbackRepository (core/domain)

| signature | 설명 |
| --- | --- |
| `observe(runId: Id): Flow<FeedbackView>` | Room `feedback_results`와 로컬 동의·run 동기화 상태를 합쳐 내보낸다. 행이 없으면 `FeedbackView.Waiting`. |
| `request(runId: Id): DomainResult<Unit>` | 001 계약의 이름을 유지한다. run report가 서버에 반영됐는데 상태를 받지 못했을 때만 `POST /me/runs/{runId}/feedback`(멱등)을 부른다. 화면 재열람에서 부르지 않는다. |
| `startResultPolling(runId: Id, until: Instant, scope): Job` | 009 결과 화면이 보이는 동안만 1초 polling. `until`은 `resultOpenedAt + 15초`이고 종료 조건은 [research.md](../research.md) R9. 결과는 Room에 쓰고 화면은 `observe`로 받는다. 화면을 나가면 돌려받은 `Job`을 취소한다. |
| `opensOnResultScreen(runId: Id): Boolean` | 009 결과 화면에 AI 자리가 있는 run인지. 측정(`ASSESSMENT`) run은 003 측정 결과 화면이 결과를 보여 주고 AI 자리가 없으므로 `false`다. `false`면 `markResultOpened`·polling을 만들지 않는다(spec Clarifications 2026-10-30, research R7). |
| `markResultOpened(runId: Id, at: Instant): Instant` | 동의 상태 run의 AI 자리가 결과 화면에 들어왔을 때 부른다. 처음 한 번만 저장하고 저장된(처음) 시각을 돌려준다. 이 시각이 SC-001과 결과 화면 15초 표시 한도의 시작점이다. `ConsentOff`·`NOT_APPLICABLE`이거나 `opensOnResultScreen`이 `false`면 부르지 않는다. outbox에 반응 mutation 추가. |
| `markShownOnResult(runId: Id, at: Instant)` | 결과 화면에서 문장이 처음 보였을 때 한 번. outbox에 반응 mutation 추가. |
| `markHelpful(runId: Id, at: Instant): DomainResult<Unit>` | "도움이 됐어요". 이미 눌렀으면 아무것도 하지 않는다. 2026-11-17 버튼을 없애 화면에서 부르지 않는다. 메서드는 남긴다. |
| `refreshPending(runId: Id)` | 011 상세를 열 때 부른다. 동기화된 동의 run인데 결과가 없거나 `PENDING`·`REQUESTING`이면 `GET /me/runs/{runId}/feedback`을 한 번 불러 Room에 쓴다. 같은 run은 30초 안에 다시 부르지 않는다(research R9, 2026-10-30). |
| `syncChanges(): DomainResult<Unit>` | `GET /me/feedback?cursor` 증분 조회. 001 `SyncCoordinator`가 run 동기화 뒤에 부른다. 증분 조회 뒤 끝난 지 24시간 안의 동기화된 동의 run 중 결과가 없거나 진행 중인 최근 3개를 `refreshPending`과 같은 규칙으로 한 번씩 받는다. 기기에 run 행이 없어 저장하지 못한 결과가 있으면 그 페이지 cursor를 올리지 않고, 다음 조회가 그 페이지부터 다시 받는다(001 run 변경분 pull과 같은 방식). |

반응이 처음 바뀔 때만 Room 반응과 outbox 본문을 같은 트랜잭션에 쓴다. 같은 동작을 반복해도 새 mutation을 만들지 않는다. 전송은 001 `RegisteredMutation`에 `SyncOrderAnchor.Kind(OutboxKind.RUN)`으로 등록해 run batch 뒤에 실행한다. `409 FEEDBACK_NOT_READY`는 사용자 충돌이 아닌 준비 지연이라 001 `RegisteredMutation.deferredErrorCodes`로 등록한다. 001 outbox는 그 행만 `PENDING`으로 두고 행의 `nextAttemptAt`(backoff)까지 건너뛰며, 계정 전체 backoff(RETRY)로 다른 행 전송을 막지 않는다. `maxDeferredAttempts`(8회)를 넘으면 그 행을 지운다(2026-10-30). 무효 측정 run의 반응 행은 `isObsolete`로 보내지 않고 지운다. 같은 mutationId·본문으로 다시 보낸다. 이전 ack는 아직 전송하지 않은 로컬 노출·도움 시각을 null로 지우지 않는다.

반응의 `isReady`는 run 전체 업로드 완료(run 영역 outbox 행이 모두 ack돼 run이 `SYNCED`)와 짧은 기록 전송 보류 해제를 확인한다. 반응 행은 `entityId`가 runId지만 run 영역 행이 아니므로 run의 `SYNCED` 판정을 막지 않는다(001 data-model 16절). 준비 전에는 시도 횟수를 올리지 않고 PENDING으로 둔다. 사용자가 짧은 기록을 명시적으로 버리면, 001 사용자 폐기 예외 안에서 한 번도 보내지 않은 해당 반응(`PENDING`, `attempts=0`)도 run과 같은 트랜잭션에 지운다. 다른 종류·다른 run·전송을 시도한 반응은 이 정리로 지우지 않는다.

(2026-11-17 폐기: "도움이 됐어요" 버튼을 결과 화면과 기록 상세에서 없앴다. 화면은 `markHelpful`을 부르지 않고 `helpful` 값도 쓰지 않는다. 아래는 이력이다.) 결과 화면은 공용 `AiFeedbackSource.markHelpful(runId)`로 반응을 전달한다. 010 `FeedbackAiSource`가 현재 시각을 붙여 저장소를 호출하며, 009 `ResultViewModel`은 READY·같은 run·미저장 상태에서만 전달한다. `AiFeedbackSlot.helpful`은 저장된 반응을 그대로 반영하고 버튼을 비활성화한다. source가 실제 저장소를 제공하지 않는 기본 구현은 성공으로 처리하지 않고 `DomainResult.Failure`를 돌려준다. 011 상세에는 버튼·반응 호출을 추가하지 않는다.

## FeedbackView (core/domain)

```text
sealed FeedbackView
    Waiting                                   // 행 없음, PENDING, REQUESTING, run 미반영
    Ready(sentences, displayOnResult, generatedAt, helpful: Boolean, shownOnResultAt: Instant?)  // helpful: 2026-11-17 버튼 삭제로 화면에서 쓰지 않음
    ConsentOff                                // NO_CONSENT, 또는 snapshot aiConsentId=null, 또는 로컬 동의가 GRANTED 아님
    Empty(reason: FAILED | TIMED_OUT | REJECTED | PAUSED | HIDDEN | NOT_APPLICABLE)
```

- `NOT_APPLICABLE`: 무효 측정. 009가 003 결과 흐름을 보여 주므로 자리 자체를 그리지 않는다. 서버 응답을 기다리지 않고 기기의 측정 결과(`measurement_results.valid = false`)로 정한다(2026-10-30). 011 상세에도 자리를 그리지 않는다.
- 결과 화면은 `resultOpenedAt + 15초` 안에 받은 `Ready`만 문장을 그리고 그때 `markShownOnResult`를 부른다. 다시 열면 `shownOnResultAt`이 있는 run만 문장을 그린다. `displayOnResult`는 서버 보조 지표라 표시 판단에 쓰지 않는다. 011 상세는 `Ready`면 항상 그린다.
- `HIDDEN`을 받으면 Room의 문장을 지우고 `Empty(HIDDEN)`을 내보낸다. 결과 화면과 011 상세 모두 빈 자리다(US4-4).
- polling·증분 조회·보강 요청 응답은 서버 revision이 더 클 때만 원자적으로 반영한다. 같은 revision의 재전송과 낮은 revision의 지연 응답은 무시하되 증분 cursor는 정상 진행한다. 감춤은 되돌리지 않으므로 `HIDDEN`에서 다른 상태로 바꾸지 않는다.

## Compose 컴포넌트 (feature/feedback)

| 컴포넌트 | 사용처 | 동작 |
| --- | --- | --- |
| `AiFeedbackSlot(runId, modifier)` | 009 결과 화면, 고칠 점 바로 아래 | 기다리는 동안(`Waiting`, 진입 15초 안)은 고정 높이 자리에 로딩 표시, `Ready`면 같은 자리에 문장 1~2개("도움이 됐어요" 버튼은 2026-11-17 삭제), 15초가 지나도 `Ready`가 아니거나 `Empty`면 오류 문구 없이 자리를 접는다(spec Clarifications 2026-10-22), `ConsentOff`면 "설정에서 AI 피드백을 켤 수 있어요" 한 줄과 설정의 개인정보·동의 그룹 링크. 문장이 도착해도 자리 높이가 바뀌지 않아 아래 항목이 밀리지 않는다(US1-7). 화면에 들어오면 `markResultOpened`와 polling 시작, 15초가 지나거나 화면을 나가면 polling 중단. |
| `AiFeedbackDetailSection(view)` | 011 기록 상세 | 011 화면이 `FeedbackRepository.observe(runId)`를 모아 넘긴다. `Ready`면 문장만 보여 준다. 버튼은 없다. 재열람으로 요청하지 않는다. |

자리 높이는 문장 2개·60자 기준 최대 높이로 고정한다. 정확한 값은 디자인 확정 때 정한다.

## Fake와 서버 경계

- fakeDebug: `FakeFeedbackApi`가 report 반영 후 300ms 뒤 `GENERATED`를 돌려준다. debug 메뉴에서 지연·실패·검사 탈락·미동의·감춤 시나리오를 고를 수 있다.
- 서버가 필요한 검증: 동의 최종 집행, 입력 허용 목록, 실제 provider 호출, 운영자 감춤 반영.
