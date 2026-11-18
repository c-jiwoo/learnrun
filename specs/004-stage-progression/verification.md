> 과거 검증 이력: 아래 결과는 당시 구현 기준이다. 2026-11-05 인터벌 제거 이후의 요구사항이나 제거 완료 증거로 쓰지 않는다. 현재 기준은 각 spec.md를 따른다.

# 004 구현 검증 기록

## 2026-10-28: Phase 10 quickstart 1~4절 (T089·T090)

기준 코드는 `004-stage-progression/p10`(dev `9bc4ab33`에서 분기, T085~T089 커밋 포함)이고, 이후 최신 dev `ac920286`을 합쳐 다시 확인했다. 환경은 Windows, JDK 21, 저장소 Gradle wrapper 9.8.1, Docker Desktop 29.7.2, 에뮬레이터 `LearnRun_P10_API34`(API 34, 1080×2400)다. 실기기와 전체 CI 결과는 여기에 포함하지 않는다.

### 요약

| 절 | 결과 | 근거 |
| --- | --- | --- |
| 1. 규칙 엔진 단위 검증 | 통과 | `:core:domain:test` stage 594건, 실패·오류·건너뜀 0건. `StageReplayPropertyTest` 포함 |
| 2. 서버 규칙 일치 | 통과 | `server` `test --tests com.learnrun.stage.*` 139건(Testcontainers), 실패·오류·건너뜀 0건 |
| 3. 화면 시나리오 | 통과(일부는 자동 검증으로 대체) | 기기 수동 확인 + Room·화면 자동 검사. 행별 근거는 아래 표 |
| 4. 월요일·시간대 경계 | 통과(일부는 자동 검증으로 대체) | 기기 수동 확인 + `WeekBoundaryTest`·`WatchOnlyPrepareStartTest` |
| T089 성능 | dev 병합 전 통과, 병합 후 첫 화면 초과 | 병합 전 첫 화면 P90 54ms·report 반영 P90 76ms. 최신 dev(새 홈 화면) 병합 후 첫 화면 P90 384ms로 300ms 초과, report 반영 P90 326ms 통과. 아래 "최신 dev 병합 후" 참고 |

아래 1~4절과 T089 본문은 dev `9bc4ab33` 기준 결과다. 최신 dev를 합친 뒤 다시 확인한 결과는 맨 아래 "최신 dev 병합 후"에 따로 적었다.

### 1. 규칙 엔진 단위 검증

- `cleanTest` 뒤 다시 실행해 캐시 결과를 쓰지 않았다. `com.learnrun.core.domain.stage.*` 25개 클래스 594건 통과.
- quickstart 표의 케이스는 `shared/stage/stage-rule-cases.json` golden case로 phone(`StageRuleGoldenCaseTest`)과 서버가 같이 읽는다.
- 재현성(SC-005): `StageReplayPropertyTest`가 seed 고정 이벤트 열 1,000개를 두 번 적용해 최종 상태 100% 일치, 같은 판정을 끼워 넣어도 current가 더 오르지 않음을 확인했다(T085).

### 2. 서버 규칙 일치

- Docker Desktop을 켠 상태에서 `--rerun-tasks`로 실행했다. Testcontainers PostgreSQL 기준 12개 클래스 139건 통과.
- `StageRuleGoldenCaseTest` 66건(phone과 같은 golden case), `StageSyncIntegrationTest` 12건(`DUPLICATE`·`CONFLICT`, 교체 시작 번호 422 `STAGE_RULE_VIOLATION`, 주간 runId 합집합, `RUN_NOT_SYNCED`), `StageCanonicalSyncIntegrationTest` 5건, `StageApiContractTest` 1건(contracts/stage-api.yaml 대조), `StageMigrationEmbeddedPostgresTest` 5건을 포함한다.

### 3. 화면 시나리오

fakeDebug 앱의 debug 샘플 주입과 Clock 조작(T087)으로 확인했다. 샘플은 별도 테스트 공간에 저장되고, 확인 후 "세션 종료·복원"으로 원래 계정과 시계로 돌아오는 것까지 확인했다. 샘플을 넣은 뒤 앱을 열면 동의 문구 재확인 화면이 먼저 나오며, 동의 후 스테이지 화면으로 넘어간다.

- 기기 화면 검사: `StageHomeScreenTest` 17건, `RunSelectionPanelTest` 26건, 총 43건 통과(`:feature:stage:connectedDebugAndroidTest`, 같은 에뮬레이터).
- Room 연동 검사: `:core:data:testFakeDebugUnitTest` stage 24개 클래스 268건, `:app:testFakeDebugUnitTest`의 `StageCompletionIntegrationTest`·`StageDebugSessionTest` 12건 통과.

| 순서 | 결과 | 확인 방법·메모 |
| --- | --- | --- |
| 1 | 통과 | 기기. 잠금 화면 문구와 "측정 시작" → 첫 측정 안내 화면. 기록·설정 탭 열림 |
| 2 | 통과 | 기기. 현재 스테이지 5, 이어 달리는 시간, 이번 주 0/3, 다음 기록 유지 18분 |
| 3 | 통과 | 기기. 첫 러닝을 기록 도전으로 바꾸면 "도전 대상: 스테이지 6 · 20분" |
| 4 | 통과 | 기기. 현재 스테이지 6·2/3, 세 번째 기본 도전 스테이지 7 24분, 유지로 바꾸면 22분 |
| 5 | 자동 검증으로 대체 | 샘플 주입이 기존 상태에 이어 붙지 않아 기기에서 재현할 수 없다. `ExtraRunJudgementTest`의 네 번째·다섯 번째 도전 각각 승급 사례로 주당 제한 없음 확인 |
| 6 | 통과 | 기기. 낮은 스테이지 선택에서 스테이지 5 20분 선택, 현재 6 유지, 다시 들어오면 기본 스테이지 6 |
| 7 | 자동 검증으로 대체 | `ExtraRunJudgementPersistenceTest` "네 번째 도전 통과를 저장하면 관찰 중인 계획은 승급한 4대3과 다음 기록 유지를 내보낸다" |
| 8 | 자동 검증으로 대체 | `ExtraRunJudgementTest`·`ExtraRunJudgementPersistenceTest`의 재측정 제외 사례(완료 수·사다리·기존 기록 유지) |
| 9 | 통과 | 기기. 현재 스테이지 5, "판정 중", 시작 화면에서 유지·도전 모두 선택 가능 |
| 10 | 자동 검증으로 대체 | `StageCompletionIntegrationTest.delayedPass`. 실제 종료 → PENDING → 실제 report 저장 → 자동 승급(T088). T089 `reportReflection`도 같은 경로를 화면까지 측정 |
| 11 | 통과 | 기기. 인터벌을 켠 러닝을 기록 도전으로 바꾸면 인터벌 해제, 스테이지 6 22분, 돌아오면 다시 기본 선택 |
| 12 | 자동 검증으로 대체 | `RunSelectionPanelTest.defaultChallengeAllowsIntervalOnlyAfterChoosingMaintenance`, `intervalPickerKeepsKindAndLowerRecordPaceThenChallengeClearsInterval` |
| 13 | 자동 검증으로 대체 | `StageCompletionIntegrationTest.intervalCompletion`, `IntervalJudgementPersistenceTest`. 유지 1회 인정, 승급 없음 |
| 14 | 통과 | 기기(`STAGE_MAX_LADDER`). 현재 스테이지 30, "최고 스테이지에 도달했어요", 시작 화면 도전 자리에 "실력 재기", 유지·인터벌 선택 가능 |
| 15 | 통과 | 기기(`STAGE_LOWER_SELECTION`, 도달 2026-10-10 토요일). 10-19(세 번째 주)는 제안 없음, 10-26·11-02(네 번째 주 이후)는 "오늘은 낮은 스테이지로 달려 볼까요?" 표시, 다른 탭에 갔다 오면 다시 나오지 않음. 현재 스테이지 6 유지 |

### 4. 월요일·시간대 경계

| 조작 | 결과 | 확인 방법·메모 |
| --- | --- | --- |
| 2/3 상태에서 다음 월요일 00:00 | 통과 | 기기. 0/3, 현재 스테이지 6 유지 |
| 일요일 23:50 출발·월요일 00:20 종료 도전 통과 | 자동 검증으로 대체 | `WeekBoundaryTest` "일요일 출발 도전은 월요일 종료해도 지난주에 세고 판정 시각에 승급한다"(T086). debug 메뉴로는 러닝 시각을 정할 수 없다 |
| 수요일 주간 빈도 3→4 | 통과 | 기기. 수요일 저장 후 이번 주 0/3 유지, 다음 월요일 0/4. `WeekBoundaryTest`도 통과 |
| Asia/Seoul → America/Los_Angeles | 통과 | 기기. 월요일 0/3에서 LA로 바꾸면 이전 주 2/3이 다시 표시되고 저장된 run의 소속 주는 그대로 |
| `STAGE_GOAL_CHANGE_IMMEDIATE` | 통과 | 기기. 현재 스테이지 7 달리는 거리 3.1km, 이번 주 2/3 유지. 교체 이력 사유 GOAL_CHANGE는 `StageReplacementPrepareTest`(§1 실행분)로 확인 |
| RESERVED 재측정 예약 + WATCH 출발 | 자동 검증으로 대체 | `WatchOnlyPrepareStartTest`의 WATCH 교체 적용, 같은 draft 재전달 시 교체 이력·outbox 증가 없음 |

### T089: 화면 반영 시간

- `StageBenchmark`(Macrobenchmark, release 파생 `serverBenchmark` 앱)가 별도 Room 파일에 고정 fixture를 넣고 실제 `ObserveTodayRunPlan` → `StageHomeViewModel` → `StageHomeScreen` 경로를 10회씩 잰다. fixture 준비와 Activity 시작은 측정 구간 밖이다.
  - 첫 화면: "열기" 클릭 직전부터 READY 값이 그려진 프레임의 commit까지. 300ms 기준.
  - report 반영: 실제 `FinalReportWriterImpl.write` 호출 직전부터 승급·주간 인정 값이 그려진 프레임의 commit까지. 트랜잭션 시간을 포함한 보수적인 상한이다. 1초 기준.
- 결과(에뮬레이터, 호스트 GPU):
  - 첫 화면 `[46, 50, 54, 91, 49, 51, 45, 49, 49, 50]`ms, 중앙값 49, P90 54.
  - report 반영 `[59, 61, 67, 63, 58, 61, 76, 59, 62, 80]`ms, 중앙값 61, P90 76.
- 처음에는 소프트웨어 렌더링(SwiftShader) 에뮬레이터에서 첫 화면 P90 326~400ms로 기준을 넘었다. 구간을 나눠 보니 Room 조회부터 ViewModel 방출까지는 16~49ms였고, 나머지는 그리기 이후 프레임 commit까지 걸린 소프트웨어 GPU 시간이었다. 쿼리·인덱스가 병목이 아니어서 `stage/room/` 코드는 바꾸지 않았다. 호스트 GPU로 다시 띄운 에뮬레이터에서는 조회→방출 14~19ms, 첫 화면 45~91ms였다.
- 실기기 측정은 하지 않았다.

### 실행 명령

android 디렉터리:

```text
gradlew.bat :core:domain:cleanTest :core:domain:test --tests com.learnrun.core.domain.stage.*
  :core:data:cleanTestFakeDebugUnitTest :core:data:testFakeDebugUnitTest --tests com.learnrun.core.data.stage.*
  :app:cleanTestFakeDebugUnitTest :app:testFakeDebugUnitTest
  --tests com.learnrun.app.stage.* --tests com.learnrun.app.debug.StageDebugSessionTest
  :app:assembleFakeDebug --continue
gradlew.bat :feature:stage:connectedDebugAndroidTest
gradlew.bat :app:compileServerBenchmarkKotlin :benchmark:compileBenchmarkKotlin :app:ktlintCheck :benchmark:ktlintCheck
gradlew.bat :app:assembleServerBenchmark :benchmark:assembleBenchmark
adb shell am instrument -w -r -e class com.learnrun.benchmark.StageBenchmark
  -e androidx.benchmark.suppressErrors EMULATOR com.learnrun.benchmark/androidx.test.runner.AndroidJUnitRunner
```

server 디렉터리:

```text
gradlew.bat test --tests com.learnrun.stage.* --rerun-tasks
```

### 최신 dev 병합 후 (dev `ac920286`)

dev에 새 홈 화면(디오라마 섬 지도, !243)이 들어와 `feature/stage` 화면 코드가 크게 바뀌었다. 이 브랜치는 `feature/stage`를 바꾸지 않는다(dev와 차이 없음).

- 1절 594건, Room 연동 268건, 앱 연동 12건, `:feature:stage:testDebugUnitTest` 14건, 2절 서버 139건 모두 다시 통과. ktlint 통과.
- 기기: fakeDebug에서 `STAGE_SECOND_RUN_CHALLENGE_PASS`를 넣으면 새 홈에 현재 스테이지 6 22분, 스테이지 7 "오늘 추천" 기록 도전 24분이 나오고, 현재 스테이지 시트에 "이번 주 2회 완료, 목표 3회", 세 번째 스테이지 7 기록 도전 추천이 나온다. 세션 종료 후 원래 계정으로 복원.
- `:feature:stage:connectedDebugAndroidTest`: 35건 중 8건 실패(`StageHomeScreenTest` 6건, `RunSelectionPanelTest` 2건). 새 홈에서 태그 위치·구성이 바뀐 것이 원인이고, dev 자체의 `feature/stage`와 같은 코드이므로 이 브랜치에서 생긴 실패가 아니다. T091로 남긴다.
- T089: 새 홈은 주간 진행·다음 러닝을 하단 시트로 옮겨서 benchmark의 화면 필드 확인을 홈 첫 화면에 있는 `stage_current_stage`·`stage_axis`·`stage_current_goal`로 바꿨다. 주간·다음 러닝 값은 Activity의 계획 검사에서 그대로 확인한다.
  - 첫 화면 `[272, 276, 286, 356, 384, 232, 295, 422, 275, 383]`ms, 중앙값 286, P90 384. **300ms 초과.**
  - report 반영 `[326, 315, 308, 375, 308, 314, 315, 271, 314, 313]`ms, 중앙값 314, P90 326. 1초 기준 통과.
  - 리뷰 반영 뒤 같은 조건으로 다시 잰 값은 첫 화면 중앙값 453·P90 642, report 반영 중앙값 450·P90 530이다. 호스트 부하에 따라 편차가 크며, 첫 화면 초과·report 반영 통과라는 결과는 같다.
  - 구간을 나눠 보면 Room 조회→ViewModel 방출은 18~88ms로 병합 전과 같은 수준이다. 측정 구간의 프레임 수가 병합 전 2~3개에서 37~46개로 늘었고, 첫 프레임 CPU 시간이 270~350ms, 이후 프레임도 50ms 안팎으로 계속 다시 그린다. 새 홈 화면의 구성·그리기 비용이며 쿼리·인덱스 문제가 아니어서 T089 범위(쿼리·인덱스 조정)에서는 바꿀 것이 없다. 300ms 기준은 낮추지 않았고, 새 홈 화면 성능 개선은 T091로 남긴다.

### T091 실기기 측정 (2026-10-30)

- 기기: Galaxy S24+(SM-S926N), Android 17(API 37), 충전 중. 기준 `origin/dev` `d7e722f6`(T091 홈 개선·화면 테스트 정비·baseline profile 포함). serverBenchmark 앱과 `:benchmark`를 `am instrument`로 실행했다(10:20~10:22 KST).
- 처음 실행은 0건이었다. `StageBenchmarkActivity`의 "스테이지 열기" 버튼이 상태 표시줄 아래에 그려져 실기기에서 터치가 시스템으로 갔다. 측정 화면이 시스템 바를 피해 그리게 고친 뒤 다시 쟀다.
- `StageBenchmark.firstFrame`: `[94, 93, 101, 106, 108, 102, 101, 101, 87, 103]`ms, 중앙값 101, P90 106. **300ms 통과.**
- `StageBenchmark.reportReflection`: `[81, 82, 105, 91, 75, 87, 76, 81, 83, 81]`ms, 중앙값 81, P90 91. 1초 통과.
- `:feature:stage:connectedDebugAndroidTest`: 이 기기에서는 45건 중 43건이 테스트 시작 전에 `NoSuchMethodException: android.hardware.input.InputManager.getInstance`로 멈췄다. Espresso가 Android 17에서 없어진 API를 불러서이며 화면 단언까지 가지 못했다. 아래 "T091 화면 테스트" 절에서 API 36 에뮬레이터로 다시 돌려 통과했다. 이 실행의 "45건"은 실행 보고에 찍힌 수이고, androidTest의 `@Test`는 43개다. 차이 2건이 어디서 왔는지는 확인하지 못했다.

### T091 화면 테스트 (2026-10-30)

- 에뮬레이터: Galaxy S25+ 설정, Android 16(API 36) `google_apis_playstore` x86_64, `-gpu host`, 애니메이션 배율 0. 기준 `origin/dev` `8219ab8e`(!337 포함).
- `:feature:stage:assembleDebugAndroidTest`로 만든 테스트 APK를 `am instrument`로 실행했다(17:02~17:06 KST).
- 결과: `OK (43 tests)`, 190초. `StageHomeScreenTest`·`RunSelectionPanelTest`를 포함한 `feature/stage` androidTest 43건이 모두 통과했다.
- 실기기 첫 프레임(위 절)과 이 결과로 T091을 끝냈다.

### 남은 것

- 5절 SC-006(4주 승급률)은 운영 데이터 집계로 측정하며 앱 테스트 범위가 아니다.

### T227 홈 여정 시작 안내 제거 (S15P31E104-653, 2026-11-17)

- `origin/dev` `ed174905c` 기준. `HomeCardKind.FIRST`와 전용 문구·표시용 XP 상수를 제거했다. 첫 단계는 기본 "오늘 추천"을 사용한다. 안내 카드와 복원 아이콘은 생성되지 않으며 기존 스테이지 선택 → "이 스테이지로 달리기" 시작 방식은 유지한다.
- 004 US1·FR-004·SC-001과 화면 문서를 맞췄다. 완료 수/N은 011 FR-009의 기록 탭 상단에서 확인한다. 주간 목표 달성·새 지형·정상·다음 목표 안내, 여정 생성·승급·주간 횟수·XP 계산, DB/API 계약은 변경하지 않았다.
- `:feature:stage:testDebugUnitTest`: 42개 통과. `:feature:stage:ktlintCheck`와 `:feature:stage:assembleDebugAndroidTest` 통과.
- Android 15 `learnrun_api35` 에뮬레이터: 관련 UI 테스트 4개 통과(최초 실행 3개 통과, 테스트의 불필요한 스크롤 요청을 수정한 뒤 나머지 1개 재실행 통과). 첫 여정 카드·아이콘 부재와 기존 러닝 시작, 주간 목표 카드 접기·복원 및 첫 여정으로 전환 시 아이콘 제거, 첫 단계의 다음 목표 카드 유지, 기존 다음 목표 카드·시트 시작 동작을 확인했다.
- Galaxy S24+ Android 17에서는 Espresso 초기화가 `InputManager.getInstance()`의 `NoSuchMethodException`으로 실패해 UI 검증을 진행하지 못했다. 검증을 위해 앱 의존성은 바꾸지 않았다. 휴대폰의 서비스 APK는 이번 검증으로 업데이트하지 않았다.
- Figma 192:2는 접근 권한 오류로 원본을 열지 못했다. 새 디자인 요소 없이 사용자 결정과 기존 코드·스펙을 기준으로 제거했다.

### T229 Jenkins #1191 앱 테스트 실패 수정 (S15P31E104-653, 2026-11-17)

- `:app:testFakeDebugUnitTest`에서 실패한 두 테스트는 제거된 첫 여정 카드를 여전히 전제로 했다. `FirstJourneyHomeCardTest`를 첫 카드·복원 아이콘 부재와 기존 스테이지 시트 출발 준비 검증으로 바꿨다. `StageHomeCardToggleTest`의 접기·복원 검사는 유지되는 주간 목표 카드를 사용한다.
- 최신 dev `e627358c8`을 병합하면서 첫 카드 문구 변경과의 충돌을 해결했다. 첫 카드 제거는 유지하고, 다른 카드·새 접기 애니메이션·조사 처리 등의 dev 변경은 유지했다. 새 접기 애니메이션 테스트도 주간 목표 카드로 검증하도록 맞췄다.
- 관련 테스트 3개 통과 후 `:app:testFakeDebugUnitTest` 전체 395개와 `:feature:stage:testDebugUnitTest` 44개 통과(실패·오류·건너뜀 0). `:app:ktlintCheck`, `:feature:stage:ktlintCheck`, `:feature:stage:lintDebug`, `git diff --check` 통과.
- 666 문구 제거 변경은 별도 stash·패치에 보존했으며 이 수정에 포함하지 않았다. Jenkins 서버·파이프라인 설정은 변경하지 않았다.

### T228 섬 상태 문구 간소화 (S15P31E104-666, 2026-11-17)

- 최신 dev `aeb5c527b`에서 별도 `fix/S15P31E104-666` 브랜치를 만들었다. 653 카드 제거 변경과 분리했다.
- 홈·전체 여정 지도 이름표에서 "현재"와 목표 앞 "기록 도전" 문구만 제거했다. 목표 계산·상세 시트·상태별 색상·마스코트·잠금·접근성 설명은 변경하지 않았다.
- `:feature:stage:compileDebugKotlin`, `:feature:stage:lintDebug`, `:feature:stage:ktlintCheck`, `git diff --check` 통과. 문구만 바꾸는 작업이므로 별도 테스트를 추가하지 않았다.
- 사용자 확인용으로 653 카드 제거 변경을 임시로 함께 적용해 `:app:assembleServerDebug`를 빌드하고, Galaxy S24+(SM-S926N)에 기존 서명·지도 설정으로 덮어썼다(2026-11-17 09:57:53). 최초 설치 시각은 유지되며 사용자 화면 확인은 대기 중이다. 빌드 후 임시 변경을 걷어내 666 브랜치에는 문구 제거만 남겼고, 빌드 전후 원본 패치의 SHA-256이 같은지 확인했다.
- Figma 192:2 디자인 컨텍스트·191:2 스크린샷은 접근 권한 오류로 확인하지 못했다. 사용자가 지정한 기존 문구만 제거했다.
- MR 준비 시 최신 dev `318c9f7bb`(653 머지 포함)을 병합했다. 현재 단계 목표 둘째 줄을 생략하는 dev 동작은 보존했고, 기존 문구를 기대하던 `NavigationShellTest`·`StageLowerSelectionNavigationTest`의 기대값을 맞췄다. `:app:testFakeDebugUnitTest` 395개, `:feature:stage:testDebugUnitTest` 44개 통과(실패·오류·건너뜀 0). `:app:ktlintCheck`, `:feature:stage:ktlintCheck`, `:feature:stage:lintDebug`, `git diff --check` 통과.
