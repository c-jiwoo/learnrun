# 006 여정 개편 검증

- 확인일: 2026-11-07
- 브랜치: `006-run-tracking-coach/u1`
- 범위: T192~T198 (`S15P31E104-478`). 001 계약 1.6.0의 여정 시작 조건과 Room 24 컬럼을 사용한다. DB 버전은 올리지 않았다.
- 환경: Windows, 로컬 Gradle JVM 25. Android 실기기는 연결되지 않았다.

| 검증 | 결과 |
| --- | --- |
| `ContinuousAndCompletionTest` | 14건 통과, 실패·생략 0건 |
| `feature:tracking` 전체 단위 테스트 | 232건 통과, 실패·생략 0건. Robolectric Compose UI 테스트 포함 |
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
- 화면은 늘리기의 두 남은 값을 같은 `numberHero`로 표시한다. 종료 확인과 일시정지 문구는 여정별로 다르고, 거리 버티기의 최고 연속 거리·목표를 표시한다. 측정 종료 안내는 이동 10분·거리 300m 기준이다.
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
