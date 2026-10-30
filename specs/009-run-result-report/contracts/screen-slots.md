# 009 결과 화면 자리 계약 1.0.0

결과 화면의 순서와, 다른 스펙이 내용을 채우는 자리(slot)를 정한다. 각 스펙은 자리 모델만 넘기고 배치·간격·순서는 009가 정한다. 자리가 비어도 다른 항목의 순서는 바뀌지 않는다(FR-013).

## 순서 (FR-008)

| # | 블록 | 내용 원천 | 비어 있을 때 |
| --- | --- | --- | --- |
| 1 | 판정 줄 | 통과·미통과·"판정 중", "목표 페이스로 달린 시간 N% · 기준 70%", 구간 페이스 고르기, `XP` 자리. 인터벌 기록은 통과 여부와 "빠른 구간 평균 달성률 N% · 기준 70%"만 보이고 비율 줄·구간 페이스 고르기는 없다 | 측정: 003 결과 흐름이 대신함. 짧은 기록(FR-006): 통과 대신 "저장할까요?"(보관 / 버리기). hold가 있거나 "워치만" 짧은 기록을 결과 알림으로 연 경우에만 묻고, hold가 풀린 뒤 복원된 화면에서는 묻지 않는다. 이미 서버에 반영된 기록과 "워치만" 기록은 버리기를 골라도 지우지 않고 "판정 없이 보관" 문구를 보인다([../data-model.md](../data-model.md) 5절) |
| 2 | 경로 지도 | `RouteMapRenderer`(출발·도착·끊긴 구간). 카카오맵 플래그(`KAKAO_MAP_ENABLED`, 기본 off)가 켜져 있고 앱 키가 있고 SDK를 쓸 수 있으면 카카오맵 위에, 아니면 지도 배경 없는 `RouteCanvas`. release 빌드는 001 결정 전까지 플래그를 켜지 않는다 | 경로 점 없음: "경로 없음" |
| 3 | 요약 수치 | 거리·시간·평균 페이스·케이던스·걸음 수·칼로리(추정) | 항목별 "측정 안 됨" |
| 4 | `INTERVAL` 자리 | 007 | 인터벌이 아니면 블록 없음 |
| 5 | `FATIGUE` 자리 | 008 | 008 모델이 없으면 블록 없음 |
| 6 | 다음에 고칠 점 | 009 `Improvement` | 항상 하나 |
| 7 | 다음 달리기 추천 | 009 `Recommendation` + "알겠어요" 버튼 | 측정: 블록 없음 |
| 8 | `AI_FEEDBACK` 자리 | 010 | 빈 공간 없이 접는다 |
| 9 | 체감 강도 | 토끼 표정 5단계 | 무효 측정: 블록 없음 |
| 10 | 축하·카드·자세히 보기 | 비교 대상 축하(011 이정표, 한 번), "오늘의 한 장", "자세히 보기"(FR-012) | |

이 순서는 spec FR-008 그대로다. 고칠 점(6)이 피로 섹션(5)을 근거로 하므로 그 바로 아래다.

## 자리별 계약

모든 자리 모델은 `core/domain`의 불변 데이터이고, 결과 화면과 011 상세가 같은 모델을 그린다. 문구는 모두 001 코치 규칙 checker를 통과해야 한다.

### `INTERVAL` — 007

`IntervalSectionModel(segments: List<IntervalBar>, fastAverageAchievement: Double?, recoveryAverageAchievement: Double?, passed: Boolean?, adjustments: List<String>)`. `IntervalBar(index, kind, achievement: Double?, excluded: Boolean)`. 달성률은 0~1, 화면 문구는 "달성률"이며 "목표 페이스로 달린 시간"을 쓰지 않는다. 인터벌 기록의 판정 줄(1)은 통과 여부(`passed`)와 "빠른 구간 평균 달성률 N% · 기준 70%"(`fastAverageAchievement`, 내림 정수)를 이 모델에서 가져온다. 이때 판정 줄에는 "목표 페이스로 달린 시간" 비율과 구간 페이스 고르기를 그리지 않고, 구간별 달성률은 이 자리(4)에서만 보인다(spec FR-008). `fastAverageAchievement`가 null이면 통과 여부만 보인다.

### `FATIGUE` — 008

[../../008-fatigue-detection/contracts/fatigue-section.md](../../008-fatigue-detection/contracts/fatigue-section.md)의 `FatigueSectionModel`. 009는 `state`별 문구를 그대로 보이고, 심박 줄은 `heartRate != null`일 때만 그린다. `improvementHint`는 고칠 점(6)의 1순위 입력이다.

### `AI_FEEDBACK` — 010

`AiFeedbackSlot(state: HIDDEN | CONSENT_OFF | WAITING | READY | EXPIRED, sentences: List<String>, feedbackId: Id?, helpful: Boolean = false)`.

- `HIDDEN`: 무효 측정 등 피드백 대상이 아닌 기록. 블록을 그리지 않는다.
- `CONSENT_OFF`: 미동의·철회·새 문구 재동의 대기. 문장 대신 010 `AiFeedbackConsentNotice`와 설정 > 개인정보·동의 링크를 보여 준다. app이 `ResultScreenSlots.aiFeedbackConsentNotice`로 연결해 feature 간 의존은 만들지 않는다. 진입·문장 노출 반응과 polling은 생성하지 않는다. 안내는 지금 AI 피드백 동의가 꺼져 있을 때만 보이고, 설정에서 동의를 켜고 돌아오면 `HIDDEN`으로 접는다. 그 run에는 소급 요청이 없다(010 FR-019). 기다리는 중 미동의가 되면 polling을 바로 멈춘다. 운영자 감춤·실패 등은 기존 `EXPIRED`로 접고 이 안내를 표시하지 않는다.
- `WAITING`: 요청 후 15초 이내. `READY`와 같은 카드·고정 높이 안에 대기 표시를 둔다. 010 계약의 최대 2문장·각 60자와 반응 버튼을 현재 화면 폭·글꼴 배율로 측정해 자리를 확보한다. 실제 문장 수·길이에 따라 높이를 바꾸지 않는다. 드문 줄바꿈 초과는 카드 안에서 스크롤한다. 크기·간격은 DESIGN.md를 따른다.
- `READY`: 1~2문장. 반응 버튼("도움이 됐어요")은 010이 이 자리 안에 둔다. 저장된 `helpful=true`이면 버튼을 비활성화한다. 009 ViewModel은 `AiFeedbackSource.markHelpful(runId)`로 010 저장소에 전달하며, 저장 실패는 재시도 안내로 알린다.
- `EXPIRED`: 15초가 지났다. 결과 화면에서는 접고, 늦게 온 문장은 011 상세에서만 보인다(010 FR-014).

010 `FeedbackAiSource`가 `FeedbackRepository.observe(runId)`를 이 모델로 바꾸고, 009는 공용 `AiFeedbackSource.observe(runId)`를 관찰한다. 기본 source의 `markHelpful`는 실패를 반환하며, 저장소가 없는 상태를 성공으로 처리하지 않는다.

### `XP` — 012

`XpBadge(amount: Int)`. 적립이 있을 때만 판정 줄 오른쪽에 "+N XP". 없으면 그리지 않는다(012 FR-005, 009 FR-008).

## 화면 상태

`ResultUiState(header, route, summary, slots: Map<Slot, SlotModel?>, improvement, recommendation, perceivedExertion, celebration, entry)`. 기록이 Room에서 갱신되면(늦게 온 심박, AI 문장) 해당 자리만 다시 그린다. 3초 표시 기준(SC-001)은 1·2·3·6 블록이 그려진 시점이다. 2번은 경로 블록 자리가 그려진 시점이고 카카오맵 타일 로딩은 기다리지 않는다. 지도가 늦거나 실패해도 다른 블록은 기다리지 않는다.
