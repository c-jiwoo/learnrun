# 011 구현 검증 기록

## 2026-10-27: 남은 실제 port 연결 확인

이 기록은 Phase 3·5의 잔여 연동과 Phase 10 T096의 일부를 확인한 결과다. 전체 Phase 10이나 T103의 quickstart 명령 네 개를 완료했다는 뜻은 아니다.

### T031: 실제 보상 헤더

- 012의 !153에서 연결한 `EngagementRecordsModule.recordsRewardSource`가 실제 `XpRepository.observeTotal`·`StreakRepository.observe`를 읽는다. `MainActivity`와 `LearnRunNavHost`를 거쳐 011 헤더로 전달하며, 주간 완료 수/N은 004 안내를 사용한다.
- 새 계산이나 임시 보상 값을 추가하지 않았다. 기존 `EngagementRecordsRewardsTest` 2건과 `RecordsListDetailTest` 15건을 실행해 보상 전달·로그아웃·헤더 표시·주간 초과 달성 표시 등 기존 정상 흐름을 확인했다. 실패·오류·건너뜀은 모두 0건이다.
- 아래 후속 항목과 함께 실행한 로컬 검증이며, 실기기·전체 CI 결과를 뜻하지 않는다.

### T032: 상세 XP와 그래프 연결

- 상세 조회에 필요한 `RecordXpReader`의 실제 binding이 없어 저장된 XP도 결측으로 표시되던 경로를 보완했다. app provider가 012 `XpRepository.observeRunAward`의 저장된 사유·금액을 그대로 전달한다. 적립 없음은 null을 유지하고 후속 보충도 관찰한다. 보상 지급·판정·run 원본은 수정하지 않는다.
- 새 `EngagementRecordsXpIntegrationTest` 2건은 실제 Room → `XpAwardStore` → `DefaultXpRepository` → app provider → 상세 조회의 초기 결측·적립·보충·원본 보존과, 활성 조회 중 계정 전환·로그아웃 격리를 확인한다. 새 규칙이나 허용·거절 조건을 추가한 작업은 아니다.
- 009 !210·!211의 지표 화면 연결은 이미 존재한다. 새 `RecordsGraphIntegrationTest` 1건은 실제 `LearnRunNavHost`의 상세 버튼 → `ReportRoutes.METRICS`의 같은 runId → 뒤로 가기 → 같은 상세·열람 출처를 확인한다. 지표 화면 본문은 가벼운 콜백을 사용하므로 전체 009 차트 렌더링 검증은 아니다.
- 011 FR-036과 012 run별 XP 조회 계약을 실제 저장소·소비 경로와 대조했다. 기존 `RecordDetailAssemblerTest` 10건도 함께 통과했다.

### T046: 현행 성장 조회와 과거 호환의 분리

- 현재 001 `MeasurementResult`와 Room `MeasurementResultEntity`의 `configuration`·`sustainedMs`는 필수다. `GrowthReader`는 실제 `StageDao` 측정·사다리 이력과 run을 읽는다. 현행 Room 경로의 `GrowthReaderTest` 4건과 `GrowthSeriesBuilderTest` 14건을 실행했다.
- 2026-10-27 사용자 승인으로 현행 계약 조회를 T046 완료 범위로 분리했다. `MISSING_INFO` Golden 사례는 순수 계산에서 결측을 0이나 다른 값으로 메우지 않는 회귀 증거이며, 실제 과거 null 저장 형식을 읽은 증거는 아니다.
- 과거 결측 측정의 실제 저장소 호환은 **후속 범위로 보류, 미구현·미검증**이다. 001 계약·schema·데이터는 바꾸지 않았고 FR-012의 조건부 결측 표시도 유지한다.

### 실행·증거 범위

- 환경: Windows, JDK 21, 저장소 Gradle wrapper 9.8.1, Robolectric SDK 36. 검증 기준은 `8480bd4158724c854c97408c89af79183010a552`에서 분기한 코드다.
- 저장소 `:app:ktlintFormat`으로 변경 Kotlin 파일을 정리한 뒤 아래 명령을 실행했다. 단위·Room·Compose 테스트 **48건, 실패·오류·건너뜀 0건**, `compileServerDebugKotlin`·`ktlintCheck` 통과다.

```text
gradlew.bat :app:testFakeDebugUnitTest
  --tests *EngagementRecordsXpIntegrationTest*
  --tests *EngagementRecordsRewardsTest*
  --tests *RecordsGraphIntegrationTest*
  :feature:records:testDebugUnitTest --tests *RecordsListDetailTest*
  :core:data:testFakeDebugUnitTest
  --tests *RecordDetailAssemblerTest* --tests *GrowthReaderTest*
  :core:domain:test --tests *GrowthSeriesBuilderTest*
  :app:compileServerDebugKotlin :app:ktlintCheck
  --continue --max-workers=3 --no-daemon --console=plain
```

- 독립 리뷰는 동일 코드의 실행 로그·XML과 실제 생성된 Hilt binding, 소유 spec·호출 경로를 확인했고 필수 지적은 없었다. 리뷰어가 Gradle을 다시 실행한 것은 아니다.
- 로컬 하네스의 검증·리뷰 코드 해시를 내보낼 세 Kotlin 파일과 대조해 일치를 확인했다. 이 문서는 제품 저장소 밖 하네스의 상태·실행 기록을 포함하지 않는다.
- 전체 CI·Android lint 전체·실기기·서버 통합·사용자 테스트는 실행하지 않았다. T096은 이번 연결 범위만 확인했고, T097~T103을 완료 처리하지 않는다. 기존 선행 MR의 통합과 CI는 담당 세션에서 이어서 확인한다.

## 2026-10-27: Phase 10 후속 검증

### T102: 사용자 테스트 진입점

- `app/src/fakeDebug`의 **나의 기록 테스트** 런처가 기존 `RecordsListRoute`와 `LearnRunTheme`을 사용한다. 고정 `WEEK_4_OF_3`의 run·stage·주간 안내를 별도 메모리 Room에 저장하고 실제 조회로 헤더·요약을 채운다. 런처에 정답을 미리 쓰지 않는다.
- `:records_debug` 전용 프로세스의 Application 생성만 분리했다. 같은 fakeDebug의 일반 실행은 기존 Application 생성으로 위임한다. `RecordsDebugEntryTest`는 manifest 등록·프로세스·factory의 두 분기와 실제 헤더·요약 표시를 검사한다. 실제 기기의 프로세스 실행은 아직 검증하지 않았다.
- 필요한 Room은 기존 고정 버전 2.8.5를 `fakeDebugImplementation`에만 추가했다. 조합 variant의 구성을 먼저 등록하고 저장소 Gradle로 app 잠금 정보만 갱신했다. 의존성 버전 업그레이드는 없다.
- `RecordsDebugEntryTest` 1건과 기존 `RecordsListDetailTest`·`WeeklySummaryTest`·`GrowthScreenTest`·`CumulativeDistanceCardTest` 34건, **총 35건 통과, 실패·오류·건너뜀 0건**. `:app:compileServerDebugKotlin`, `:app:processServerReleaseMainManifest`, `:app:ktlintCheck`와 생성된 serverRelease manifest에서 진입점 부재 확인도 통과했다.
- 동일 코드의 독립 리뷰는 필수 지적 없이 통과했다. 하네스 승인 export와 로컬 반영 파일의 해시가 일치한다. 처음 실패한 컴파일·설정 실행은 완료 근거로 사용하지 않았다.
- 실행 명령(android 디렉터리, JDK 21·저장소 wrapper 9.8.1):

```text
gradlew.bat :app:testFakeDebugUnitTest --tests *RecordsDebugEntryTest*
  :feature:records:testDebugUnitTest --tests *RecordsListDetailTest*
  --tests *WeeklySummaryTest* --tests *GrowthScreenTest* --tests *CumulativeDistanceCardTest*
  :app:compileServerDebugKotlin :app:processServerReleaseMainManifest :app:ktlintCheck
  --continue --max-workers=2 --no-daemon --console=plain
```

- SC-005의 5명 이상 사용자 테스트·응답 시간 측정은 **미실시**다. 진입점 준비 완료를 사용성 기준 통과나 T103 전체 검증 완료로 보지 않는다.

### T101: 문구·차트 접근성 점검

- `RecordText`·목록·상세에서 spec 문구 네 종류를 확인했다. 요약은 단위를 포함한 `BarChart` 설명을, 성장세는 날짜·값·계열을 구분하는 `LineChart` 설명을 공용 `ChartFrame` semantics에 전달한다. 정적 화면 문구에 의료·영양 진단이나 익명 처리 주장은 없다.
- 선행 !196의 체중 화면·리소스도 읽기 전용으로 대조했다. 칼로리의 추정·기본 체중 근거, 출처 구분·단위·일별 차트 설명, 확정된 체중 변화 안내가 있다. 확인한 `6509b136` 이후 최종 원격 `9c37ff3695ef96e22ed61f850d41365e7fcfbc5e`에서도 해당 두 파일은 동일하다. 이를 확인하려고 선행 브랜치를 로컬에 병합하거나 CI를 다시 실행하지 않았다.
- 수정할 문구가 없어 문자열 일괄 이동이나 상수 반복 테스트를 추가하지 않았다. 위 35건에 포함된 기존 목록/상세·요약·성장·누적 거리 화면 회귀를 사용했다. 체중 화면의 최종 통합·기기 확인이나 동적 AI 문장의 검증까지 수행했다는 뜻은 아니다.

### T096: 실제 port 연결과 비동기 축하

- 004 주간 안내, 003 미완료 측정·선택 경로, 009 카드·체감 강도·지표·거리 측정, 010 피드백은 실제 구현을 읽는 경로를 확인했다. fixture의 fake와 화면 뼈대용 optional 분기는 테스트에 남기고 실제 앱에서는 실제 binding을 사용한다.
- 남아 있던 009의 빈 이정표 provider와 별도 runtime interface·모델을 제거했다. 이전 import 위치의 typealias는 공유 `core/domain/records` 타입을 가리키며, Hilt도 같은 port를 사용한다. 카드에는 `ComparisonPhraseFormatter`가 만든 `displayValue`를 그대로 저장한다.
- 첫 조회 뒤 완료 이벤트 처리나 짧은 기록 보관으로 이정표가 생기면 축하가 누락되던 경로를 고쳤다. 열린 결과 화면은 후속 방출도 관찰하고, 이미 표시한 배너·축하 이력의 멱등성과 RECORDS 재열람 제외를 유지한다. 임의 지연·polling·새 테이블은 추가하지 않았다.
- 기존·보강한 009 `CelebrationTest`·`ResultViewModelTest`·`RecommendationTest`·`RecordCardScreenTest` **68건 통과**. `compileDebugAndroidTestKotlin`과 report ktlint도 통과했다. report 잠금파일은 기존 dependency 좌표·버전은 유지하고 기기 테스트 구성의 누락된 소속만 보완했다.
- 코드·로그·XML을 대조한 독립 리뷰에서 필수 지적은 없다. 앞선 검증용 clone에는 !216의 XP binding이 없어 T096 일부로 판정했다. 최종 로컬 대상에는 !216의 승인된 `4587c2fd`를 포함했고, 그 실제 XP 조회와 이번 연결을 함께 컴파일·테스트했다. 이 최종 조합을 근거로 T096을 완료 체크한다. 원격 선행 MR이 병합됐다는 뜻은 아니다.

### T097: 결과 화면과 011 저장소 연동

- app의 실제 `reportGraph` 결과 화면 wrapper에서 로그인한 계정·유효 runId에 `markSeen(RESULT_SCREEN)`을 호출한다. placeholder·잘못된 UUID·로그아웃에서는 쓰지 않고, 재진입은 기존 열람 행을 유지한다.
- `RecordsReportIntegrationTest` 2건은 실제 NavHost·Room 열람 표시와 실제 이정표 저장소 → 009 축하·카드 ViewModel → 카드 저장의 연결을 검사한다. formatter 문장과 저장 카드 문장이 같고, 축하 시각·outbox는 중복되지 않는다. 비동기 조회는 main 큐를 진행시켜 기다리며 단언을 제거하거나 product 동작을 바꾸지 않았다.
- 위 2건과 기존 app 내비게이션 9건, **총 11건 통과**. 결과 route의 본문은 가벼운 콜백을 사용하므로 전체 결과 화면·실기기 E2E를 검증했다고 보지 않는다. 새 테스트를 계획의 androidTest 경로에 중복 생성하지 않고 기존 Robolectric app 테스트 위치를 사용했다.

### T098: 기존 실제 복원·워치 회귀의 완료 반영

- `RunCompletedSubscriberTest` 5건과 `DistanceMilestoneRepositoryTest` 9건을 재사용했다. 실제 001 `RunRepositoryImpl`의 완료·복원 알림과 영속 출처, 재시작 복구를 통해 RESTORE 열람·새 결과 제외, 복원 이정표 0건, LOCAL_FINISH/WATCH_TRANSFER 평가, 중복·계정 격리를 확인했다.
- 14건 모두 실패·오류·건너뜀 없이 통과했다. 명세에 예시로 적힌 별도 파일을 만들기 위해 같은 검사를 복제하지 않았고 tasks 경로를 실제 파일에 맞췄다. HTTP 전체 복원이나 실제 워치 기기 전송을 끝까지 실행한 E2E와는 구분한다.

### T100: 과거 기록 불변성

- 실제 Room의 `RecordsImmutabilityTest`는 현재 체중을 실제 체중 저장소로 바꾸고 프로필의 축·목표 상태, 현재 스테이지·사다리와 조회 시간대를 바꾼 뒤에도 기존 run의 시작 조건·목표·소속 날짜/주·칼로리와 조회 결과가 보존됨을 확인한다.
- 기존 `WeeklySummaryDaoTest`의 지연 워치·재전송·같은 시각 다른 id·가중 평균 Golden, `DistanceMilestoneRepositoryTest`의 원본 보존·중복 축하/outbox, `RecordDetailAssemblerTest`를 함께 사용한다. 새 임시 대역의 Kotlin inline 인자 메서드 처리 오류는 테스트에서 고쳤고 제품 피드백 API를 바꾸지 않았다.
- core:data의 위 묶음과 복원 회귀를 합쳐 **39건 통과**했다. 앞서 실패한 실행을 이 코드의 통과 근거로 쓰지 않았다.

### 최종 조합과 남은 범위

- 연동 checkpoint는 app 11건·report 68건·core:data 39건, 총 118건 통과했다. debug checkpoint의 35건과 각각 동일 코드 해시의 독립 리뷰를 확인했다. 두 승인 export의 파일 해시가 최종 로컬 대상과 일치한다.
- !216의 승인된 XP 연결과 두 후속 결과를 합친 로컬 대상에서 app의 `EngagementRecordsXpIntegrationTest` 2건·`RecordsGraphIntegrationTest` 1건·`RecordsReportIntegrationTest` 2건·`RecordsDebugEntryTest` 1건, **6건을 추가 실행해 통과**했다. `:app:compileServerDebugKotlin`·`:app:ktlintCheck`도 통과했고 실행 중 source 변경은 없었다. 이전 checkpoint의 결과로 새 조합의 통과를 대신하지 않았다.
- 최종 추가 명령(android 디렉터리):

```text
gradlew.bat :app:testFakeDebugUnitTest --tests *RecordsReportIntegrationTest*
  --tests *RecordsDebugEntryTest* --tests *EngagementRecordsXpIntegrationTest*
  --tests *RecordsGraphIntegrationTest* :app:compileServerDebugKotlin :app:ktlintCheck
  --max-workers=2 --no-daemon --console=plain
```

- **T099·T103은 미완료**다. 선행 !196·!203의 통합 뒤 실제 체중 입력 경로와 네 범주 전체 실행을 마무리해야 한다. 002 계약에서 후속 체중 목표 제공을 조건으로 둔 GOAL_CHANGE 경로도 현재 지원 범위와 대조해야 하며, 이를 위해 P2 체중 목표를 임의로 새로 구현하지 않았다.
- 전체 CI·전체 Android lint·실기기 프로세스/워치·서버 통합·성능·SC-005 사용자 테스트는 이번 후속의 완료 근거에 포함하지 않았다. T046 과거 결측 DB 호환은 승인된 보류를 유지한다. Phase 10/Jira227 전체 완료나 원격 병합을 뜻하지 않는다.


## 2026-10-27: T099 현행 체중 연동 완료

- 기준은 최신 dev `acd0f151`에 앞선 Phase 10 후속 여섯 커밋을 합친 `287fb5e9`다. !196·!203·!216이 병합된 조합에서 002·011·013의 관련 계약과 실제 호출 경로만 대조했다.
- 002 FR-004·FR-010 및 Android 계약은 P1에 체중 목표를 노출하지 않으며 후속 체중 목표를 조건으로 둔다. 현재 `OnboardingRepositoryImpl`의 WEIGHT 초안 저장은 지원하지만 완료는 `GOAL_AXIS_UNAVAILABLE`로 거절한다. `GoalSettingsRepository`의 체중 인자·실제 GOAL_CHANGE UI 연결은 002 T079에 남아 있다. 이를 새로 구현하거나 완료됐다고 간주하지 않았다. T099 설명과 실제 테스트 위치를 이 현행 범위에 맞췄다.
- `WeightGoalSaveTest`의 기존 ONBOARDING 1회 호출·트랜잭션·직접 currentWeight patch 없음·러닝 목표 체중 불필요·실제 동시 저장 회귀를 유지했다. 실제 011 저장 성공 뒤 `onboarding_progress` UPDATE 실패를 주입하는 사례 하나를 더해 기존 프로필·진행·체중 원본·outbox가 모두 보존됨을 확인했다.
- `HealthWeightImportCoordinatorTest`의 기존 두 사례에 실제 `WeightTrendReader`를 연결했다. 013 가져오기 → 011 Room → 날짜·값·출처별 추이와 현재 체중 반영, 같은 날 직접 입력 대표값과 두 원본 보존을 확인했다. 중복 수신·실패 시 token 유지·재시도는 기존 사례를 재사용했다. 실제 Health Connect 제공자를 기기에서 읽은 검증은 아니다.
- `WeightRecordRepositoryTest`는 ONBOARDING·GOAL_CHANGE·RECORDS 입구와 원자성·범위·중복을 검증한다. GOAL_CHANGE 저장 입구 통과를 실제 002 목표 변경 화면 연동 통과로 바꾸어 해석하지 않는다.
- 011의 트랜잭션 설명은 002 목표·진행 저장의 바깥 트랜잭션에 참여하는 실제 계약을 명시했다. 현재 체중의 쓰기 소유자는 계속 011이고, 새 저장 방식이나 제품 규칙은 추가하지 않았다.

```text
gradlew.bat :core:data:testFakeDebugUnitTest
  --tests *WeightGoalSaveTest* --tests *OnboardingCompleteTest*
  --tests *HealthWeightImportCoordinatorTest* --tests *WeightRecordRepositoryTest*
  --tests *WeightTrendReaderTest* :core:data:ktlintCheck
  --max-workers=2 --no-daemon --console=plain
```

| 검사 | 통과 | 실패·오류·건너뜀 |
| --- | ---: | --- |
| WeightGoalSaveTest | 7 | 0 / 0 / 0 |
| OnboardingCompleteTest | 8 | 0 / 0 / 0 |
| HealthWeightImportCoordinatorTest | 7 | 0 / 0 / 0 |
| WeightRecordRepositoryTest | 16 | 0 / 0 / 0 |
| WeightTrendReaderTest | 2 | 0 / 0 / 0 |
| 합계 | 40 | 0 / 0 / 0 |

- 저장소 formatter 뒤 같은 코드에서 위 검사를 실행했다. 독립 리뷰는 실제 소유 계약·호출 순서·로그와 XML을 대조해 필수 지적 없이 통과했다. 리뷰어가 Gradle을 재실행한 것은 아니다. 검증·리뷰 대상과 내보낸 두 테스트 파일, 최종 반영 파일의 SHA-256이 일치한다.
- 제품 Kotlin·의존성·schema는 바꾸지 않았다. 후속 체중 목표 UI, 과거 결측 DB 호환, 실제 사용자 테스트를 완료한 범위로 넓히지 않는다.


## 2026-10-27: T103 네 범주 최종 실행

앞 절은 각 checkpoint 당시 결과다. 이 절에서는 선행 !196·!203·!216을 포함한 dev와 Phase 10 후속 변경의 최종 실행·미검증 범위를 구분한다. T099의 GOAL_CHANGE 조건부 범위와 T046의 과거 결측 DB 호환 보류는 그대로 유지한다.

### 환경과 명령

- Windows, JDK 21, 저장소 Gradle wrapper 9.8.1. Room은 Robolectric SDK 36, 기기는 별도 `LearnRun_P10_API34` Android 14(API 34)·x86_64 에뮬레이터다. 기존 다른 세션의 기기는 사용하거나 종료하지 않았다.
- 서버는 로컬 Docker 29.7.2·Testcontainers·PostgreSQL 16으로 실행했다. 원격 CI 결과나 health 응답으로 대신하지 않았다.
- 아래는 quickstart의 네 명령과 같은 task/filter를 Windows wrapper로 실행한 것이다. Android와 server 디렉터리에서 각각 실행했으며 `--max-workers=2 --no-daemon --console=plain`을 덧붙였다.

```text
# android
gradlew.bat :core:domain:test --tests *records*
gradlew.bat :core:data:testFakeDebugUnitTest --tests com.learnrun.core.data.records.*
gradlew.bat :feature:records:connectedDebugAndroidTest
# server
gradlew.bat test --tests com.learnrun.weight.* --tests com.learnrun.milestone.* --tests com.learnrun.training.*
```

| 범주 | 실제 실행 건수 | 실패 | 오류 | 건너뜀 |
| --- | ---: | ---: | ---: | ---: |
| 순수 records 규칙 | 39 | 0 | 0 | 0 |
| Room·집계·동기화 | 112 | 0 | 0 | 0 |
| Compose 기기 UI | 9 | 0 | 0 | 0 |
| 서버 API·학습용 기록 | 42 | 0 | 0 | 0 |
| 네 명령 합계 | 202 | 0 | 0 | 0 |

### 시나리오별 결과

아래는 실제 XML의 테스트 묶음이다. 모든 행에서 실패·오류·건너뜀은 0건이다. 세부 기대값은 각 테스트와 quickstart의 같은 시나리오를 따른다.

| 범주·확인 사례 | 실행 클래스와 통과 건수 |
| --- | --- |
| 집계·케이던스·결측 | SevenDaySummaryCalculatorTest 4 |
| 실측/예상·시간 의미·측정 구성별 성장 계열 | GrowthSeriesBuilderTest 14 |
| 거리 비교·0거리·대체 비교·이정표 | ComparisonPhraseFormatterTest 5, MilestoneDetectorTest 3 |
| 체중 범위·일별 대표·급격한 변화 | WeightRulesTest 10, WeightPaceNoticeRuleTest 3 |
| 앨범 월·날짜·원본 | AlbumDaoTest 4, AlbumReaderTest 3 |
| 주간·지연 워치·가중 집계·칼로리 | CadenceSummaryProjectorTest 7, WeeklySummaryDaoTest 14, WeeklyCaloriesDaoTest 2 |
| 실제 완료/복원·중복 이정표·열람 | DistanceMilestoneRepositoryTest 9, RunCompletedSubscriberTest 5 |
| 상세 저장값·성장 이력·목록 | RecordDetailAssemblerTest 10, GrowthReaderTest 4, RecordsListDaoTest 4 |
| 계정 격리·schema·과거 값 보존 | RecordsAccountStorageTest 2, RecordsFoundationRoomTest 6, RecordsMigrationTest 3, RecordsImmutabilityTest 1 |
| records 실제 동기화 | RecordsSyncAdapterTest 5 |
| 체중 저장·계정 격리·추이·안내·동기화 | WeightRecordRepositoryTest 16, WeightAccountStorageTest 1, WeightTrendReaderTest 2, WeightPaceNoticeMigrationTest 1, WeightPaceNoticeRepositoryTest 2, WeightSyncTest 11 |
| 기기: 앨범 날짜·두 기록·원본 PNG·상세 이동 | AlbumScreenTest 1 |
| 기기: 시간 계열 분리·예상 점 연결선 제외 | GrowthScreenTest 2 |
| 기기: 주간 횟수·값·차트·빈 상태·첫 측정·미완료 사다리 선택 | WeeklySummaryTest 4 |
| 기기: 체중 펼침·원본 출처·주별 안내·입력 검증·저장 | WeightScreenTest 2 |
| 서버 체중: 범위·계정·중복·cursor·migration | WeightApiTest 9, WeightMigrationTest 1 |
| 서버 이정표: 미수신 run·중복 생성·축하·복원·migration | DistanceMilestoneApiTest 7, DistanceMilestoneMigrationTest 1 |
| 학습 수집·필드·결측·보충·동의·버전 | TrainingCollectionTest 8, TrainingConfigTest 1, TrainingRecordMapperTest 2 |
| 학습 다음 기록 순서·철회·재동의·보관 만료·탈퇴·권한 | TrainingNextRunLinkTest 2, TrainingPrivacyTest 2, TrainingPurgeTest 9 |

- 첫 기기 시도는 초기 부팅 중 package manager가 준비되지 않아 APK 설치에 실패했다. Gradle 종료 코드는 0이었지만 실제 테스트가 없었으므로 통과 근거에서 제외했다. 부팅 완료 뒤 재실행한 위 9건은 XML·실행 로그로 실제 수행과 실패·오류·건너뜀 0건을 확인했다.

### 최종 앱 조립과 완료 범위

- T099의 두 테스트 파일은 검증·독립 리뷰 후 해시를 확인해 적용했다. 네 명령의 검증 중 소스는 바뀌지 않았다. 그 뒤 바뀐 파일은 T099의 검증된 두 테스트뿐이며, 앞선 네 명령이 대상으로 삼은 제품 코드·선택 테스트와 서버 입력은 동일하다. 이전 결과를 수정된 다른 코드의 통과 근거로 사용하지 않았다.
- 최종 반영 대상에서 app 연동 6건과 feature:records 전체 단위·Robolectric 52건, **추가 58건 통과, 실패·오류·건너뜀 0건**을 확인했다. 실제 보상·그래프·결과 열람·debug 진입점과 목록·상세·성장·앨범·누적 거리·체중 ViewModel 회귀를 포함한다.
- `:app:compileServerDebugKotlin`, `:app:assembleFakeDebug`, `:feature:report:compileDebugAndroidTestKotlin`, app·core:data·feature:records `ktlintCheck`도 통과했다. 최신 dev 병합 때 만난 NavHost import와 report 테스트 helper·lock 구성의 조합을 이 검사로 확인했다.
- 생성한 fakeDebug APK를 별도 에뮬레이터에 설치하고 실제 `RecordsDebugActivity`를 실행했다. 전용 `:records_debug` 프로세스의 기록 화면과 fixture 주간 요약 표시를 확인했다. 이는 한 기기의 debug 시작 확인이며 일반 로그인·워치·서버 전체 E2E나 사용자 이해도 검증은 아니다.
- 제품 전체 CI·Android lint 전체·성능 벤치마크·실물 기기/워치·실제 Health Connect 제공자·SC-005의 5명 응답 시간 측정은 이번 실행 범위 밖이다. T046 과거 결측 DB 호환과 002 T079 체중 목표 UI는 각각 기존 보류/후속 조건을 유지한다.
- T099·T103을 포함한 Phase 10 구현 체크는 로컬에서 완료했다. 이 기록과 체크가 push·새 MR·CI·병합이나 Jira 완료를 대신하지 않는다. 원격 게시·통합은 담당 CI 세션에 인계하고 기존 확인 조건을 따른다. 새 MR의 최초 `/review`는 한 번만 요청하고 재리뷰는 요청하지 않는다.

## 여정 규칙 개편 통합 검증 — 2026-11-09

- 대상: `011-my-records/spec`, 최신 `origin/dev`(`1c164d9d4`)에서 U1·U3·U7을 merge한 `7c5bead5c`. 기존 태스크별 커밋을 유지했고 T119~T133은 모두 완료 상태다.
- MR: https://lab.ssafy.com/s15-final/S15P31E104/-/merge_requests/474. 사용자 요청으로 세 phase를 한 MR에 모았으며, 기존 U7 전용 MR !473은 통합 MR 생성 후 닫았다.
- 환경: Windows, JDK 21, Android SDK 37, Gradle 9.8.1. 서버 테스트는 Docker의 PostgreSQL 16 Testcontainers를 사용했다.

### 테스트·스타일 검사

Android에서 실행한 명령:

```powershell
.\gradlew.bat :core:domain:test --tests 'com.learnrun.core.domain.records.*' :core:data:testFakeDebugUnitTest --tests 'com.learnrun.core.data.records.*' :feature:records:testDebugUnitTest :app:testFakeDebugUnitTest --tests 'com.learnrun.app.records.*' :core:domain:ktlintCheck :core:data:ktlintCheck :feature:records:ktlintCheck :app:ktlintCheck --continue --console=plain
```

서버에서 실행한 명령:

```powershell
.\gradlew.bat spotlessCheck test --tests 'com.learnrun.training.*' --console=plain
```

두 명령 모두 `BUILD SUCCESSFUL`. XML 집계는 다음과 같고 실패·오류·건너뜀은 전부 0건이다. Gradle의 유효한 빌드 캐시 재사용 결과를 포함한다.

| 범위 | 테스트 수 |
| --- | ---: |
| records 도메인 | 49 |
| records Room·조회 | 124 |
| feature:records 단위·Robolectric Compose | 93 |
| app records 연동 | 14 |
| 서버 학습용 기록 | 31 |
| 합계 | 311 |

- core:domain·core:data·feature:records·app `ktlintCheck`, 서버 `spotlessCheck`, `git diff --check origin/dev...HEAD` 통과.
- T132의 고정 시간 거리 계열·이전 축 선택·계산 중/고정 시간 미달 지점·이전 전환 이력은 `GrowthScreenTest`를 포함한 JVM Compose 테스트로 검증했다.
- 실기기, Figma 원본 픽셀 대조, 전체 서비스 E2E와 전체 CI suite는 이번 로컬 검증에 포함하지 않았다. Figma MCP는 연결되지 않았고 기존 공용 차트·테마를 유지했다. CI 결과는 MR에서 별도로 확인한다.

### lint와 최신 dev 추가 확인

- `:feature:records:lintDebug :core:data:lintFakeDebug :core:domain:lintJvm --continue --console=plain`: BUILD SUCCESSFUL.
- 검증 중 dev에 003 첫 측정 변경이 들어와 `origin/dev`(`495a84c7e`)를 merge했다(`14e7f7212`). 011 제품 코드는 바뀌지 않았고 충돌은 없었다.
- 병합 후 `:core:domain:test --tests 'com.learnrun.core.domain.records.*' --tests 'com.learnrun.core.domain.assessment.AssessmentPlanFactoryTest' --console=plain` 재실행: 63개 통과, 실패·오류·건너뜀 0건.
- 위 311개 통합 테스트 결과의 대상은 앞서 적은 `7c5bead5c`이며, 최신 dev 병합 뒤에는 이 도메인 검사만 추가 실행했다. 최신 통합 전체 검사는 MR Jenkins에서 확인한다.
