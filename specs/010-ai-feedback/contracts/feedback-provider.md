# FeedbackProvider port 계약 1.0.0

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 서버 port `FeedbackProvider`를 구체화한다. 001 계약 1.1.0은 이 문서의 시그니처(`ProviderOutcome generate(ProviderRequest request)`, 동기 호출)로 port를 선언만 하고(`server/src/main/java/com/learnrun/feedback/port/FeedbackProvider.java`), 구현(`GmsFeedbackProvider`·`FakeFeedbackProvider`), 동의 판정 `ConsentGate`, provider 선택 설정 키 `feedback.provider`는 010이 만든다. 001은 이 구현들을 만들지 않는다. provider 중립 계약이며 GMS·fake·이후 교체 provider가 모두 같은 계약을 지킨다. 아래 signature는 구현 코드가 아닌 공개 계약이다.

## 책임 경계

| 단계 | 담당 | provider 안? |
| --- | --- | --- |
| 동의 판정(생성 시·호출 직전) | `ConsentGate` | 아니오 |
| 입력 요약 조립·허용 목록 검사 | `FeedbackInputAssembler` | 아니오 |
| prompt 렌더링 | `PromptTemplateRegistry` → `RenderedPrompt` | 아니오 |
| 외부 호출·timeout·응답 파싱 | `FeedbackProvider` 구현 | 예 |
| 재시도 횟수·deadline·상태 저장 | `FeedbackWorker` | 아니오 |
| 출력 검사 | `FeedbackOutputValidator` | 아니오 |
| 로그 redaction | 공통 logging filter | 아니오 |

provider는 동의·저장·재시도를 모른다. 한 번의 `generate` 호출은 외부 요청 한 번이다(내부 재시도 금지). 재시도는 worker가 `attempts`로 센다.

## 타입

```java
public interface FeedbackProvider {
    String name();                                  // "gms", "fake"
    ProviderOutcome generate(ProviderRequest request); // 동기 호출. 예외를 던지지 않는다.
}

public record ProviderRequest(
    UUID requestId,                                 // feedback_requests.id. 외부로 보내지 않는다.
    int attempt,                                    // 1 또는 2
    RenderedPrompt prompt,
    Duration timeout                                // 시도별 hard timeout(초안 20초)
) {}

public record RenderedPrompt(
    String promptVersion,                           // "feedback-v1"
    String system,
    String user,                                    // FeedbackInput을 템플릿에 넣은 결과
    ResponseFormat responseFormat                   // JSON_SENTENCES
) {}

public sealed interface ProviderOutcome {
    record Success(String rawText, @Nullable ProviderOutput parsed,
                   @Nullable String model, Duration latency) implements ProviderOutcome {}
    record Failure(FailureKind kind,                // TIMEOUT | NETWORK | HTTP_429 | HTTP_5XX | HTTP_4XX | UNAVAILABLE
                   @Nullable Duration retryAfter, Duration latency) implements ProviderOutcome {}
}

public record ProviderOutput(
    List<String> sentences,                         // 검사 전 원문. 개수·길이 제한은 validator가 본다.
    @Nullable String nextAction                     // MAINTENANCE | CHALLENGE | PACE_EVEN | SLOW_DOWN | REST | NONE
) {}
```

`@Nullable`은 `org.springframework.lang.Nullable`이다. `generate`는 응답을 받을 때까지 막히는 동기 메서드라 HTTP 요청 thread에서 부르지 않고, `FeedbackWorker`가 전용 executor에서 부른다. 동시에 실행하는 호출 수의 상한은 provider 설정으로 둔다.

`FeedbackInput` 필드는 [openapi.yaml](openapi.yaml)의 `FeedbackInput` schema와 같다. provider는 `FeedbackInput`을 직접 받지 않고 렌더링된 prompt만 받는다. 그래서 provider 구현이 입력에 필드를 덧붙일 방법이 없다.

## 규칙

1. 금지 정보: prompt·HTTP header·query·metadata에 userId, runId, requestId, 닉네임, 이메일, 기기 id, 날짜, 좌표를 넣지 않는다. 외부에서 추적용 id가 필요하면 요청마다 새 무작위 값을 쓰고 저장하지 않는다.
2. timeout: `request.timeout`을 연결·응답 전체에 적용한다. 넘으면 `Failure(TIMEOUT)`를 돌려준다. 예외를 밖으로 던지지 않는다.
3. 오류 분류: 429는 `retryAfter`를 채운다. 인증 실패·잘못된 요청은 `HTTP_4XX`로 재시도하지 않게 한다. provider 설정이 비어 있으면 `UNAVAILABLE`.
4. 파싱: 응답 본문에서 JSON `{sentences, nextAction}`을 찾지 못하면 `Success(parsed=null)`로 돌려주고 validator가 `FORMAT`으로 탈락시킨다.
5. 로그: `requestId`, `attempt`, outcome 종류, latency, HTTP status만 남긴다. prompt·응답 본문은 로그에 남기지 않고 `feedback_requests.rawResponse`에만 저장한다.
6. 설정: endpoint, model, credential, 동시 실행 수, 초당 호출 수는 `feedback.gms.*` 설정으로 받는다. credential은 환경 변수·secret에서만 읽고 앱·DB·로그에 두지 않는다.

## GMS adapter

- `GmsFeedbackProvider`는 위 계약의 운영 구현이다. endpoint·인증(`Authorization: Bearer`)·요청 형식은 GMS 공식 가이드와 팀 사용 예로 확인했다. JSON 응답 모드·rate limit·입력 보관·국외 처리는 아직 **확인 필요**이며([research.md](../research.md) R10), 기본 provider는 `fake`다.
- 요청은 OpenAI Responses API 형식이다(2026-10-30). `feedback.gms.base-url`은 **전체 POST endpoint**이고 기본값은 `https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses`다.

```json
POST https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses
Authorization: Bearer <LEARNRUN_FEEDBACK_GMS_API_KEY>
Content-Type: application/json

{"model": "<feedback.gms.model>", "instructions": "<RenderedPrompt.system>", "input": "<RenderedPrompt.user>", "max_output_tokens": 1000}
```

- 응답은 `output[]` 가운데 `type`이 `message`인 항목의 `content[]`에서 `type`이 `output_text`인 `text`를 순서대로 이어 붙여 원문(`rawText`)으로 삼고 `ProviderOutputParser`에 넘긴다. `output_text`가 하나도 없으면(오류 envelope·거절 등) 응답 본문 전체를 원문으로 두고 `parsed=null`로 돌려 validator가 `FORMAT`으로 탈락시킨다.
- `max_output_tokens`는 1000이다. 추론 모델은 추론 토큰도 이 상한에 넣으므로 문장 두 개보다 넉넉히 둔다(문장 길이는 validator가 본다). `temperature`·`text.format`(JSON 모드)은 보내지 않는다. 추론 모델은 `temperature`를 거절할 수 있고, JSON 모드는 GMS에서 확인되지 않았다(R10). 지원을 확인하면 adapter 안에서만 바꾼다.
- 리다이렉트는 따르지 않고 HTTPS만 허용한다(localhost 계약 테스트만 HTTP 허용).
- 동시 실행 수와 초당 호출 수를 넘는 요청은 adapter 앞의 limiter가 대기시키고, 대기가 hard timeout을 넘으면 `Failure(UNAVAILABLE)`로 본다.
- 운영 값은 레포에 두지 않는다. 서버 `server.env`에 `LEARNRUN_FEEDBACK_PROVIDER=gms`, `LEARNRUN_FEEDBACK_GMS_MODEL=gpt-6-luna`, `LEARNRUN_FEEDBACK_GMS_API_KEY=<키>`를 넣어야 켜지고, 모델·키 중 하나라도 비면 기동 경고 뒤 fake를 쓴다.

## Fake provider

`FakeFeedbackProvider`는 test와 `fake-feedback` profile에서 주입한다. 응답을 순서대로 꺼내는 script를 받는다. script가 비면 `OK` 기본 응답을 쓴다.

| script 항목 | 동작 |
| --- | --- |
| `OK(sentences, nextAction, delayMs=300)` | 지연 후 Success |
| `SLOW(delayMs)` | delay 뒤 Success. 15초보다 길면 늦은 도착 검증, timeout보다 길면 TIMEOUT |
| `ERROR(kind, retryAfterMs?)` | Failure |
| `RAW(text)` | 파싱 실패·빈 응답·외국어 등 원문 그대로 |

script는 test 코드에서 `enqueue(...)`로, 수동 검증에서는 `feedback.fake.script` 파일(YAML 목록)로 넣는다. fake도 받은 `RenderedPrompt`를 메모리에 남겨 test가 금지 정보 유무를 검사할 수 있게 한다.

## 계약 테스트

- 모든 provider 구현은 같은 계약 테스트를 통과해야 한다: timeout 준수, 예외 없는 Failure 반환, 4xx/5xx/429 분류, 파싱 실패 처리, 로그에 본문 없음.
- `FeedbackInputAssembler` 테스트는 001 `SampleRunGenerator`의 `FATIGUE`, `HIGH_HEART_RATE`, `INTERVAL`, `CHALLENGE_PASS`, `FIRST_VALID` 시나리오로 입력을 만들고 key 집합과 금지 패턴을 검사한다.
