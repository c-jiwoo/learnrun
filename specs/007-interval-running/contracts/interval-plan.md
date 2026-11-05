> 폐기(2026-11-05): 007 인터벌 러닝은 앱·워치·서버에서 제거한다. 아래 내용은 이전 설계 참고용이며 구현 기준으로 쓰지 않는다. 현재 기준은 [폐기 결정](../spec.md)을 따른다.

# 인터벌 구성 계약 1.1.0

004·005가 인터벌 구성을 얻고 005 시작 화면에 보여 준 뒤 006 엔진으로 시작하는 경로다. 인터페이스는 `core/domain/interval`, 화면 조각은 `feature/interval`에 있다. 표현 규칙은 001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)를 따른다.

## IntervalPlanner

`fun build(input: IntervalPlanInput): DomainResult<IntervalPlan>` — 순수 함수. 같은 입력은 같은 구성을 낸다.

`IntervalPlanInput`

| 필드 | 타입 | 주는 쪽 | 규칙 |
| --- | --- | --- | --- |
| selectedKind | RunKind | 005(004 선택 범위 안) | `INTERVAL`만 허용. 그 외 `Validation(NOT_INTERVAL)`. |
| source | `PLACEMENT / USER_SELECTED` | 004 | 이번 러닝 기본 배치가 인터벌이면 PLACEMENT. |
| experience | `NEW / PAST / CURRENT` | 001 프로필 | NEW면 걷기·달리기 구성. 달리기 구간 목표는 `stageTargetPace` 그대로(−30초/km 적용 안 함). |
| selectedStageNumber, stageTargetPace | Int, PaceRange | 004(`StageRepository`) | 낮은 스테이지를 골랐으면 그 스테이지 범위(004 FR-028). |
| mode | RunMode | 005 | `WATCH`면 `Validation(WATCH_ONLY_NOT_ALLOWED)`. |
| heartRateBasis | `{maxHeartRate, estimated}`? | 013 | `PHONE_WATCH`일 때 필수, 아니면 null. |

`IntervalPlan`은 [data-model.md](../data-model.md) 1절. 화면 표시용으로 `totalPlannedMs`, `repetitions`, `fastLabel`("빠르게"/"러닝"), `recoveryLabel`("천천히 또는 걷기"/"걷기")을 함께 준다.

004는 인터벌을 고를 수 있는지만 판단하고(004 FR-023) 구성 값을 정하지 않는다. 007은 그 판단을 다시 하지 않는다. 004가 인터벌을 허용하지 않은 종류로 입력이 들어오면 위 Validation으로 거절한다.

## 005 시작 화면 구역 — IntervalPlanSection

```text
@Composable IntervalPlanSection(
    plan: IntervalPlan,
    modifier: Modifier = Modifier,
)
```

- 005 화면이 종류 `INTERVAL`을 고르면 종류 선택 아래 slot(`intervalSection`)에 이 구역을 펼친다. 상태(plan)는 005 ViewModel이 `IntervalPlanner.build`로 만들어 넘긴다. 이 구역은 버튼을 갖지 않는다. 시작은 005의 단일 시작 버튼이다(FR-001).
- 보여 줄 것: 워밍업 길이, "빠르게 1분 + 천천히 2분 × 6"(걷기·달리기은 "달리기 1분 + 걷기 2분 × 6"), 쿨다운 길이, 빠른 구간 목표 페이스 범위, 회복 구간 "천천히 또는 걷기", 휴대폰+워치면 구간별 목표 심박(bpm 범위, 추정이면 "추정" 표시). 오늘 몇 번 빠르게 달리는지를 첫 줄에 둔다(SC-002).
- 005가 종류를 `CHALLENGE`로 바꾸면 구역을 접고 plan을 버린다. `IntervalPlanner.build`도 `INTERVAL`이 아닌 종류는 `NOT_INTERVAL`로 거절하므로 시작 요청에 인터벌 정책이 들어가지 않는다. 다시 `MAINTENANCE`→`INTERVAL`로 오면 새로 만든다(FR-007).
- 러닝 방식이 `WATCH`로 바뀌는 것은 005 FR-015가 먼저 막는다.

## 시작 요청

시작 버튼 연결은 005가 맡는다. 005 `PreRunStartRequestFactory`가 ViewModel의 plan으로 아래 요청을 만들어 006 `RunSessionController.start(RunStartRequest)`를 부른다.

| RunStartRequest 필드 | 인터벌 값 |
| --- | --- |
| kind | `INTERVAL` |
| goalSnapshot | STAGE, 선택 스테이지의 기록 유지 목표 |
| targetPace | `stageTargetPace` |
| policy | `INTERVAL` |
| policyInput | `IntervalPlan` |

006은 `RunRepository.start`와 같은 Room 트랜잭션에서 `IntervalPolicy.initialRecord(input, start)`가 돌려준 `RecordSupplement`(계획 `intervals`와 `intervalSummary` 구성 정보)를 저장한다. 이어서 `initialState`로 정책 상태를 만들고, 첫 구간은 워밍업이다(US1-5).

## 화면 조각 — IntervalRunPanel

`@Composable IntervalRunPanel(view: IntervalView)` — 앱(`RunPolicySlot`)이 006 러닝 화면 `policySlot`에 꽂는다. 006 화면은 `snapshot.policyView`가 `IntervalView`이면 이 패널을 남은 시간 카드 자리에 그리고, 페이스 카드와 보조 지표 카드(다음 구간 한 줄 포함)는 006이 그린다. 멈춤 중에도 006 멈춤 카드 대신 이 패널을 유지한다. 배치 규칙은 006 [run-session.md](../../006-run-tracking-coach/contracts/run-session.md)의 "화면 — 정책 slot 배치"를 따른다.

패널은 구간 이름·구간 남은 시간·빠른 구간 기준 n/N·오늘 구간 띠·전체 남은 시간·목표 심박(있으면)을 보인다. 빠른 구간 목표 페이스 범위는 패널이 아니라 006 페이스 카드가 `targetPace`로 보인다. 조정 표시와 종료 제안 카드는 패널 안에 둔다.

`IntervalView`: `kind`, `label`, `remainingMs`(구간), `index`/`total`(빠른 구간 기준 "1/6"), `targetPace`(FAST만), `targetHeartRate`(있으면), `totalRemainingMs`, `adjusted`(조정 표시), `finishSuggested`(종료 제안 카드).
