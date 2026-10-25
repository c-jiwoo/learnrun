# SC-001 팀 라벨 입력

현재 팀 라벨 기록이 없어 정확도는 미검증이다. 합성 시나리오는 이 폴더에 넣지 않는다.
개인정보를 제거한 실제 기록 40개에 대해 사람이 피로 있음 20개·없음 20개를 독립적으로 표시한다.
각 기록을 JSON 파일 하나로 저장한다. runId는 중복할 수 없다.

- `runId`: 기록 UUID, `fatigueExpected`: 정답 boolean, `labeledBy`: 라벨 담당자 식별자, `labeledAt`: ISO Instant.
- `context`: 출발 당시 `FatigueContext` 필드. `runKind`, `mode`, `startedAt` 필수.
  `experience`, `birthYear`, `checkIn`(`pain`, `fatigue`), `previousPerceivedExertion`, `previousStagePassed`는 없으면 null.
- `segments`: 인터벌 경계의 `kind`(마지막 종료는 null), `startedAt` 목록. 일반 달리기는 `[]`.
- `frames`: 실제 1Hz 측정을 `LiveFrameAssembler` 또는 저장 기록을 `RecordFrameSource`로 변환한 5초 프레임 목록.
  각 프레임은 `LiveRunFrame` 필드 전체(`at`, `movingMs`, `distanceMeters`, `state`, `routeDeltaMeters`,
  `gapDistanceMeters`, `cadence`, `heartRate`, `dropped`)를 담는다.
  cadence 원소는 `at`, `spm`; heartRate 원소는 `at`, `bpm`, `trusted`이다.
  시각은 ISO Instant, 수치는 원본 정밀도를 유지한다. 정답에 맞춰 프레임을 수정하지 않는다.

실행: android에서 `./gradlew :core:domain:test --tests "*FatigueLabeledEvaluationTest*"`.
자료가 없으면 SKIPPED이며 통과를 뜻하지 않는다. 불완전한 40개 구성이나 기준 미달은 실패한다.
기록별 결과와 재현율·거짓 신호율은 `core/domain/build/reports/fatigue/labeled.csv`에 출력한다.
SC-001은 FATIGUE 검출을 평가하며 OVERLOAD·DRIFT는 정답 양성으로 세지 않는다.
