# 음성 안내·메트로놈 요청 계약 1.1.0

006이 음성 재생과 메트로놈을 혼자 맡는다. 003·008은 아래 인터페이스로 요청만 보내고 TTS·오디오 포커스를 직접 다루지 않는다. 인터페이스는 `core/domain/tracking`, 구현은 `feature/tracking/audio`에 있다.

## VoiceGuidance

| signature | 설명 |
| --- | --- |
| `fun request(req: GuidanceRequest): GuidanceTicket` | 큐에 넣고 바로 돌아온다. 진행 중 러닝이 없으면 `Rejected(NO_SESSION)`. |
| `val results: SharedFlow<GuidanceResult>` | 요청마다 결과 한 번. |

`GuidanceRequest`

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| phraseKey | String | 각 spec이 core:domain의 `PhraseSource`로 001 `PhraseRegistry`에 등록한 키. `CoachPhraseSources.ALL`에 올린 `PhraseSource`의 문구를 `checkCoachPhrases`가 검사한다. `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다. 등록되지 않은 키는 `Rejected(UNKNOWN_PHRASE)`. |
| args | Map<String, String> | 문구 자리 값(숫자·구간 길이). 조립한 문장이 001 `CoachPhraseRuleChecker`를 통과해야 한다. |
| source | `TRACKING / ASSESSMENT / FATIGUE` | 우선순위를 정한다. |
| priority | Int? | 생략하면 source 기본값(아래 표). |
| expiresAfterMs | Long? | 큐에서 기다릴 수 있는 시간. 지나면 `Skipped(EXPIRED)`로 버린다. null이면 만료 없이 재생한다. 006은 `FATIGUE` 요청을 자기 기준(7초·상태 재확인)으로 버리지 않고 이 값만 따른다(006 FR-020). |
| isStillValid | (() -> Boolean)? | 재생 직전에 부른다. false면 `Skipped(STALE)`로 버린다. 006 페이스 상태 안내가 "요청 때와 같은 상태인지" 확인하는 데 쓴다. |
| refreshArgs | (() -> Map<String, String>)? | 재생 직전에 불러 `args`를 바꾼다. 006 1km 구간 안내가 남은 시간(또는 거리)을 다시 만드는 데 쓴다. |
| triggerSignalId | Id? | 008 신호 id. `VoiceLog.triggerSignalId`에 들어간다. |
| metronomeRequested | Boolean | true면 아래 `MetronomeRequests.requestOn`을 같이 처리한 것으로 로그에 남긴다. |
| dedupeKey | String? | 같은 키 요청이 큐에 있으면 새 요청으로 바꾼다. |

기본 우선순위(작을수록 먼저): `ASSESSMENT` 안전·종료 0, `FATIGUE` 2, `TRACKING` 3, 맞바람·배터리 4. 같은 우선순위는 먼저 온 순서. 008 안의 과강도 → 피로 → 걷기 순서는 008이 요청 순서와 시각으로 정한다.

`GuidanceResult`: `Spoken(ticket, at, text)`, `Skipped(ticket, reason)`. reason은 `EXPIRED`, `STALE`(재생 직전 다시 확인해 맞지 않음), `IN_CALL`, `FOCUS_DENIED`, `VOICE_DISABLED`(설정에서 끔), `TTS_UNAVAILABLE`, `REPEAT_SUPPRESSED`(006 페이스 문구 60초), `NO_SESSION`, `UNKNOWN_PHRASE`. `Spoken`만 001 `voiceLogs`에 남는다.

### 처음 1km 과강도 대체

008은 과강도 신호가 나면 거리와 관계없이 `source=FATIGUE`, `phraseKey=fatigue.overload` 요청을 보낸다. 러닝 거리가 1km 미만이면 006이 그 요청을 `pace.first_km_overload`("처음부터 너무 빨라요, 속도를 줄이세요")로 바꿔 한 번 재생하고 `triggerSignalId`를 유지한다(006 FR-019, 008 FR-025). 008은 처음 1km 여부를 따로 판단하지 않는다. 1km 이후에는 `fatigue.overload`를 그대로 재생한다. 결과는 원래 ticket에 `Spoken`으로 돌아간다.

### 재생 규칙

- 엔진은 미처리 페이스 요청을 ticket별로 최근 16개까지 보관한다. 중단·만료 뒤 새 요청이 생겨도 보관 중인 이전 `Spoken` 결과는 원래 문구의 발화로 반영한다. 결과를 받은 요청은 보관에서 제거하며, 늦은 결과로 최신 발화 시각이나 느림·복귀 상태를 과거로 되돌리지 않는다. 이 보관 목록은 실행 중에만 쓰며 저장하지 않는다.
- 재생 직전의 페이스 유효성 검사는 엔진이 발행한 불변 스냅샷과 재생 허용 값만 읽는다. 큐 스레드는 코칭의 상태·흔들림 컬렉션을 직접 순회하지 않는다. 결과 수신이 늦어도 `Spoken.at`과 현재 시각의 차이를 단조 시각으로 환산해 실제 발화 시작부터 간격을 센다. 중단 때 미재생 요청은 폐기하고 재출발 뒤 상태를 새로 확인한다.
- S15P31E104-544(`tracking-4`): 006 엔진은 기존 `results`를 엔진 스레드에서 구독한다. `Spoken`만 페이스 안내 반복 간격·최초 안내 완료에 반영하고, `Skipped` 뒤에는 20초 후 현재 조건으로 재시도한다. 008의 독립적인 90초·3회 규칙은 유지한다. 일반 페이스 안내 사이와 다른 안내 발화 뒤에는 20초 간격을 두며, 이 제한 때문에 안전·목표·구간 안내 자체를 지연시키지는 않는다. 요청 인터페이스와 저장 스키마는 바꾸지 않는다.
- 한 번에 한 문장. 재생 중 다음 요청은 기다린다.
- 밀린 요청 처리(006 FR-020): 006 페이스 상태 안내는 `expiresAfterMs=7000`·`isStillValid`, 1km 구간 안내는 `expiresAfterMs=null`·`refreshArgs`로 보낸다. 008 안내는 요청한 쪽이 정한 `expiresAfterMs`만 따른다(008은 신호 판정 뒤 10초).
- 달리는 중 이어폰이 끊기면 다음 발화부터 휴대폰 스피커로 재생한다. 다시 연결되면 이어폰으로 돌아간다(006 FR-022).
- 음성 안내가 꺼져 있어도 요청은 받고 `Skipped(VOICE_DISABLED)`를 돌려준다. 008의 판정과 기록은 그대로 이어진다.
- 재생 동안 다른 앱 음악은 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`으로 줄고, 메트로놈은 gain 0.3으로 줄었다가 돌아온다.

## MetronomeRequests

| signature | 설명 |
| --- | --- |
| `fun requestOn(source: MetronomeSource, signalId: Id?): MetronomeOutcome` | 008 케이던스 하락(`FATIGUE`). 이미 켜져 있으면 `AlreadyOn`. 사용자가 이번 러닝에서 껐으면 `SuggestedOnly`(켜지 않음, 006 FR-028). 그 외 `TurnedOn(targetSpm)`. |
| `val state: StateFlow<MetronomeState>` | `{enabled, targetSpm, targetSource, userTurnedOff}` |

008은 `SuggestedOnly`일 때도 같은 문구를 요청한다. 006 화면은 메트로놈 켜기 제안을 보여 준다.

## 워치 진동

휴대폰+워치(`mode=PHONE_WATCH`)에서 휴대폰이 FR-018 판정으로 빠름·느림·범위 안 안내를 낼 때 워치도 진동으로 함께 알린다(013 FR-037). 음성과 같은 때에 울리고 반복 제한은 FR-020을 따른다. 워치 연결이 끊기면 음성만 나간다. 워치만(`mode=WATCH`)과 그 진동 전용 안내는 2026-11-16에 없앴다(S15P31E104-622).
