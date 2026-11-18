# 006 여정 개편 검증

- 확인일: 2026-11-07
- 브랜치: `006-run-tracking-coach/u1`
- 범위: T192~T198 (`S15P31E104-478`). 001 계약 1.6.0의 여정 시작 조건과 Room 24 컬럼을 사용한다. DB 버전은 올리지 않았다.
- 환경: Windows, 로컬 Gradle JVM 25. Android 실기기는 연결되지 않았다.

| 검증 | 결과 |
| --- | --- |
| `ContinuousAndCompletionTest`·`MotionDetectorTest` | 각각 16건·10건 통과, 실패·생략 0건 |
| `feature:tracking` 전체 단위 테스트 | 추가 리뷰 수정 후 248건 통과, 실패·생략 0건. Robolectric Compose UI 테스트 포함 |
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

## 종료 경계·속도 결측·조사 추가 검증

- 종료·일시정지는 기존에도 `advance()` → `confirmContinuousDistance()` 순서로 확인된 보류 거리를 반영한 뒤 구간을 끝낸다. 마지막 위치가 목표를 처음 넘은 직후, 정기 tick 전에 종료·일시정지하는 테스트 2건으로 완료·최장값·저장·이벤트 1회를 확인했다. 별도의 무조건 거리 확정은 추가하지 않았다.
- 신뢰할 수 있는 속도가 없으면 거리를 확정하지 않는다. 각 보류 표본은 `stopHoldMs`(현재 5초)가 지나면 다음 엔진 처리에서 폐기한다. 정상 속도가 돌아오면 새 거리는 다시 확정한다. 속도 없는 위치 표본이 계속 들어오는 경우와 느림 뒤 위치가 끊기는 경우를 추가 검증했다.
- 보류 거리는 이동으로 확정되기 전에는 체크포인트에 저장하지 않는다. 프로세스 종료 시 미확정 구간은 복구하지 않으며, 속도 결측 중에는 최근 최대 5초 분량(정상 1Hz 처리 기준)이 이에 해당한다. 별도로 마지막 성공한 체크포인트 이후 진행분도 복구되지 않는다(기본 저장 주기 10초, 저장 실패·프로세스 정지 시 더 길 수 있음). 거리 손실을 고정된 m 값으로 보장하지 않으며, 미확정 GPS 잡음으로 완료를 만드는 것보다 보수적으로 처리한다.
- 시간·거리의 조사는 실제 표시 문자열의 마지막 한글 받침으로 고른다. `0초`, `30초`, `7분 30초`, `5분`, `90분`, `1시간 30분`, `km` 형식을 테스트 2건으로 확인했다. 화면 배치·토큰은 바꾸지 않았다.
- tracking 전체 248건, 해당 모듈 ktlint·lint를 확인했다. 이후 속도 결측 테스트를 보강하고 관련 테스트 15건과 ktlint를 다시 확인했다. 실기기 검증은 추가로 실행하지 않았다.

```powershell
.\gradlew.bat :feature:tracking:testDebugUnitTest :feature:tracking:ktlintCheck :feature:tracking:lintDebug --continue --console=plain
.\gradlew.bat :feature:tracking:testDebugUnitTest --tests '*HoldDistanceSafetyTest' --tests '*RunObjectParticleTest' :feature:tracking:ktlintCheck --continue --console=plain
```

## 2026-11-12 멈춤·일시정지 때 남은 시간 초기화 제거와 버티기 쉬는 시간 제한(T224~T231)

- 규칙: 늘리기는 멈춤·일시정지·앱 공백에서 연속 구간을 끊지 않고 이동 시간을 이어 센다. 버티기는 끊지 않되 멈춤·일시정지가 30초 이어지면 자동 종료한다(멈춤 `STOP`, 일시정지 `PAUSE_TIMEOUT`). 여정 종류가 없는 이전 시작 조건은 종전대로 끊는다(FR-038·FR-044).
- 규칙 버전을 `tracking-3`으로 올렸고 시뮬레이터 시나리오 16개의 기준 버전을 같이 바꿨다. 종료 사유·저장 필드는 새로 만들지 않아 Room·서버 마이그레이션은 없다.
- 쉰 시간은 멈춤이 시작된 시각부터 센다. 멈춤 확정에 4~5초가 걸려 첫 안내는 남은 시간 25~26초에 나간다. 30초 직전에 출발하면 재개 확정(3초)을 기다리고 끝내지 않는다.
- 단위 테스트: `RestRuleTest` 12건, `RunEngineRestRuleTest` 10건, `RunScreenTest` 4건, `WearJourneyRunEngineTest` 4건, `WearRunControllerTest` 1건을 추가했다. 예전 규칙(멈추면 처음부터)을 전제한 기존 테스트 14건(`HoldDistanceSafetyTest` 5, `JourneyRunEngineTest` 3, `RunEngineGoalCueTest` 3, `WearJourneyRunEngineTest` 3)은 새 규칙으로 고쳤다.
- CI와 같은 명령으로 전체를 돌렸다. 코드 스타일·코치 문구(위반 0건), 단위 테스트 5,655건, lint, fakeDebug APK(app·wear), serverDebug 컴파일이 모두 통과했다.
- 에뮬레이터(galaxy_s24, fakeDebug): 화면 갤러리의 "늘리기 일시정지 · 이어 세기", "버티기 일시정지 · 18초 뒤 자동 종료", "버티기 멈춤 · 24초 뒤 자동 종료" 상태가 문구대로 보이는 것을 확인했다. 실제 달리기 재생(시뮬레이터 시나리오에서 러너를 멈춰 30초 뒤 종료), 음성·진동의 실기기 확인은 하지 않았다.
- 남은 차이: 종료 확인 카드의 "최고 연속" 칸과 위치 끊김 카드 문구는 늘리기에서도 "연속" 표현을 그대로 쓴다. 버티기의 30초를 넘는 앱 공백은 종료하지 않고 연속 구간만 새로 센다.

```powershell
.\gradlew.bat ktlintCheck checkCoachPhrases :core:domain:test :core:fixtures:test testFakeDebugUnitTest testDebugUnitTest --continue
.\gradlew.bat lintFakeDebug lintDebug :core:domain:lintJvm :core:fixtures:lintJvm :core:simulator:lintJvm :app:assembleFakeDebug :wear:assembleFakeDebug :app:compileServerDebugKotlin --continue
```

## 페이스 안내 선택·재안내 개선 (2026-11-13, S15P31E104-544)

- 범위: T232, `tracking-4`. 빠름·느림의 지속 상태 교정과 범위 복귀를 우선하고, 흔들림은 목표 범위 안으로 확정된 상태에서 안내한다. 실제 발화 기준으로 빠름·느림·흔들림은 60초, 일반 페이스 안내 사이와 다른 안내 뒤에는 20초 간격을 둔다. 두 값은 실기기 검증 후 조정할 초안이다.
- 요청·발화 결과를 runner의 엔진 스레드에서 연결했다. 만료·생략·재생 실패는 실제 발화로 세지 않으며 20초 후 조건을 다시 확인한다. 즉시 생략 결과와 늦게 도착한 실제 발화 결과도 처리한다. 첫 1km 안내와 범위 복귀 안내도 재생하지 못했으면 소모하지 않는다.
- 멈춤·일시정지·신호 공백 뒤 상태 확인 시간과 흔들림 창을 새로 쌓는다. 피로·과강도 신호가 열려 있는 동안과 닫힌 뒤 60초에는 가속 안내를 억제한다. 이전 버전의 진행 중 러닝은 기존 JSON 상태를 읽고 느림 안내 시각을 보수적으로 이관한다.
- 워치 단독은 음성 대신 진동 전달 시각을 같은 반복 기준에 반영한다. 새 음성 로그나 DB·API 필드를 만들지 않았다. 시뮬레이터 16종의 baseline 버전을 `tracking-4`로 맞췄고 기대 결과는 바꾸지 않았다.

| 검증 | 결과 |
| --- | --- |
| `core:domain` 추적·피로 코칭 테스트 | 133개 통과 |
| `feature:tracking` 전체 단위 테스트 | 306개 통과. 실제 큐 연동, 빠름 재안내, 재생 실패 후 최초 안내 재시도, 즉시 생략 결과, 구간·목표·카운트다운·TTS 회귀 포함 |
| `WearRunEngineTest` | 14개 통과 |
| 앱 `BuiltInScenarioTest` | 8개 테스트에서 내장 시나리오 16종의 기존 기대 결과 검증, 모두 통과 |
| 위 테스트 합계 | 461개, 실패·오류·생략 0개 |
| `core:domain`·`feature:tracking`·`wear` ktlint | 통과 |

실행 명령: `:core:domain:test --tests 'com.learnrun.core.domain.tracking.*' --tests 'com.learnrun.core.domain.fatigue.coaching.*'`, `:feature:tracking:testDebugUnitTest`, `:wear:testFakeDebugUnitTest --tests '*WearRunEngineTest*'`, `:app:testFakeDebugUnitTest --tests '*BuiltInScenarioTest'`. 각 모듈의 `ktlintCheck`도 실행했다.

실제 휴대폰·워치에서 달리며 음성과 진동의 빈도·자연스러움을 확인하지는 않았다. 이 작업에서 전체 앱 테스트·전체 Android lint·APK 조립은 실행하지 않았다. Jira 완료 처리는 dev 머지 이후에 한다.

### 초반 느림 안내 제한 제거 (2026-11-13, S15P31E104-544)

- 사용자 요청에 따라 느림 안내의 첫 3분 억제를 제거했다. 유효한 페이스가 느린 경계보다 5초/km 넘게 느린 상태로 15초 이어지면 러닝 시작 직후에도 안내한다. 피로·과강도 억제와 실제 발화 기준 20초 간격·60초 재안내는 유지한다.
- 코칭에서만 쓰던 이동 시간 인자와 초반 억제 설정을 제거했다. 아직 배포하지 않은 544의 `tracking-4` 변경에 포함한다.
- `PaceCoachTest` 18개·`PaceCoachDeliveryTest` 16개, `VoiceGuidanceIntegrationTest` 7개·`PaceGuidanceEngineTest` 1개가 통과했다. 시작 후 14·74·134초의 느림 안내 요청과 첫 110초 안의 실제 음성 큐 발화 2회를 검증했다.
- `core:domain`·`feature:tracking` ktlint와 `wear:compileFakeDebugKotlin`이 통과했다. APK 설치와 실기기 청취는 진행하지 않았다.

### MR !537 리뷰 반영 (2026-11-13, S15P31E104-544)

- 권장 5건을 코드와 대조했다. 큐의 재생 유효성 검사는 엔진이 발행한 불변 스냅샷만 읽게 바꾸고, 멈춤·신호 끊김·수동 일시정지·목표 달성·종료에서는 미재생 요청을 폐기한다. 워치 진동으로 처리하지 못하는 요청도 생략 처리한다.
- 결과 수신 지연을 `Spoken.at`으로 보정해 실제 발화부터 반복 간격을 센다. 음성 큐 통합 테스트도 엔진과 같은 가상 시계를 쓴다.
- 자동 일시정지는 기존에 제거된 상태다. 현재 사용하는 멈춤·신호 공백 경로를 보강했다. 결과 순서 관련 지적은 factory의 `limitedParallelism(1)`과 runner의 dispatcher 상속으로 이미 직렬 처리됨을 확인했고, 기존 동기 생략 테스트도 통과했다.
- 추가 회귀: 결과 없는 요청을 중단 때 폐기한 뒤 재출발 확정 직후 재안내, 별도 큐 스레드에서 음소거·신호 공백 확인, 늦게 받은 발화 결과의 60초 재안내 기준.
- 최종 검증: domain 추적·피로 코칭 135개, tracking 전체 308개, WearRunEngineTest 14개, BuiltInScenarioTest 8개(시나리오 16종), 합계 465개가 실패·오류·생략 없이 통과했다. domain·tracking·wear ktlint도 통과했다. 명령은 최초 544 검증과 같다.
- 실기기 테스트는 dev 머지 후 Jenkins APK로 진행한다. 이 검증에서 전체 앱 테스트·전체 Android lint·APK 조립은 실행하지 않았다.

### 추가 리뷰 보완 (2026-11-13, S15P31E104-544)

- spec의 예전 Q&A와 인수 시나리오 8번에 남은 느림 안내 "한 번" 표현을 시작 직후 안내·60초 재안내 기준으로 맞췄다.
- 엔진은 미처리 페이스 요청을 ticket별로 최근 16개까지 보관하고 결과 수신 때 제거한다. 새 요청 뒤 도착한 이전 발화도 원래 문구에 반영하고, 이전 요청의 생략 결과로 현재 요청을 닫지 않는다. 결과 유실로 보관 목록이 계속 늘어나지 않으며 DB·API 저장 구조는 바꾸지 않았다.
- 발화 결과 수신 순서가 바뀌어도 문구별·공통 안내 시각과 느림 복귀 상태를 과거로 되돌리지 않는다. 최초 안내 발화도 보존한다.
- 최신 dev를 병합한 상태에서 `:core:domain:test --tests 'com.learnrun.core.domain.tracking.PaceCoach*'` 38개와 `:feature:tracking:testDebugUnitTest` 311개, 총 349개가 실패·오류·생략 없이 통과했다. 두 모듈의 ktlint도 통과했다.
- 회귀 테스트 4개를 추가했다: 새 요청 뒤 도착한 이전 발화의 60초 제한·최초 안내 처리, 중단 전 생략 결과가 재출발 요청에 미치는 영향, 역순 발화 결과의 간격 보존, 복귀 뒤 과거 느림 결과 수신. 이번 보완에서는 워치·내장 시나리오 테스트와 APK 조립을 다시 실행하지 않았다.

## 제자리 흔들기 위치 멈춤 (2026-11-17, T234~T236, S15P31E104-427)

- 계기: !412 머지 뒤 실기기에서 서서 휴대폰만 흔들어도 페이스가 바뀐다는 보고. JVM 재현(2분 10km/h 달린 뒤 3분 서서 흔들기, 걸음 2보/초, 위치 ±2m, 정확도 8m)에서 흔들 때 Doppler 속도가 1.1~1.4km/h면 한 번도 멈추지 않아 이동 시간 +180초·평균 페이스 6:03→15:08, 1.1~3.6km/h면 거리 +230~382m·현재 페이스 20~40분대 표시였다.
- 바꾼 뒤 같은 재현: 1.1~1.4km/h는 6초에 멈춤·거리 +0m·이동 시간 +5초, 1.1~3.6km/h는 12초에 멈춤·거리 +2~6m·이동 시간 +11초, 멈춘 뒤 현재 페이스 없음. 매초 따로 ±2m인 잡음 모델이라 흔들림 거리는 실제보다 크게 나온다.
- 기준점 중심을 처음 3점 대신 반경 절반 안에 모인 점으로 잡는 방식도 비교했다. 멈춤 시작이 정확해지는 대신 같은 재현에서 17초에 멈추고 흔들림 거리가 12~18m로 늘어 쓰지 않았다. 지금 방식은 달리다 멈추면 멈춤 시작이 최대 1~2초 이를 수 있다.
- 검증: `:core:domain:test` 1911개(생략 1), `:feature:tracking:testDebugUnitTest` 342개, `:core:simulator:test` 149개, `:app:testFakeDebugUnitTest` 395개, `:wear:testFakeDebugUnitTest` 138개가 실패 없이 통과했다(`--rerun-tasks`). domain·tracking ktlint 통과. 시뮬레이터 시나리오 16종의 기대 결과는 규칙 버전 말고 바뀌지 않았다.
- 남은 일: T189 실기기 확인(흔들기 3분, 아주 느린 걷기, 보통 달리기)으로 15초·5m 값을 조정한다. Android lint·APK 조립은 MR Jenkins에서 확인한다.
