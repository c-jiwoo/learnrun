# SC-001 팀 라벨 입력

현재 팀 라벨 기록이 없어 정확도는 미검증이다. 합성 시나리오는 이 폴더에 넣지 않는다.
평가 테스트는 `core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueLabeledEvaluationTest.kt`,
파서·지표·표 출력은 같은 폴더의 `LabeledFatigueEvaluation.kt`에 있다.

## 개수와 라벨 기준

- 개인정보를 제거한 실제 달리기 기록 40개를 넣는다. 피로 있음(`true`) 20개, 없음(`false`) 20개다.
- 라벨은 앱 판정 결과를 보지 않고 사람이 기록(페이스·케이던스 그래프, 달린 사람 진술)만 보고 정한다.
  두 사람 이상이 따로 표시하고, 의견이 갈린 기록은 넣지 않는다.
- 피로 있음: 달리는 중 페이스가 느려지거나 흔들리고 케이던스가 떨어지는 구간이 몇 분 이상 이어졌고,
  달린 사람도 지쳤다고 확인한 기록. 일시정지·신호등 멈춤·오르막 한 번만으로는 피로 있음으로 보지 않는다.
- 피로 없음: 끝까지 비슷한 페이스·케이던스를 유지했고 달린 사람도 지치지 않았다고 확인한 기록.
- SC-001은 FATIGUE 검출만 평가한다. 심박 과강도(OVERLOAD)·드리프트(DRIFT)는 정답 양성으로 세지 않는다.
- 정답에 맞춰 프레임을 고치거나 판정이 잘 나오는 기록만 골라 넣지 않는다.

## 파일 형식

기록 하나를 JSON 파일 하나로 저장한다. 파일 이름은 자유지만 `fatigue-01.json`처럼 정렬되는 이름을 권한다.
`.json`이 아닌 파일(이 README 등)은 읽지 않는다. runId는 파일끼리 중복할 수 없다.

| 키 | 형식 | 설명 |
| --- | --- | --- |
| `runId` | UUID 문자열 | 기록 id. 판정 맥락 `runId`로도 쓴다 |
| `fatigueExpected` | boolean | 정답 라벨 |
| `labeledBy` | 문자열(비우지 않음) | 라벨 담당자 식별자. 실명 대신 이니셜 |
| `labeledAt` | ISO Instant | 라벨 시각 |
| `context` | 객체 | 출발 당시 `FatigueContext` 필드 |
| `segments` | 배열 | 인터벌 구간 경계. 일반 달리기는 `[]` |
| `frames` | 배열 | 5초 프레임(`LiveRunFrame`) 목록. 비울 수 없음 |

- `context`: `runKind`(`RunKind` 이름), `mode`(`RunMode` 이름), `startedAt`(ISO Instant) 필수.
  `experience`, `birthYear`, `checkIn`(`pain` boolean, `fatigue` 1~5), `previousPerceivedExertion`, `previousStagePassed`는
  모르면 null로 두거나 키를 빼도 된다. `checkIn`이 높으면 민감 기준이 켜지므로 실제 출발 전 체크인 값을 넣는다.
- `segments`: 원소는 `kind`(`IntervalKind` 이름, 마지막 종료는 null), `startedAt`(ISO Instant). 시각 순서로 넣는다.
  `runKind`가 `INTERVAL`이 아니면 `[]`여야 한다. 저장 기록이면 `FatigueEngine.segmentsOf(run)` 값과 같다.
- `frames`: 실제 1Hz 측정을 `LiveFrameAssembler`로 묶거나 저장 기록을 `RecordFrameSource.frames(run)`으로 변환한 5초 프레임.
  각 프레임은 `at`, `movingMs`, `distanceMeters`, `state`(`FrameState` 이름), `routeDeltaMeters`,
  `gapDistanceMeters`(GAP 없으면 null), `cadence`, `heartRate`, `dropped`를 모두 담는다.
  cadence 원소는 `at`, `spm`; heartRate 원소는 `at`, `bpm`, `trusted`이다. 프레임 `at`은 단조 증가해야 한다.
- 시각은 ISO Instant, 수치는 원본 정밀도를 유지한다.
- 형식 기준 구현은 `LabeledFatigueEvaluation.encode`다. 저장 기록(`RunRecord`)이 있으면 이 함수에
  `RecordFrameSource.frames(run)`, `FatigueEngine.segmentsOf(run)`을 넘겨 JSON을 만들 수 있다
  (`LabeledFatigueEvaluationTest`의 왕복 테스트가 예시).

```json
{
  "runId": "3f0c2a4e-8a51-4c1e-9d0b-2a7c1e5f9b10",
  "fatigueExpected": true,
  "labeledBy": "KRY",
  "labeledAt": "2026-11-01T09:00:00Z",
  "context": {
    "runKind": "MAINTENANCE", "mode": "PHONE", "startedAt": "2026-10-30T21:00:00Z",
    "experience": null, "birthYear": null, "checkIn": { "pain": false, "fatigue": 2 },
    "previousPerceivedExertion": null, "previousStagePassed": null
  },
  "segments": [],
  "frames": [
    {
      "at": "2026-10-30T21:00:05Z", "movingMs": 5000, "distanceMeters": 14.8, "state": "RUNNING",
      "routeDeltaMeters": 14.8, "gapDistanceMeters": null,
      "cadence": [{ "at": "2026-10-30T21:00:05Z", "spm": 168.0 }],
      "heartRate": [], "dropped": false
    }
  ]
}
```

## 실행과 결과

android에서 `./gradlew :core:domain:test --tests "*FatigueLabeledEvaluationTest*"`.

| 상황 | 결과 |
| --- | --- |
| JSON 파일 없음 | SKIPPED(통과 아님) |
| 1개 이상인데 40개가 아니거나 피로 있음·없음이 20·20이 아님 | 실패(이유 출력) |
| JSON 형식 오류, 중복 runId | 실패(파일 이름과 이유 출력) |
| 40개 20·20 | 평가. 재현율 ≥ 80%, 거짓 신호율 ≤ 10%가 아니면 실패 |

- 재현율 = 피로 있음 중 FATIGUE 신호가 난 수 / 피로 있음 수. 거짓 신호율 = 피로 없음 중 FATIGUE 신호가 난 수 / 피로 없음 수.
- 기록별 결과 표(파일, runId, 라벨, 판정, TP·FN·FP·TN, 출발부터 첫 FATIGUE까지 시간, 첫 신호 원인, 신호 종류별 개수, 프레임 수)와
  지표는 표준 출력과 `core/domain/build/reports/fatigue/labeled.csv`에 나온다. CSV는 실행할 때마다 먼저 지운다.
  SKIPPED이면 CSV 한 줄이 `NOT_EVALUATED`와 이유, 형식 오류·중복·구성 미달로 실패하면 `FAILED`와 이유다.
- 기록을 하나라도 넣으면 40개 20·20이 다 찰 때까지 테스트가 실패한다. 일부만 모인 상태가 SKIPPED로 숨지 않게 하려는 것이다.
  40개를 다 모은 뒤 한 번에 넣거나, 모으는 동안은 이 폴더 밖(작업 브랜치 등)에 둔다.
- `fatigueExpected`는 JSON boolean(`true`/`false`)만 받는다. `"true"` 같은 문자열이나 숫자는 형식 오류다.
- 평가를 마치면 `specs/008-fatigue-detection/verification.md`의 라벨 평가 항목을 갱신한다(T065).
