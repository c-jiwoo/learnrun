# 003 계약

## REST: 추가 없음

003이 서버에 저장하는 값은 모두 001 계약으로 충분하다.

| 데이터 | 001 경로 | 001 스키마 |
| --- | --- | --- |
| 측정 run | `POST /me/runs:sync` | `Run`, `RunStart`, `GoalSnapshot(kind=ASSESSMENT)` |
| 측정 결과 | `POST /me/foundation:sync` | `MeasurementResult` |
| 여정 추천 | `POST /me/foundation:sync` | `LadderReservation` |
| 첫 스테이지 | `POST /me/foundation:sync` | `StageState` |
| 복원 | `GET /me/foundation`, `GET /me/runs` | `FoundationState`, `RunPage` |

측정 run의 `goalSnapshot.goal`과 측정 결과의 `goal`은 목표가 없으면 null이다(001 계약 1.1.0). 서버는 이 값을 거절하지 않는다.

서버는 `foundation:sync` 처리 중 `MeasurementValidationPolicy`로 구조·상태 전이를 검증한다(research R14). 위반은 001 오류 형식의 `422`이며 `error.details.code`는 다음 중 하나다.

| code | 조건 |
| --- | --- |
| `ASSESSMENT_RUN_REQUIRED` | 참조 run이 없거나 `kind≠ASSESSMENT`이거나 다른 사용자 소유 |
| `EXERTION_MISMATCH` | 유효인데 체감 강도가 없거나, 무효인데 체감 강도가 있음 |
| `INVALID_REASON_MISMATCH` | 유효인데 사유가 있거나, 무효인데 사유가 없거나 알 수 없는 코드 |
| `FIRST_AFTER_STAGE` | `StageState`가 있는데 `type=FIRST` |
| `KEEP_NOT_ALLOWED` | (2026-11-06 스테이지 규칙 개편으로 삭제) `KEEP` 선택이 없어져 쓰지 않는다. `choice=KEEP`이 오면 `RESERVATION_TRANSITION_INVALID` |
| `RESERVATION_TRANSITION_INVALID` | data-model §3에 없는 상태 전이(`RESERVED`·`KEPT` 포함) |
| `INVALID_MEASUREMENT_RESERVATION` | 무효 측정을 참조하는 예약 |

이 코드는 001 openapi의 자유 형식 `details`에 담기며 스키마 변경이 아니다. 무효 사유 문자열 값은 research R6의 코드다.

## Android

다른 spec이 쓰는 port·UI 컴포넌트는 [android-interfaces.md](android-interfaces.md)에 있다.
