# FeedbackProvider 계약 1.1.0 (018 변경분)

010 [feedback-provider.md](../../010-ai-feedback/contracts/feedback-provider.md) 1.0.0을 바꾸는 부분만 적는다. 책임 경계(동의·조립·렌더링은 provider 밖, 한 번의 `generate`는 외부 요청 한 번), 금지 정보, 로그 redaction 규칙은 그대로다.

## 타입 변경

```java
public enum ResponseFormat {
    JSON_SENTENCES,   // feedback-v1 (010)
    JSON_SECTIONS,    // report-v1 (018 러닝 리포트)
    JSON_WEEKLY       // weekly-v1 (018 주간 리포트)
}

public record RenderedPrompt(
    String promptVersion,          // "feedback-v1" | "report-v1" | "weekly-v1"
    String system,
    String user,
    ResponseFormat responseFormat,
    int maxOutputTokens            // 새 필드. GMS max_output_tokens. report-v1·report-v2 1000, report-v3·report-v4·report-v5 1600(T121·T123·T130), weekly-v1 3000(초안)
) {}

public sealed interface ProviderOutput {
    record Sentences(List<String> sentences, @Nullable String nextAction) implements ProviderOutput {}
    record Sections(@Nullable String good, @Nullable String shortfall, @Nullable String next,
                    @Nullable String nextAction, Set<String> keys) implements ProviderOutput {}
    record Weekly(List<String> summary, @Nullable List<String> best, @Nullable List<String> worst,
                  boolean picksPresent, List<String> trends, List<String> plan) implements ProviderOutput {}
}
```

- `ProviderOutputParser`가 `responseFormat`에 맞춰 첫 `{`부터 마지막 `}`까지 읽는다. 모양이 다르면 `parsed=null`이고 validator가 `FORMAT`으로 탈락시킨다. 개수·길이·내용은 parser가 보지 않는다.
- `Sections.keys`는 응답 `sections` 객체에 실제로 온 키 집합이다. 키가 셋이 아니거나 다른 이름이면 validator가 `FORMAT`으로 본다.
- 기존 `ProviderOutput(sentences, nextAction)` record는 `ProviderOutput.Sentences`로 옮긴다. 010 코드의 호출부는 같은 MR에서 함께 바꾼다.
- `FakeFeedbackProvider` script에 `SECTIONS`·`WEEKLY` 응답 종류를 더한다. 기존 `OK`(문장형)는 그대로다.

## 러닝 리포트 프롬프트 `report-v1`

입력은 010 `FeedbackInput` 그대로다(FR-005). system 지시 요지:

1. 한국어 해요체. "잘한 점", "아쉬운 점", "다음엔" 세 칸을 모두 채우고 칸마다 한 문장, 공백 포함 90자 이하.
2. 입력에 있는 사실·숫자만 쓴다. 단위는 km·분·초·%·bpm.
3. "잘한 점"은 완주·체크인·특정 구간처럼 기록에 있는 사실 하나. 입력에 없는 칭찬 금지.
4. "아쉬운 점"은 `improvementKind`의 사실을 말한다. `improvementKind`가 NONE이거나 비어 있으면 "이번엔 크게 아쉬운 점이 없었어요"처럼 중립 문장 하나.
5. "다음엔"은 `improvementKind`·`recommendationKind`와 같은 방향만 권한다(010 규칙 4).
6. 원인·질환·의료 판단 금지, 시점 비교 금지, 지시 반복 금지.

응답 JSON:

```json
{"sections": {"good": "문장", "shortfall": "문장", "next": "문장"},
 "nextAction": "MAINTENANCE | CHALLENGE | PACE_EVEN | SLOW_DOWN | REST | NONE 중 하나 또는 null"}
```

검사는 [research.md](../research.md) R2 표 순서를 따른다. 실패 사유 코드: `FORMAT`, `EMPTY`, `EMPTY_SECTION`, `MULTI_SENTENCE`, `TOO_LONG`, `NOT_KOREAN`, `COACH_RULE`, `PAIN_CAUSE`, `NUMBER_MISMATCH`, `ACTION_MISMATCH`, `SHORTFALL_MISMATCH`, `FACT_MISMATCH`.

## 주간 리포트 프롬프트 `weekly-v1`

입력은 [data-model.md](../data-model.md) 4절 `WeeklyReportInput`이다. system 지시 요지:

1. 한국어 해요체. 문장마다 90자 이하, 전체 700자 이하.
2. 숫자는 입력의 `summary`·`runs`·`picks`에 있는 값만 쓴다. 거리는 km 소수 한 자리, 시간은 "N시간 M분"으로 쓴다. 다른 숫자를 계산해 말하지 않는다.
3. `summary.previous`가 null이면 지난 주와 비교하지 않는다.
4. `picks`에 있는 run만 이유를 쓴다. role이 WORST인 run이 없으면 `picks.worst`를 쓰지 않는다. picks가 비면 `picks`를 쓰지 않는다.
5. 추세와 몸 상태는 경향만 말한다. 원인·질환·의료 판단 금지. 통증이 반복되면 "아프면 가볍게 가요" 수준의 행동 안내까지만. `hasWatchRuns=false`면 심박을 말하지 않는다.
6. 다음 주 계획 조언 2~3개는 `plan.weeklyFrequency`보다 많은 횟수를 정하지 않고, `plan.slotKinds`에 없는 종류나 다른 순서를 정하지 않는다. `lastRecommendationKind`가 CHALLENGE가 아니면 첫 러닝부터 기록 도전을 권하지 않는다.
7. 날짜·요일을 말하지 않는다. 러닝은 "N번째 러닝"으로 부른다.

응답 JSON:

```json
{"summary": ["1~2문장"],
 "picks": {"best": ["1~2문장"], "worst": ["1~2문장, 아쉬웠던 러닝이 있을 때만"]},
 "trends": ["2~3문장"],
 "plan": ["2~3문장"]}
```

검사는 research R9 표 순서를 따른다. 실패 사유 코드: `FORMAT`, `EMPTY`, `SECTION_MISMATCH`, `TOO_LONG`, `TOO_LONG_TOTAL`, `NOT_KOREAN`, `COACH_RULE`, `PAIN_CAUSE`, `NUMBER_MISMATCH`, `COMPARISON_WITHOUT_BASE`, `HEART_RATE_WITHOUT_WATCH`, `PLAN_MISMATCH`.

### 숫자 일치 허용 집합

`WeeklyAllowedNumbers`가 입력에서 만든다.

- 입력 JSON의 모든 숫자(정수·소수, 010 `AllowedNumbers`와 같은 정규화)
- 서버 표기: 거리 km 소수 한 자리(`12.4`), 이동 시간의 시·분(`1`, `18`), 횟수, 목표 `completed`/`target`, 지지난주 대비 차이(횟수·km·분의 절댓값)
- 서수 `ordinal`

이 밖의 숫자가 하나라도 있으면 `NUMBER_MISMATCH`다(FR-016).

## GMS adapter 변경

- 요청 body의 `max_output_tokens`를 `RenderedPrompt.maxOutputTokens`에서 읽는다.
- 선택 설정 `learnrun.feedback.gms.reasoning-effort`가 있으면 `reasoning: {effort}`를 넣는다(기본 비움, research R14 대응책).
- 주간 리포트는 같은 adapter 클래스로 만든 별도 bean(`weeklyReportProvider`, 동시 실행 1·초당 1회, timeout 60초)을 쓴다. 010 bean의 limiter와 섞지 않는다.

## 계약 테스트

010 `FeedbackProviderContractTest`를 세 형식으로 매개변수화한다: timeout 준수, 예외 대신 `Failure`, 4xx/5xx/429 분류, 형식별 파싱 실패 시 `parsed=null`, 로그에 본문 없음, `max_output_tokens`가 prompt 값과 같음.

## 러닝 리포트 프롬프트 `report-v2` (US7, 2026-11-09)

입력은 `report-v1` 입력에 `recommendationReasons`·`challengeThresholdPercent`를 더한 것이다(research R19). system 지시는 `report-v1` 1~6에 다음을 더한다.

7. `recommendationKind`가 있으면 그 추천이 나온 이유를 한 문장, 공백 포함 90자 이하로 `recommendationReason`에 쓴다. 추천을 바꾸거나 다른 행동을 권하지 않는다.
8. MAINTENANCE면 `recommendationReasons`에 있는 사유만 말한다. CHALLENGE면 범위 안 시간 비율이 `challengeThresholdPercent` 이상이었고 피로 신호·높은 체감 강도·체크인 피로가 없었다는 사실만 말한다.
9. `recommendationKind`가 null이면 `recommendationReason`은 null이다.

응답 JSON:

```json
{"sections": {"good": "문장", "shortfall": "문장", "next": "문장"},
 "nextAction": "...",
 "recommendationReason": "문장 또는 null"}
```

`ProviderOutput.Sections`에 `@Nullable String recommendationReason`을 더한다. `recommendationReason` 키는 `sections` 밖이라 `SectionShapeCheck`의 키 검사에 들어가지 않는다. 검사 순서와 사유 코드는 research R19 표를 따른다. 계약 테스트는 `report-v2`를 형식 매개변수에 더하고, `recommendationReason` 누락·null·비문자열 응답을 파싱한다(세 칸 파싱은 실패시키지 않는다).
