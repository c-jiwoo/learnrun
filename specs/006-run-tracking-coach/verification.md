# 006 여정 개편 검증

- 확인일: 2026-11-07
- 브랜치: `006-run-tracking-coach/u1`
- 범위: T192~T198 (`S15P31E104-478`). 001 계약 1.6.0의 여정 시작 조건과 Room 24 컬럼을 사용한다. DB 버전은 올리지 않았다.
- 환경: Windows, 로컬 Gradle JVM 25. Android 실기기는 연결되지 않았다.

| 검증 | 결과 |
| --- | --- |
| `ContinuousAndCompletionTest`·`MotionDetectorTest` | 각각 16건·10건 통과, 실패·생략 0건 |
| `feature:tracking` 전체 단위 테스트 | 추가 리뷰 수정 후 242건 통과, 실패·생략 0건. Robolectric Compose UI 테스트 포함 |
| `RunCheckpointWriterTest`·`RunRepositoryImplTest` | 합계 25건 통과, 실패·생략 0건 |
| 워치 `compileFakeDebugKotlin` | 통과. 기존 공용 함수 호출과의 호환성 확인 |
| `core:domain`·`core:fixtures`·`core:data`·`feature:tracking` ktlint | 통과 |
| 코치 문구 검사 | 위반 0건. 기존 길이 경고 2건 |
| `feature:tracking:lintDebug` | 오류 0건, 경고 2건 |
| `core:data:lintFakeDebug` | 오류 0건, 경고 23건 |
| `core:domain:lintJvm`·`core:fixtures:lintJvm` | 문제 없음 |
| instrumentation 소스 | `compileDebugAndroidTestKotlin`은 `NO-SOURCE`. 실제 기기에서 실행한 결과가 아니다 |

주요 확인 내용:

- 늘리기는 목표 거리와 관계없이 연속 고정 시간을 채우면 완료한다. 남은 시간과 목표 거리까지 남은 거리를 따로 내며, 거리를 먼저 채웠다고 완료 시각을 기록하지 않는다.
- 거리 버티기는 휴식 전후 거리를 합산해 완료하지 않는다. 최장 연속 거리를 세션·러닝 기록에 함께 저장하고, 강제 종료 후 이어 달리기와 마지막 저장 지점에서 종료하는 경로에서도 보존한다.
- 시간 버티기는 멈춤에서 현재 연속 구간을 끝내고 남은 시간을 고정값부터 다시 센다. 줄이기는 총 거리로 완료하며 연속 조건을 추가하지 않는다.
- 화면은 늘리기의 두 남은 값을 같은 `numberHero`로 표시한다. 종료 확인과 일시정지 문구는 여정별로 다르고, 거리 버티기의 최고 연속 거리·목표를 표시한다. 측정 종료 안내는 003 `AssessmentRules`의 실제 무효 판정 기준을 포맷 인자로 받는다(현재 이동 3분·거리 300m). 003 T079에서 10분으로 개정하면 안내도 함께 바뀐다.
- 여정 정보가 없는 이전 기록은 기존 축 기준으로 처리한다. 공용 함수의 기존 호출 방식도 유지한다.

재현 명령(작업 디렉터리 `android/`):

```powershell
.\gradlew.bat :core:domain:test --tests '*ContinuousAndCompletionTest'
.\gradlew.bat :feature:tracking:testDebugUnitTest :core:data:testFakeDebugUnitTest --tests '*RunCheckpointWriterTest' --tests '*RunRepositoryImplTest' :feature:tracking:compileDebugAndroidTestKotlin --continue
.\gradlew.bat :wear:compileFakeDebugKotlin
.\gradlew.bat :core:domain:ktlintCheck :core:fixtures:ktlintCheck :core:data:ktlintCheck :feature:tracking:ktlintCheck checkCoachPhrases :feature:tracking:lintDebug :core:data:lintFakeDebug :core:domain:lintJvm :core:fixtures:lintJvm --continue
```

화면 작업은 사용자가 승인한 기존 화면·spec 기준으로 진행했다. Figma MCP가 없어 원본 시안의 픽셀 일치는 확인하지 않았다. `RunJourneyPreviews.kt`에 러닝 4종과 종료 확인 3종을 추가했고 debug 소스 컴파일로 확인했다. 배치 차이는 `docs/design/screens.md`에 기록했다.

남은 검증:

- T189: 실기기에서 제자리 흔들기·아주 느린 걷기·보통 달리기의 멈춤 판정·거리·페이스 확인.
- T091: 실기기에서 미디어 음량·코칭 감쇠·외부 음악·통화·이어폰 전환 확인.
- 004의 실제 여정 생성·러닝 선택이 연결되면 홈 → 준비 → 러닝 → 결과·승급 흐름을 통합 확인한다. 이번에는 004 완료를 기다리지 않고 시작 조건 표본으로 검증했다.

## MR !464 리뷰 반영

- 거리 버티기 80m를 쉬지 않고 채우는 `JourneyRunEngineTest`를 추가했다. 처음 거리 목표에 닿은 tick에서 `goalCompleted=true`, 남은 거리 0, `GoalCompleted` 이벤트 1회를 확인한다. 더 달리거나 일시정지·재개해도 이벤트가 늘지 않고, 종료 기록의 `goalCompletedAt`이 처음 도달한 시각으로 유지되는지 확인했다.
- 측정 종료 안내의 고정된 10분·300m를 없애고 `AssessmentRules.MIN_MOVING_MS`·`MIN_DISTANCE_METERS`를 포맷 인자로 넘긴다. UI 테스트도 같은 판정 상수로 기대 문장을 만들며, 수정 전의 3분 판정·10분 안내 불일치에서 실패하는 것을 먼저 확인했다. 003 규칙 자체는 바꾸지 않았다.
- 아래 검증을 한 번의 Gradle 실행으로 수행했다. 단위 테스트 233건(실패·오류·생략 0), ktlint, lint 모두 통과했다. 실기기 검증은 추가로 실행하지 않았다.

```powershell
.\gradlew.bat :feature:tracking:testDebugUnitTest :feature:tracking:ktlintCheck :feature:tracking:lintDebug --continue
```

## 거리 버티기 추가 리뷰 반영

- `forRun`도 완료 판정과 같은 목표 거리 선택 함수를 쓴다. 목표 거리 누락 시 시작 조건의 `targetDistanceMeters`를 사용하며, 둘 다 없으면 거리 완료를 활성화하지 않는다. 정상 시작 경로의 필수 목표 검증은 유지한다.
- 멈춤 후보 거리는 이동 여부를 확인할 때까지 보류한다. 멈춤으로 확정되면 후보 거리를 버리고 연속 구간을 끝내며, 재개 후보만 다음 구간에 반영한다. 보류 거리는 완료 이벤트·최장 연속 거리·체크포인트에 포함하지 않는다. 기존 Room 24 컬럼을 그대로 사용한다.
- 수정 전 90m 목표에서 약 79.9m 이동 후 GPS 잡음이 섞이면 멈춤 확정 전에 완료되는 것을 재현했다. 수정 후에는 완료·완료 시각·완료 이벤트가 발생하지 않고, 멈춤 중 현재 거리는 0이며 확인된 최장값은 보존된다.
- `HoldDistanceSafetyTest` 9건을 추가했다. 목표 거리 폴백, 지연 중 잡음, 확정 전 종료·복구, 정상 완료 후 휴식, 잠깐 느려졌다 재개, `SIGNAL_WAIT_30S`의 구간 분리, 신호 불량·거리 미채택, 걸음이 있는 느린 걷기를 검증한다.
- 아래 명령으로 도메인 26건과 tracking 전체 242건, 두 모듈 ktlint·lint, Wear 컴파일을 확인했다. 모두 통과했다. 저장소 테스트 25건은 앞선 검증 결과이며 이번에는 다시 실행하지 않았다. 실기기 검증은 남아 있다.

```powershell
.\gradlew.bat :core:domain:test --tests '*ContinuousAndCompletionTest' --tests '*MotionDetectorTest' :feature:tracking:testDebugUnitTest :core:domain:ktlintCheck :feature:tracking:ktlintCheck :core:domain:lintJvm :feature:tracking:lintDebug :wear:compileFakeDebugKotlin --continue --console=plain
```
