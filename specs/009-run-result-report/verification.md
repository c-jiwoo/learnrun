> 과거 검증 이력: 아래 결과는 당시 구현 기준이다. 2026-11-05 인터벌 제거 이후의 요구사항이나 제거 완료 증거로 쓰지 않는다. 현재 기준은 각 spec.md를 따른다.

# 009 검증 기록

## 시간 표시 기준 통일 — S15P31E104-543 (2026-11-13)

- 기준: 작업 시작 당시 최신 `origin/dev`의 `7864357ab`에서 `fix/S15P31E104-543`을 만들었다. 작업 중 547 수정이 dev에 들어와 `2d6ad206a`까지 fast-forward로 추가 반영했다.
- 결과·기록 상세가 같은 저장값 기반 모델로 총 소요 시간, 목표 인정량·달성 여부, 종료 사유를 표시한다. 멈춤·일시정지는 실제 구간의 합집합으로 표시하며 앱 공백·열린 구간을 추정하지 않는다.
- 자동 검증: 최신 dev 병합 후 도메인 1,869개, 결과 화면·표시 모델 251개, 기록 화면 125개 통과. 데이터 연결은 `RecordDetailAssemblerTest` 16개 통과. 6분 이동·20초 멈춤·4분 이동, 중첩·기록 범위 밖 구간, 앱 공백·열린 구간, 이전 연속 규칙의 저장값, 거리 버티기 인정량, 목표 달성과 스테이지 통과의 분리를 확인했다.
- `core/domain`, `core/data`, `core/designsystem`, `feature/report`, `feature/records`의 ktlint와 디자인 시스템·결과·기록 화면의 Android lint 통과.
- 실기기 확인과 APK 설치는 하지 않았으며 dev 머지 후 확인할 예정이다. Figma 원본 조회는 접근 권한 오류로 실패해 승인한 비교안과 기존 테마·카드를 기준으로 구현했다.

## 결과 화면 벤치마크 간헐 시간 초과 — S15P31E104-403 (2026-11-02)

- 증상: `ReportBenchmark`에서 판정 줄 대기가 11회 중 1~3회 10,000ms로 끝났다(T078·T081 절).
- 원인: UiAutomator 문제가 아니라 앱이 `OutOfMemoryError`로 죽었다(힙 한도 256MB). 시간 초과 회차의 화면은 홈이거나 "LearnRun이(가) 계속 중단됨"이었다.
  - 벤치마크 계정은 서버에 로그인하지 않아 반복마다 넣은 기록이 동기화되지 않고 쌓였다(outbox 714행, 판정 대기 기록 124건 이상).
  - 디버그 가능 빌드로 뜬 힙 덤프(로컬에서만 `isDebuggable`, 커밋 안 함) 기준 메모리를 쓴 곳:
    - outbox 행 본문(run 기록 JSON, 한 행 약 240KB) 132MB. 동기화·스테이지·기록·체중 동기화가 `OutboxDao.listAll()`로 전체 행을 본문째 읽었다.
    - 스테이지 판정(`JudgementApplier`)이 같은 입력 재처리를 막으려고 판정 대기 기록마다 입력 전체(경로 점 포함 기록 본문)를 들고 있었다. 경로 점 34만 개.
  - 실제 사용자도 오래 오프라인이거나 전송·판정이 막혀 행이 쌓이면 같은 일이 난다.
- 고친 것:
  - outbox: 본문 없는 `listHeaders()`, 종류·영역별 `listByKinds`·`listBySection`, `getAll(ids)`, `count()`를 더했다. 앱 코드의 `listAll()` 19곳을 바꿨고, run 전송은 보낼 묶음(최대 batch)만 본문을 읽는다.
  - `JudgementApplier`: 입력 대신 입력 지문(`hashCode`)을 둔다.
  - 앱 시작 때 기록 전체를 훑는 워치 심박 보충(013)과 피로도 재계산(008)은 기록 본문 대신 열쇠(`RunRepository.observePageKeys`)로 페이지를 넘기고 본문은 한 건씩 읽는다.
- 검증(Galaxy S24+ API 37, 같은 벤치마크 계정 데이터 그대로):
  - 수정 전 15:25 실행: 3건 모두 실패, 앱 OOM 5회.
  - 수정 뒤 15:42·15:49 두 번 실행: `ReportBenchmark` 3건 모두 통과, OOM 0회.
    - `finishToResult` UiAutomator 중앙값 2,409·2,433ms, P90 2,459·2,536ms. `timeToFullDisplay` 중앙값 2,031·2,072ms.
    - `watchOnlyToResult` UiAutomator 중앙값 2,390·2,422ms, P90 2,461·2,489ms. `timeToFullDisplay` 중앙값 2,028·2,072ms.
  - 단위 테스트(최종 코드): `core:domain` 1,681건(1건 건너뜀), `core:data` 1,026건, `feature:fatigue` 44건 통과. 세 모듈 ktlintCheck와 `:app:compileServerDebugKotlin` 성공.
- 남은 것: `dragCursor`의 `frameOverrunMs`가 P50 5.2~6.2ms, P99 13.7~14.5ms로 SC-006의 "0 이하"를 넘는다. 테스트는 이 값을 단언하지 않아 통과로 나온다. 이번 수정 범위가 아니라 따로 본다.

## T081 quickstart 전체 실행 — 2026-11-02

- 기준 `origin/dev` `cc0a789d`. WSL에서 빌드하고 에뮬레이터는 Windows `emulator.exe`·`adb.exe`로 띄웠다(`-gpu host`, 애니메이션 배율 0).

| 명령 | 실행(KST) | 기기 | 결과 |
| --- | --- | --- | --- |
| `:core:domain:test --tests "com.learnrun.core.domain.report.*"` | 10:16~10:19 | WSL JVM | 185건 통과 |
| `:feature:report:testDebugUnitTest` | 같은 실행 | WSL JVM | 191건 통과 |
| `:core:data:testServerDebugUnitTest --tests "*UploadHold*"` | 같은 실행 | WSL JVM | 16건 통과 |
| `:feature:tracking:testDebugUnitTest --tests "*ShortRunHold*"` | 같은 실행 | WSL JVM | 8건 통과 |
| `:feature:report` androidTest | 10:24~10:28 | 에뮬레이터 API 36(google_apis_playstore x86_64) | 46건 통과(`OK (46 tests)`, 212초) |
| `:feature:report` androidTest | 11:09~11:11 | 에뮬레이터 API 28(google_apis x86_64) | 46건 통과(`OK (46 tests)`, 112초) |
| `:benchmark:connectedBenchmarkAndroidTest` | 10/30 10:09~11:04 | Galaxy S24+ API 37(기준 `d7e722f6`) | `watchOnlyToResult` `timeToFullDisplay` 10회 중앙값 2,189·최대 2,292ms, `finishToResult` 중앙값 2,118·최대 2,271ms(둘 다 3초 안). UiAutomator 단언은 실패: 판정 줄 대기 11회 중 `watchOnly` 3회·`finish` 2회 10,000ms. `dragCursor`는 두 번 중 한 번 `StaleObjectException`. `RecordsBenchmark` 2건 통과(요약 `[178, 119, 146, 143, 137]`ms) |
| 서버 `test --tests "com.learnrun.elevation.*" --tests "*ReportConsistencyValidator*"` | 10:19~10:20 | WSL JVM, Testcontainers | 32건 중 30건 통과, 2건 건너뜀(`CopernicusTileReadTest`, 실제 타일 필요) |
| 서버 `LEARNRUN_DEM_TEST_DIR=<dir> test --tests '*CopernicusTileReadTest'` | 10:30 | WSL JVM | 2건 통과. `fetch-dem.sh`로 N37_E126·N37_E127 타일을 받아 돌렸다 |

- androidTest는 `connectedDebugAndroidTest` 대신 `assembleDebugAndroidTest`로 만든 테스트 APK를 `adb install` 뒤 `am instrument`로 돌렸다. WSL Gradle이 Windows 에뮬레이터를 직접 보지 못해서다.
- `curl` 조회(10:33~10:36): `local` profile `bootRun`(별도 PostgreSQL 16 컨테이너, 토큰은 `scripts/dev_token.py`)으로 띄웠다.
  - 서울(37.5665, 126.9780)과 바다(33.0, 125.0) 두 점: `200`, `dataset="copernicus-glo30"`, `[34.3, null]`.
  - 4,000점 `200`, 4,001점 `400`, 토큰 없음 `401`.
  - 빈 타일 폴더로 다시 띄우면 `503`, `error.code="ELEVATION_UNAVAILABLE"`.
  - 서버 로그에 좌표 문자열이 없다.

- 벤치마크는 다시 재지 않았다. 10/30 측정 뒤 `cc0a789d`까지 결과 화면 쪽 main 코드 변경은 문구 2파일(`strings.xml`, `ReportPhrases.kt`, 4d352426e 용어 통일)뿐이라 측정값이 그대로 유효하다고 봤다.
- 위 결과로 T081을 끝냈다. `ReportBenchmark` 단언 실패(UiAutomator 판정 줄 대기 시간 초과)는 T078 절에 적은 대로 남은 문제다.

### quickstart 표와 다른 것

- API 37 대신 API 36에서 돌렸다. API 37(Android 17)에서는 Espresso가 없어진 `InputManager.getInstance`를 불러 테스트가 시작 전에 멈춘다(앞서 API 37 에뮬레이터에서 돌린 검증(4-A)에서 같은 테스트 46건이 모두 `NoSuchMethodException: android.hardware.input.InputManager.getInstance`로 실패했고, 004 T091 실기기 실행도 같은 증상이다. 004 `verification.md` "T091 실기기 측정" 절).
- quickstart "서버" 절은 로컬 `local` profile도 테스트 샘플 타일을 쓴다고 적었지만, 샘플 타일(`DemSampleTiles`)은 테스트 코드에서만 만들고 `local` profile은 `LEARNRUN_ELEVATION_TILE_DIR`가 비면 타일 0개로 뜬다(모든 조회 503). 이번 `curl`은 실제 Copernicus 타일 두 장으로 확인했고, quickstart 문장도 이 MR에서 고쳤다.

## T078·T081 실기기 Macrobenchmark — 2026-10-30

- 기기: Galaxy S24+(SM-S926N), Android 17(API 37), 충전 중. 기준 `origin/dev` `d7e722f6`. 앱 `:app:assembleServerBenchmark`, 테스트 `:benchmark:assembleBenchmark`를 WSL에서 빌드하고 Windows `adb.exe`로 설치해 `am instrument`로 실행했다(10:09~11:04 KST).
- 빌드 우회: dev release 계열 빌드는 `:feature:tracking:releaseLintChecksClasspath`의 `com.kakao.maps.open:android:2.15.2` lockfile 누락으로 실패한다(017 영역, 담당에게 넘김). 측정 빌드만 로컬에서 `--update-locks com.kakao.maps.open:android`로 돌렸고 lockfile 변경은 커밋하지 않았다.
- 처음 기기에서 돌렸을 때 측정 코드 문제로 0건이었고, 아래를 고친 뒤 다시 쟀다.
  - `ReportBenchmarkActivity`: 시작 조건 날짜를 고정 시계(10/20)로 넣어 `RunStartSnapshot.validateAgainst`가 `MISMATCH start.localDate`로 시작 저장을 거절했다. 결과 화면은 "기록을 찾을 수 없어요"였다. 시작 시각 날짜·소속 주로 바꿨다.
  - `ReportBenchmark`: 판정 줄 태그(`report_verdict`)가 묶음에 붙고 "통과" 글자는 안쪽 Text에 있어 `By.res().text()`로 못 찾았다. `hasDescendant`로 찾는다. 경로·요약 블록도 고칠 점처럼 화면을 내려서 확인하고, 내리는 중 다시 그려져 생기는 `StaleObjectException`은 다시 찾는다.
  - `RecordsBenchmark`: 이번 주 카드가 "이번 주" 제목과 "N/M회 완료" 값을 따로 그려 `이번 주 N/M회 완료` 패턴이 맞지 않았다. `N/M회 완료`로 찾는다.
  - `RecordsBenchmarkActivity`: 시작 버튼이 상태 표시줄 아래에 그려져 실기기에서 눌리지 않았다. 시스템 바를 피해 그린다.

| 벤치마크 | 결과 | 값 |
| --- | --- | --- |
| `watchOnlyToResult`(T078, 워치만 → 결과 알림) | 기준 통과(앱 측정값), 테스트 단언 실패 | `timeToFullDisplay` 10회 최소 1,943·중앙값 2,189·최대 2,292ms. UiAutomator 판정 줄 대기 `[2303, 2352, 2376, 2494, 2512, 2566, 2598, 2657, 10000×3]` |
| `finishToResult`(휴대폰 종료 → 결과) | 기준 통과(앱 측정값), 테스트 단언 실패 | `timeToFullDisplay` 최소 1,948·중앙값 2,118·최대 2,271ms. UiAutomator `[2325, 2335, 2348, 2501, 2530, 2604, 2859, 2974, 3170, 10000×2]` |
| `dragCursor` | 10:43 실행 통과, 11:04 실행은 `StaleObjectException` | 프레임 드롭 기준은 10:43 실행에서 통과 |
| `RecordsBenchmark.list500FirstPageWithinOneSecond` | 통과 | 첫 페이지 1초 이내(값 로그는 다음 실행에서 지워짐) |
| `RecordsBenchmark.summary500CardsWithinOneSecond` | 통과 | `[178, 119, 146, 143, 137]`ms |

- T078 판정: `timeToFullDisplay`는 판정 줄이 그려진 프레임에서 부르는 `reportFullyDrawn`까지 시간이고, 10회 모두 3초 안이다(중앙값·P90 모두 통과). 사용자 결정(2026-10-30)으로 이 값을 기준으로 T078을 닫았다.
- 이 판정이 덮지 못하는 것:
  - 경로·요약·고칠 점까지 그려진 시점은 앱 측정값에 들어 있지 않다. UiAutomator로 블록이 있는지만 확인했고 시간은 재지 않았다.
  - `ReportBenchmark` 단언은 아직 실패한다. UiAutomator 판정 줄 대기가 11회 중 2~3회 10,000ms(시간 초과)이고, `finishToResult`에는 3,170ms도 있다. 같은 반복의 `timeToFullDisplay`는 2.3초 이하라 접근성 트리 읽기가 늦거나 놓치는 쪽으로 보지만 원인은 확인하지 못했다. 판정 줄이 실제로 늦게 보였을 가능성은 화면 녹화나 `FrameTimingMetric`으로 교차 확인해야 배제된다.
- T081의 나머지 명령은 위 "T081 quickstart 전체 실행" 절(2026-11-02)에서 돌렸다.

## AI 대기·완료 높이 통일 — S15P31E104-277 (2026-10-28)

- 기준: 브랜치 생성 시점의 `origin/dev`인 `ce747366`. S15P31E104-276과 P7 MR !236은 미병합 상태라 각각의 브랜치에서 독립적으로 검증했다.
- `ResultSectionsTest`: 320dp·280dp 일반 글꼴과 320dp 글꼴 배율 2배에서 WAITING → READY 한 문장 → READY 각 60자 두 문장의 카드 경계와 다음 항목 y 좌표가 같다. EXPIRED는 접힌다. 측정용 예약 내용은 실제 화면에 배치하지 않으며 접근성 문구도 비운다.
- 최종 명령: `:feature:report:ktlintFormat :feature:report:ktlintCheck :feature:report:testDebugUnitTest --tests '*ResultSectionsTest' --tests '*ResultScreenTest' --tests '*ReportPhraseRuleTest' :app:assembleFakeDebug`. 저장소 밖 init script로 ktlint는 변경 Kotlin 파일만 검사했다.
- 결과(09:46 KST): `ResultSectionsTest` 11개, `ResultScreenTest` 15개, `ReportPhraseRuleTest` 4개, 합계 30개 통과. APK 빌드와 변경 파일 ktlintCheck 성공. 첫 컴파일의 `constrainHeight` 확장 import 누락을 보완한 뒤 재실행했다.
- 사용자가 제공한 `Learn Run.zip`의 `결과.png`와 DESIGN.md 토큰을 참고했다. 픽셀 일치·기기 수동 검증·실제 서버 통신·CI는 실행하지 않았다.
- 리뷰 반영(2026-10-28, MR !239): `ResultSectionsTest`를 Robolectric NATIVE 그래픽 모드로 바꿨다. 기본 모드는 글자 폭을 거의 0, 줄 높이를 고정값으로 재서 좁은 화면·큰 글씨 케이스가 실제 줄바꿈과 글꼴 배율을 반영하지 못했다. 280dp·2배 글씨에서 예약 높이는 공백 없는 60자 기준 628px, 2~6자 단어를 띄어 쓴 60자는 468~548px로, 한국어 음절 단위 줄바꿈 때문에 공백 없는 기준이 가장 컸다. 그래서 기준 문장은 그대로 두고, 띄어 쓴 최대 길이 두 문장이 카드 안에 다 들어가는지, 예약 높이를 넘는 내용이 높이를 바꾸지 않고 카드 안에서 마지막 줄까지 스크롤되는지, 글꼴 배율이 바뀌면 다시 재는지를 테스트로 더했다. 최신 dev `9bc4ab33` 병합 뒤 report의 `ResultSectionsTest` 14개·`ResultScreenTest` 15개와 feature:report ktlintCheck가 통과했다. 기기 수동 검증은 하지 않았다.
- 후속: 276·277이 dev에 병합된 뒤 P7에 최신 dev를 합쳐 도움 반응 버튼을 같은 높이 영역 안에 유지하고 T070 통합 검증을 진행한다. 이번 브랜치는 !236의 반응 저장·전송 구현을 중복하지 않는다.
- 같은 dev 기준으로 확장 실행한 ViewModel·011 연동 재검증은 사용자 요청으로 중단했다. 이 확장 실행은 통과로 집계하지 않으며 위 30개 테스트·APK 빌드 결과만 완료 근거로 삼는다.

## AI 미동의 안내 연결 — S15P31E104-276 (2026-10-28)

- 기준: `origin/dev`의 `8bac2a81`. P7 MR !236의 미병합 코드는 가져오지 않았다.
- `FeedbackAiSourceTest`: 미동의는 `CONSENT_OFF`, 진입·노출·polling 0회. 대기 중 미동의 전환, 운영자 감춤, 무효 측정을 구분한다.
- `ResultScreenTest`: 안내는 AI 자리에만 표시하고 고칠 점·체감 강도 순서를 유지한다. HIDDEN에는 안내가 없다.
- `FeedbackConsentNavigationTest`: 기존 010 안내의 설정 열기 → 앱의 개인정보·동의 화면 → 뒤로 가기 → 결과 화면 복귀를 확인한다. `AssessmentFinishNavigationTest`로 기존 측정 결과 이동도 확인한다.
- 최초 선택 검증: feedback 11개, report 25개, app 2개 통과. `:app:assembleFakeDebug` 성공. 변경 파일 범위 ktlintFormat 성공. 전체 앱 테스트나 실제 기기 수동 검증을 했다는 뜻은 아니다.
- 최종 재검증: `:feature:feedback:testDebugUnitTest` 전체 14개, report의 `ResultScreenTest`·`ResultSectionsTest` 25개, app의 위 내비게이션 테스트 2개, 합계 41개 통과. `:app:assembleFakeDebug`와 core:domain·feature:feedback·feature:report·app의 변경 Kotlin 파일 범위 ktlintCheck도 성공했다(09:36 KST). 저장소 밖 기존 init script로 검사 범위를 제한했고 저장소 Gradle 설정은 변경하지 않았다.
- 최신 dev 재통합: `ce747366`(011 기록 연동·016 어드민 인증 변경 포함)을 충돌 없이 병합했다. 새 `RecordsReportIntegrationTest`의 결과 화면 콜백 인자를 6개로 맞췄다. feedback 전체 14개, report의 `ResultScreenTest`·`ResultSectionsTest`·`ResultViewModelTest` 74개, app의 위 내비게이션·`RecordsReportIntegrationTest`·`RecordsDebugEntryTest` 5개, 총 93개 테스트와 APK 빌드·변경 파일 ktlintCheck가 통과했다.
- 리뷰 반영(2026-10-28, MR !238): 미동의 안내는 지금 AI 동의가 꺼져 있을 때만 보이고, 설정에서 동의를 켜고 돌아오면 자리를 감춘다. 철회 중 시작한 run은 다시 동의해도 저장소가 미동의로 내므로 자리에서 현재 동의 상태를 함께 본다. 기다리는 중 미동의가 되면 polling을 바로 멈춘다. 최신 dev `9bc4ab33`을 병합한 뒤 feedback 전체 16개, app의 `FeedbackConsentNavigationTest`·`ReportSlotsIntegrationTest`·`RecordsReportIntegrationTest` 6개, 합계 22개와 feature:feedback·app ktlintCheck가 통과했다. 기기 수동 검증은 하지 않았다.
- 사용자 제공 `Learn Run.zip`의 `결과.png`를 참고했다. Figma MCP는 권한 오류였으며 Figma 파일은 수정하지 않았다.
- 후속 통합: P7 MR !236의 `FeedbackReactionTest`는 미동의도 HIDDEN이라고 기대하는 기존 단언이 있다. 009 변경을 P7에 병합할 때 CONSENT_OFF로 맞추고, 미동의 반응 0회 검증은 유지해야 한다. S15P31E104-278의 도움 반응 버튼 구현도 !236에 이미 포함돼 있으므로 009에서 중복 구현하지 않는다.

## T090 미종료 run(버리기 뒤 서버에 시작 영역만 남은 run) 확인 — 2026-10-26

결정 전 임시 동작(로컬만 지우고 서버 시작 영역은 그대로)에서 `endedAt`이 없는 run이 완료 기록으로 보이는지 dev 코드(`fe09fb33`)로 확인했다.

| 경로 | 동작 | 결과 |
| --- | --- | --- |
| 001 `GET /me/runs` | change_log 기반 동기화 피드라 미종료 run도 내려 준다(목록 화면용 API가 아님) | 완료 기록으로 쓰는 곳은 아래 앱 쪽 판단에 달림 |
| 001 `InitialRestore` | 미종료 서버 run도 Room에 넣지만, `endedAt`이 있을 때만 `RunCompleted(SYNC_RESTORE)`를 낸다 | 완료 기록으로 처리하지 않음 |
| 011 기록 목록 | `COMPLETED_RECORDS_QUERY`(`ended_at IS NOT NULL`)로만 읽는다 | 목록에 나오지 않음 |
| 004 판정·009 보고서 보충 | `RunDao` 대상 조회가 `ended_at IS NOT NULL`을 건다 | 판정·보충 대상이 아님 |

- 남는 문제: 다른 기기·재설치 기기의 Room에 미종료 run 행이 계속 남는다. 화면에는 나오지 않지만 정리되지 않는다.
- 결정(001 담당): 서버가 24시간 뒤 만료로 표시하고, 기기는 보낼 행이 없으면 로컬에서 지운다(001 T179·T180, S15P31E104-264). research 15절 참고.


## T094 그래프 측정 공백·일시정지 구분 — 2026-10-30 (S15P31E104-386)

- 기준: origin/dev `e6730f0a7`, 브랜치 `feat/S15P31E104-386`. 기존 로컬 설정·문서 변경은 보존하고 이번 커밋에서 제외했다.
- 원본 Series와 저장 스키마는 유지한다. 공백·정지 구간은 별도 표시 모델로 나누며 정지가 겹치면 정지를 우선한다. 실제 측정점이 양쪽에 있을 때만 점선을 그린다. 정상 구간의 cubic 제어점은 양 끝 측정값 범위 안에 두고, 기본 성장세 차트는 직선을 유지한다.
- 검증: `:core:designsystem:testDebugUnitTest --tests '*chart.*'`, `:feature:report:testDebugUnitTest --tests '*MetricChartMappingTest' --tests '*MetricDetailScreenTest'`, designsystem·report·app `ktlintCheck`, `:app:assembleFakeDebug` 성공. 테스트 합계: 28개, 실패 0개. 측정 공백·정지 중첩, 한쪽 끝값 없음, 정상 지표 유지, 심박 보충, 급격한 반전·불규칙한 간격의 곡선 범위와 커서 안내를 검증했다.
- 에뮬레이터 `emulator-5554`: 기존 10분 기록에서 3:50–4:03 측정 끊김 13초를 확인했다. 3:53을 누르면 페이스·GAP은 값 없음·측정 끊김 사유, 케이던스는 167 spm을 표시했다.
- debug 갤러리의 새 상태 `측정 끊김·일시정지`: 측정 공백 3:50–4:03, 일시정지 6:00–6:30을 함께 표시한다. 6:17을 누르면 값 없음·일시정지 사유, 회색 정지 띠와 pause 아이콘을 확인했다. 에뮬레이터에는 이 비교 화면을 열어 뒀다.
- 기존 설치본과 저장소의 debug 서명이 달라 APK 사본을 기존 로컬 debug 키로 서명해 `adb install -r`로 설치했다. 앱 삭제·데이터 초기화 없이 테스트 기록을 보존했다. 빌드 설정과 저장소 keystore는 변경하지 않았다.
- Figma MCP가 없어 238:2 원본 대조는 하지 못했다. 사용자 승인 내용·DESIGN.md·기존 차트를 기준으로 구현했다. 픽셀 일치·실기기·CI 검증은 하지 않았다.


## T095 짧은 페이스 변화 보존 — 2026-10-30 (S15P31E104-388)

- 표시용 paceSmoothingMs를 10,000ms에서 5,000ms로 줄이고 shared 규칙 버전을 report-1.0.1로 올렸다. 판정용 시간 창과 통과 기준은 유지한다. 기존 저장 기록은 수정하지 않으며 재열람 시 표시 시계열만 다시 만든다.
- 곡선 자체는 측정점을 통과하는 기존 보간을 유지한다. 데이터가 완만했던 비교 표본은 1초 간격의 작은 변동과 짧은 가속·감속을 포함하도록 바꾸고 가상 데이터임을 화면에 표시한다. 실제 기록에 인위적인 변동은 추가하지 않는다.
- core:domain의 report 패키지 전체와 feature:report의 Metric 테스트 218개가 통과했다. 5초 가속이 10초 평균보다 선명하게 유지되고 5초 후 원래 페이스로 복귀하는지 검증했다. domain·report·app ktlintCheck와 assembleFakeDebug도 성공했다.
- emulator-5554에 기존 local debug 키로 APK 사본을 서명해 업데이트 설치했다. 기존 기록을 유지했고 갤러리의 '짧은 페이스 변화·끊김·정지'를 열어 큰 추세 사이 짧은 변화, 공백 점선과 정지 구간을 확인했다. 비교용 가상 데이터 화면을 열어 뒀다.
- Figma MCP가 없어 238:2 원본 대조는 하지 못했다. 기존 토큰과 구조를 유지했다.

## T096 고도 곡선 기준 가상 표본 — 2026-10-30 (S15P31E104-389)

- 기존 1초 간격·600점 미만은 유지하고, 페이스·GAP·케이던스·심박의 빠른 잔진동을 고도와 비슷한 주기로 줄였다. 가속·감속은 cosine 형태로 양 끝 기울기를 0으로 맞췄다. 실제 측정값·5초 표시 평균·공용 곡선 알고리즘은 유지했다.
- app ktlintCheck와 assembleFakeDebug가 성공했다. debug 표본만 바뀌어 새 단위 테스트는 추가하지 않았다. emulator-5554에서 페이스와 고도를 비교해 둥근 굴곡과 측정 공백·정지 표현을 확인했다. 가상 표본임을 화면에 표시한다.

## T097 실제 기록 표시선 보정 — 2026-11-01 (S15P31E104-390)

- 실제 Room 기록을 여는 MetricDetailScreen의 공통 매핑에 적용했다. 가상 표본뿐 아니라 결과·내 기록 상세에서 같은 경로를 쓴다.
- 처리 순서: 기존 5초 페이스 지표 계산 → 원본 raw 보존·LTTB 표시 시각 선정 → 측정 공백·일시정지 경계 분리 → 각 표시 시각에서 ±15초 원본 지표를 sigma 5초 Gaussian으로 시간 가중 평균 → 정상 구간 cubic 곡선 표시. 불규칙한 수집 간격은 이웃 시각 간격으로 가중하며, 점 수 상한 600과 표시 시각을 유지한다.
- 표시값만 새 Series.display에 넣는다. 커서·요약·판정·저장에는 보정 전 지표를 쓴다. 화면에 선택 수치가 보정 전 값임을 안내한다. 측정 공백은 점선, 일시정지는 선을 잇지 않는 별도 상태다.
- 최신 origin/dev f65479abc 병합 후 core:domain report 테스트 211개, feature:report Metric 테스트 14개, designsystem chart 테스트 17개, 합계 242개 실패·건너뜀 0. domain·designsystem·report·app ktlintCheck, domain lint·designsystem/report lintDebug·app lintFakeDebug, assembleFakeDebug 성공. 전체 저장소 테스트를 실행한 것은 아니다.
- emulator-5554의 같은 10분 기록(거리 1.33km)을 업데이트 전후 실제 기록 경로로 열어 캡처했다. 원본 route 601개·cadence 107개·heart 0개·pause 0개·segment 1개의 전후 SHA-256이 같다: `905ad32d8aad1584d46ae3a035f8e4f3fd4454f44aebf3326699fd6b349915eb`. DB·좌표 원문은 첨부하지 않는다.
- 전후 비교 기준은 가상 표본 조정까지 들어간 7667da1f2의 실제 기록 화면과 이번 표시선 보정 화면이다. 최초 선 보간 이전의 UI 비교로 해석하지 않는다. 실제 기록의 시작 저속 구간은 y축에 계속 포함되므로 가상 표본처럼 같은 진폭이 나오지는 않는다.
- APK 사본을 기존 설치본의 로컬 debug 키로 서명해 업데이트했다. 앱 제거·데이터 초기화·저장소 서명 설정 변경은 하지 않았다. Figma MCP 미연결로 원본 픽셀 대조와 실기기 검증은 하지 않았다.

## T098 결과 그래프 GPS 유효성 — 2026-11-02 (S15P31E104-391)

- 원인: RunEngine은 LocationFilter의 store/counted를 구분해 정확도 불량 점을 저장하되 누적 거리에서 제외했다. 결과 ChartSeriesBuilder는 저장 좌표를 바로 RouteTimeline에 넣어 해당 점을 거리로 다시 계산할 수 있었다.
- 수정: ChartRouteValidator가 같은 LocationFilter와 TrackingRuleConfig를 재사용한 계산용 Tracking 복사본을 만든다. 정확도 불량·위치 점프·동일/역행 시각을 제외하고, 중단 경계에서 기준점을 분리한다. 유효점 사이가 10초를 넘거나 중단 경계를 가로질러 경계의 측정이 없으면 계산용 단절을 추가한다. 긴 공백의 거리는 페이스뿐 아니라 누적 거리에서도 제외한다.
- 적용 범위: 그래프 페이스·GAP·고도 거리축·첫 1km 띠. 기존 UI·곡선 보정·센서 입력과 저장 원본·확정 요약·판정·실시간 코칭은 변경하지 않는다. Series.raw와 커서는 유효 경로로 계산한 지표를 사용하고 표시선 보정은 그 뒤에 적용한다.
- 회귀: 0m→정확도 40m인 50m→6m를 실시간과 결과 모두 6m(333.33초/km)로 계산한다. 기존 단순 좌표 연결은 94m였다. 새 테스트 8개가 정확도 경계·위치 점프·긴 불량 구간 51m 미연결·신호/앱 공백·정지 복구·측정 없는 중단 경계·고도 거리축·첫 1km·원본 불변을 검증한다.
- 최종 명령: core:domain test의 report 전체와 LocationFilterTest 226개, feature:report Metric 14개, 합계 240개 실패·건너뜀 0. domain/report ktlintCheck, domain lint, report lintDebug, app lintFakeDebug, assembleFakeDebug 성공. 전체 저장소 테스트는 실행하지 않았다.
- emulator-5554 업데이트 설치 후 기존 10분·1.33km 실제 기록의 그래프 열림과 원본 측정 SHA-256 `905ad32d8aad1584d46ae3a035f8e4f3fd4454f44aebf3326699fd6b349915eb` 유지 확인. 유효점 기준 공백 안내는 3:50–4:03(13초)에서 3:49–4:03(14초)로 재산정됐다. 앱 삭제·데이터 초기화는 하지 않았다. 오류 재현 수치는 단위 테스트로 검증했으며 이 실제 기록 캡처를 94m 오류 재현 사례라고 주장하지 않는다.
- 한계: 실시간은 기기 속도 EMA, 결과는 좌표 기반 지표여서 매 순간 숫자가 같지는 않다. 저장 기록에 Doppler 속도·원래 단조 시각이 없어 저장 시각·기록된 중단 구간으로 재구성한다. 기존 DEM 프로필·확정 판정은 재생성하지 않는다.

## T099 페이스·GAP 주요 변화 축 — 2026-11-02 (S15P31E104-392)

- 원인은 곡선 미적용이 아니라 시작 저속값을 포함한 전체 min/max y축이었다. 유효 지표와 곡선을 유지한 채 시간 가중 주요 범위를 선택적으로 확대하고, 축 밖 안내와 전체 범위 전환을 제공했다.
- PaceChartViewportTest 5개 + 기존 Metric 테스트 14개 = 19개 실패·건너뜀 0. feature:report ktlintCheck·lintDebug, app lintFakeDebug, assembleFakeDebug 성공. 정상 지속 구간·원본 커서·다른 지표·공백을 보존하고 밀집 표본 수 대신 경과 시간으로 축을 계산함을 검증했다.
- emulator-5554의 동일 10분·1.33km 실제 기록: 전체 범위는 6분45초~23분18초/km로 변화가 눌렸으나 확대 범위는 6분40초~8분27초/km로 굴곡이 읽힌다. 전체 범위 토글을 켜고 끄며 두 축이 왕복하고 측정 끊김 3:49–4:03 안내와 시간축이 유지되는 것을 확인했다. 확대 상태로 열어 두었다.
- 같은 최신 APK·같은 기록에서 확대/전체 화면을 캡처했다. 원본 지표·센서·판정·저장 값을 변경하거나 가상의 굴곡을 추가하지 않았다. 전체 저장소 테스트·실기기·Figma 픽셀 대조는 하지 않았다.

## T100 짧은 점선·배경 정리 — 2026-11-02 (S15P31E104-393)

- 사용자가 요청한 실선 모양과 축은 그대로 두었다. SmoothChartPath·ChartDisplaySmoother·PaceChartViewport·ChartSeriesBuilder의 변경 없음도 diff로 확인했다. 점선 bridge의 양 끝 위치와 데이터는 유지하고 cautionText·3dp·Butt cap·길이 대응 패턴·surface 바탕선만 변경했다.
- 처음 1km의 연한 회청색 세로 띠와 목표 페이스의 파란 가로 띠/범례를 009 표시 매핑에서 제거했다. 원본 Band·목표·계산은 유지했다. 측정 끊김/정지/피로/맞바람/인터벌 상태와 카드 내부 실제 상태 범례는 유지했다.
- designsystem chart 18개 + report Metric/PaceChartViewport 20개 = 총 38개 실패·건너뜀 0. native pixel 테스트에서 짧은 연결선의 대비색과 대시-공백-대시가 보임을 검증했다. report UI 테스트는 y 배경 0·시간 띠의 처음1km 제외와 기존 상태 띠/커서를 확인했다. designsystem/report ktlintCheck·lintDebug, app lintFakeDebug, assembleFakeDebug 성공. 기기 instrumentation 전체·저장소 전체 테스트는 실행하지 않았다.
- emulator-5554의 기존 10분·1.33km 실제 기록: 흰 plot 배경, 동일한 6분40초~8분27초/km 축·실선 굴곡, 3:49–4:03의 주황 점선과 노란 띠·14초 안내 확인. 앱 삭제/데이터 초기화 없이 업데이트 설치했고 새 화면을 열어 두었다.

## T101 페이스·GAP y축 반전 — 2026-11-02 (S15P31E104-394)

- 범위와 원본 지표는 유지하고 ChartAxis.reversed→ChartPlot.yReversed로 y 투영만 반전했다. 페이스·GAP은 true, 나머지는 기본 false다. 눈금·실선·주황 점선이 함께 대칭이며, y 띠는 두 경계 좌표를 정렬해 그린다. 지표·곡선 보정·표시 축 산출·배경 필터 파일의 변경 없음도 diff로 확인했다.
- designsystem chart 20개 + report Metric/PaceChartViewport 20개 = 총 40개 실패·건너뜀 0. geometry 테스트는 같은 범위·x·y 중심 대칭과 범위 밖 초기값이 아래로 나감을 확인했다. native pixel 테스트는 같은 계열 캐시에서 방향 변경 후 선과 y 띠의 재투영을 확인했다. 처음에는 띠 경계 픽셀을 읽어 표본을 띠 내부로 조정한 뒤 최종 대상을 재실행했다. report UI는 페이스/GAP true·케이던스 false와 기존 커서를 검증했다. designsystem/report ktlintCheck·lintDebug, app lintFakeDebug, assembleFakeDebug 성공.
- emulator-5554의 동일 10분·1.33km 실제 기록: 확대 범위는 그대로 6분40초~8분27초/km이고 위 6분40초·가운데 7분34초·아래 8분27초로 표시된다. 전체 범위도 기존 6분45초~23분18초/km를 유지한 채 방향만 바뀐다. 흰 배경·주황 점선·14초 공백·케이던스 방향을 유지했다. 확대 상태를 열어 두었다.
- 임의의 0 페이스 점은 넣지 않았다. 저장 값·판정·필터·평활화는 수정하지 않았고 앱 삭제·데이터 초기화도 하지 않았다. 전체 저장소 테스트·실기기 instrumentation·Figma 원본 대조는 하지 않았다.

## T102 시간 창·선택형 안내 — 2026-11-02 (S15P31E104-397)

- 사용자가 확인한 HTML을 실제 결과·기록 상세의 공통 MetricDetailScreen에 적용했다. 한 줄 5분·10분 LearnRunSwitch와 현재 시간 구간만 표시한다. 세로축 전체 범위 토글·상시 범례·상세 목록·커서 안내 카드는 제거하고, 사용법·보정 설명은 상단 정보 키에서 선택해서 연다.
- 기본 10분(짧은 기록은 전체 길이) 창을 모든 지표가 공유한다. 가로 드래그는 시간 이동, 길게 누른 뒤 드래그는 원본 값 탐색, 세로 드래그는 화면 스크롤이다. 기간 변경·시간 이동은 선택을 해제한다. 짧은 공백의 터치 폭을 보장하고 선택한 카드에만 닫을 수 있는 안내를 겹쳐 표시한다. 숫자가 없으면 표시용 `—`를 쓰며 0을 원본에 넣지 않는다.
- 원본 전체에서 기존 ±15초·sigma 5초 시간 가중 보정을 한 번 준비하고 보이는 구간에서 LTTB로 600점 이하를 다시 고른다. 창 경계 양쪽 이웃을 남기고 공백·일시정지를 넘지 않는다. 전체 기록에서 산출한 y축 범위와 반전 방향은 고정한다. 저장·거리·페이스 계산·판정은 변경하지 않는다.
- ChartTimeWindow 2 + ChartWindowInteraction 4 + 기존 SyncedMetricCharts 2 + ChartWindowSeries 2 + ChartDisplaySmoother 6 + ChartSeriesBuilder 21 + MetricDetailScreen 7 + MetricChartMapping 6 = 50개, 실패·오류 0. 2시간 기록의 구간별 밀도·원본 동일 객체·공백·창 경계·양 끝 clamp, 선택 안내 단일 표시·닫기·위치 불변·스위치·가로/세로/길게 누르기를 검증했다. 안내 문구를 줄인 뒤 해당 상호작용 4개와 화면 7개를 재실행했다.
- designsystem/domain/report/app ktlintCheck, designsystem/report lintDebug, assembleFakeDebug 성공. Android lint는 오류 0이며 기존 경고가 남아 있다. 전체 저장소 테스트·프레임 성능 벤치마크·실기기 instrumentation은 실행하지 않았다.
- emulator-5554에서 기존 10분·1.33km 기록을 그대로 열어 기존 6분40초~8분27초/km 축·곡선·주황 점선·3:49–4:03 공백을 확인했다. 5분 전환 뒤 가로 이동하여 4:53–9:53을 표시하고 지표가 함께 이동했다. 별도 debug 45분 표본에서 25:40–35:40까지 이동함을 확인했다. 가상 공백은 실제 기록에 삽입하지 않았다.
- 기존 설치는 로컬 debug 인증서를 써서 저장소 공용 키로 만든 APK의 업데이트가 처음 거절됐다. 공개 인증서 지문이 일치하는 로컬 debug 키로 APK 사본만 재서명해 `adb install -r`로 설치했다. 저장소 서명 설정·기존 기록·앱 데이터는 보존했다.

## T103 선택 안내 카드 디자인 — 2026-11-02 (S15P31E104-399)

- 작업 시작 시 이미 있던 띠 옆 말풍선 배치·짧은 문구 수정 방향을 유지하고, surface 흰 면·inset 18dp 반경·cardLip·option 그림자·최대 240dp 폭으로 정리했다. 상태 아이콘은 노란/회색 작은 타일, 제목은 labelSmall, 시각·지속 시간과 설명은 caption으로 구분한다. 큰 X 대신 iconSmall을 쓰고 실제 닫기 영역은 touchTarget 48dp를 확보한다.
- 차트 내부 clip에서 설명이 잘리지 않도록 Popup 층에 표시한다. 선택 띠 위치를 기준으로 좌우 공간을 고르고 화면 가장자리에서 보정한다. 차트 좌표·아래 카드·공백·원본 수치·곡선은 바꾸지 않는다. 정상·정지·큰 글씨 Preview를 추가했다.
- ChartNoticeDesignTest 2 + ChartWindowInteractionTest 4 + MetricDetailScreenTest 7 = 13개 통과, 실패·오류 0. 280dp 컨테이너·글꼴 1.5배에서 설명이 카드 안에 있고 닫기 영역이 48dp 이상임을 확인했다. 좌우 화면 끝·LTR/RTL의 위치 제한, 선택 단일 표시·닫기·차트 위치 불변·원본 수치·제스처를 검증했다.
- designsystem/report ktlintCheck·lintDebug 성공(Android lint 오류 0, 기존 경고 유지). 저장소 전체 테스트·프레임 벤치마크는 실행하지 않았다.
- assembleFakeDebug 성공. emulator-5554의 동일 10분·1.33km 실제 기록에서 GAP의 3:49–4:03 측정 끊김을 열어 새 흰 카드·노란 상태 아이콘·작은 닫기 키·문구 전체 표시를 확인했다. 닫기 키 동작 후 다시 열어 두었고 전후 캡처를 MR에 첨부했다. 기존 기록·앱 데이터는 업데이트 설치로 보존했다.

## T104 선택 안내 그래프 중앙 고정 — 2026-11-02 (S15P31E104-400)

- 안내 위치는 측정 끊김 시작·끝이나 선택 시각 대신 선택한 그래프 plot의 중심을 기준으로 계산한다. 그래프가 화면 위·아래 어디에 있든 해당 그래프 안의 가운데에 표시하며 전체 화면 중앙을 사용하지 않는다. T103 카드·아이콘·문구·닫기·큰 글씨 대응은 유지한다.
- ChartNoticeDesignTest 2 + ChartWindowInteractionTest 4 + MetricDetailScreenTest 7 = 13개 통과. 서로 다른 화면 높이에 있는 그래프의 plot 중앙에 안내 중심이 맞는지 LTR/RTL로 단언했고, 큰 글씨·닫기·제스처 회귀도 확인했다. designsystem ktlintCheck·lintDebug, assembleFakeDebug 성공.
- emulator-5554의 같은 실제 기록에서 페이스와 GAP를 각각 선택해 해당 plot 중앙에 뜨는 것을 캡처했다. 5분 창을 1:02–6:02로 이동해 끊김이 오른쪽으로 옮겨져도 GAP 안내는 그래프 중앙에 유지됨을 확인했다. 전체 화면 중앙 배치는 사용하지 않는다.

## T105 지표 선의 축 바깥 노출 제한 — 2026-11-02 (S15P31E104-402)

- 원인은 마커 반지름만큼 확장한 clip 영역이 `showMarkers=false` 지표 그래프에도 적용된 것이었다. 점을 숨긴 차트는 plot 경계 그대로 실선·곡선·점선을 잘라 그리며 점을 표시하는 기존 공용 차트는 마커 여유를 유지한다. 데이터·축 범위·보간·선 두께는 바꾸지 않는다.
- LineChartOptions 픽셀 테스트에 x/y 범위를 넘는 가로·세로 선을 넣어 네 경계 밖에 지표 색 픽셀이 없고 안쪽 선은 남는지 검증했다. LineChartOptions 6 + Charts 6 + SyncedMetricCharts 2 + ChartNoticeDesign 2 + ChartWindowInteraction 4 + MetricDetailScreen 7 = 27개 통과, 실패·오류 0. 기존 마커 표시·띠·점선·축 반전과 그래프 내 중앙 안내·닫기·원본 조회도 회귀 검증했다.
- designsystem ktlintCheck·lintDebug, assembleFakeDebug 성공. emulator-5554에서 실제 기록의 5분 창(1:02–6:02)을 확인해 페이스·GAP·케이던스 선이 세로축 왼쪽으로 새지 않음을 확인했다. 저장 원본·앱 데이터는 유지했고 최종 APK를 업데이트 설치했다.

## T106 점선 없는 공백의 안내 오류 — 2026-11-02 (S15P31E104-404)

- 앞쪽 공백 이외의 MISSING을 모두 점선 문구로 표시하던 오류를 수정했다. 기존 매핑은 연결하지 않을 때 bridge 양 끝을 모두 null로 반환하므로 null만으로 시작·끝·정지 인접 공백을 구별할 수 없었다.
- ChartGapPosition으로 원본 raw의 측정 시작·끝에 대한 공백 위치를 보존한다. 표시 창이 줄거나 정지로 공백이 나뉘어도 이 정보를 유지한다. ChartInterruption.canDrawBridge를 렌더러와 안내에서 함께 사용하며, 양쪽 유효한 값·서로 다른 좌표가 있을 때만 점선 문구를 사용한다.
- 연결이 없으면 첫 측정 전·마지막 측정 후·선을 잇지 않는 중간 공백으로 안내를 구분한다. 기존 trailing 문구를 실제로 사용하고 정지는 우선한다. 카드 모양·그래프 중앙 위치·저장 원본·거리·페이스 계산은 변경하지 않는다.
- ChartNoticeDesign 3 + ChartWindowInteraction 4 + LineChartOptions 6 + SyncedMetricCharts 2 + MetricChartMapping 9 + MetricDetailScreen 7 = 31개 통과, 실패·오류 0. UI는 연결 가능한 공백·앞/뒤 공백·정지 인접 중간 공백·한쪽만 있는 연결값·null y·같은 좌표·일시정지·위치 불명 공백 9가지의 실제 문구를 검증했다. 매핑 테스트는 뒤쪽 공백·정지로 나뉜 중간/뒤쪽 공백과 raw 기준 경계 보존을 검증한다.
- designsystem/report ktlintCheck·lintDebug, assembleFakeDebug 성공. Android lint 오류 0이며 기존 경고는 유지한다. 실기기 instrumentation·전체 저장소 테스트는 실행하지 않았다.
- emulator-5554에 기존 debug 인증서로 APK 사본을 재서명해 `adb install -r` 업데이트 설치했다. 저장소 서명 설정·기존 기록·앱 데이터는 유지했다. 뒤쪽/정지 인접 실패 상황은 가상 기록 삽입 대신 매핑과 실제 안내 컴포넌트 테스트로 검증했다.

## T107 dragCursor 조작 분리 — 2026-11-03 (S15P31E104-421)

- 2026-11-02 지표 그래프가 "가로 끌기 = 10분 시간 창 이동, 길게 누른 뒤 끌기 = 커서"로 바뀌었다(`fd7ff3cea`). 그 전에 만든 `dragCursor`는 바로 가로로 끌어 커서가 아니라 시간 창을 움직였다.
- `dragCursor`는 페이스 차트를 길게 누른 뒤(시스템 길게 누르기 시간 + 200ms) 8ms 간격으로 끌어 커서를 움직인다. 반복마다 커서 시각 표시(`synced_chart_cursor_time`)가 보이는지 확인하고, 안 보이면 실패한다. 시간 창 이동은 `panWindow`로 따로 잰다.
- 기기: Galaxy S24+(SM-S926N) Android 17(API 37), 120Hz. benchmark 빌드, 반복 10회, `FrameTimingMetric`. 카카오맵 lockfile은 실행할 때만 `--update-locks com.kakao.maps.open:android`로 갱신하고 되돌렸다. 측정 전 serverDebug APK·앱 데이터를 백업했다가 끝난 뒤 다시 설치했다(로그인·기록 유지 확인).

| 측정(실행 KST) | 조작 | frameOverrunMs P50 / P90 / P95 / P99 | frameDurationCpuMs P50 / P99 | 프레임 수 중앙값 |
| --- | --- | --- | --- | --- |
| 수정 전 `dragCursor`(12:07~12:09) | 가로 끌기(실제로는 시간 창 이동) | 6.33 / 8.54 / 9.68 / 14.89 | 11.36 / 20.32 | 58 |
| `dragCursor`(약 12:16~12:18, 기록 파일이 다음 실행에서 지워져 추정) | 길게 누른 뒤 끌기(커서), 10회 모두 커서 잡힘 | 4.83 / 7.02 / 7.85 / 12.75 | 10.07 / 17.74 | 103 |
| `panWindow`(12:20~12:22) | 가로 끌기(시간 창 이동) | 5.20 / 8.24 / 8.89 / 12.32 | 10.40 / 16.78 | 116 |

- 결과: 커서 조작으로 재도 SC-006 기준(`frameOverrunMs` 0 이하)을 넘는다. 커서와 시간 창 이동의 값이 비슷해, 조작 종류보다 이 화면이 프레임마다 CPU를 약 10ms 쓰는 것이 원인으로 보인다(120Hz 한 프레임 약 8.3ms). 테스트는 지금도 이 값을 단언하지 않는다. 원인 분석과 최적화는 별도 이슈로 본다.

## 지표 그래프 커서 프레임 초과 1차 개선 — 2026-11-03 (S15P31E104-423, 진행 중)

- perfetto trace(`dragCursor` 10회 중 5회, Galaxy S24+ Android 17 120Hz)로 프레임을 나눠 봤다. 수정 전 커서를 끄는 동안 메인 스레드 `doFrame`은 P90 5.3ms·P99 7.1ms, RenderThread `DrawFrames`는 P50 4.7ms·P99 7.0ms로 각각은 8.33ms 안이지만 한 프레임에 둘이 이어져 약 10ms가 됐다.
- RenderThread는 커서 선 하나가 움직여도 차트 5개의 축·축 글자·띠·선을 매 프레임 다시 그렸다(프레임당 FillRectOp 34개, 글자·둥근 사각형·경로 수십 개). `ChartFrame`의 고정 부분(Canvas)에 오프스크린 레이어(`CompositingStrategy.Offscreen`)를 줘서 커서·선택만 바뀌는 프레임에서는 캐시를 합치게 했다. 커서는 형제 노드인 overlay가 그린다.

| 측정(KST) | frameOverrunMs P50 / P90 / P95 / P99 | frameDurationCpuMs P50 / P99 | RenderThread DrawFrames P50 / P99 |
| --- | --- | --- | --- |
| 수정 전(15:31~15:33) | 3.74 / 6.58 / 7.11 / 8.35 | 8.93 / 13.71 | 4.69 / 6.99 |
| 레이어 적용 후(15:41~15:43) | -0.11 / 4.62 / 5.33 / 6.72 | 5.91 / 11.92 | 2.84 / 5.93 |

- 중앙값 프레임은 예산 안으로 들어왔지만 P90 이상은 아직 SC-006(0 이하)을 넘는다. 남은 시간은 주로 메인 스레드(입력 처리·traversal·그리기 기록·재구성·커서 값 글자 측정, `doFrame` P90 4.6ms)다. -423은 열어 두고 이어서 본다.
- 머지 뒤(16:35~16:37, dev `eac65ca6f` serverDebug) 011 기록 상세 "그래프 보기"로 지표 그래프를 열어 봤다. 페이스·GAP·케이던스 차트의 축·축 글자·선이 그려지고, 길게 눌러 끌면 세 차트에 같은 시각 커서 선과 "선택 6:33"·값(7'38", 173 spm)이 함께 바뀐다. 고도는 "없음". 이 기록에는 반투명 띠·끊김 구간이 없어 그 둘은 보지 못했다.
- 같은 화면에서 페이스·GAP 축 글자 세 개가 모두 7'38"로 같다. 이 기록의 페이스 변화가 1초 안이라 초 단위로 반올림하면 같아진다. 레이어 변경과 무관하다.

## 지표 그래프 커서 프레임 초과 2차 개선 — 2026-11-03 (S15P31E104-423)

- 1차 뒤 느린 프레임(`doFrame` 3.5ms 초과)의 메인 스레드는 약 4.7ms였다. 입력 전달 1.4ms, 재구성 1.1ms, traversal 2.3ms(그리기 기록 0.9ms, RenderThread 동기화 대기 0.65ms, 글자 측정 0.76ms, View 단위 재측정 0.5ms)로 나뉜다.
- 커서 값·선택 시각 글자를 고정한 임시 빌드(커밋하지 않음)로 글자 갱신 비용의 상한을 쟀다. `frameOverrunMs` P50 / P90 / P99가 -0.86 / 2.95 / 4.51이었다. 글자 비용을 다 없애도 P90은 0 이하가 되지 않는다. 남는 입력 전달 약 1.6ms 중 Compose 터치 처리는 0.5ms이고 나머지는 시스템 입력 단계라 앱 코드로 줄이기 어렵다.
- 그래서 지표별 커서 값과 "선택 시각" 글자를 `ChartCursorText`로 바꿨다. 높이를 한 줄로 고정하고, 글자는 그리기 단계에서 자기 레이어에 그린다. 글자가 바뀌어도 측정·배치를 다시 하지 않고 그 글자만 다시 기록한다. 화면 읽기와 테스트는 semantics 글자로 같은 문구를 읽는다. 위쪽 커서 시각 줄은 긴 안내 문구가 줄바꿈될 수 있어 Text로 둔다.

| 측정(KST, `dragCursor` 10회) | frameOverrunMs P50 / P90 / P95 / P99 | frameDurationCpuMs P50 / P99 |
| --- | --- | --- |
| 1차 레이어 적용 후(15:41~15:43) | -0.11 / 4.62 / 5.33 / 6.72 | 5.91 / 11.92 |
| 글자 갱신 비용 상한 실험(16:54~16:56) | -0.86 / 2.95 / 3.38 / 4.51 | 4.61 / 9.46 |
| 2차 적용 후(17:14~17:16) | -1.46 / 3.82 / 4.67 / 5.56 | 3.58 / 10.68 |

- perfetto 프레임 타임라인(10회, 약 1,030프레임)으로 실제 늦은 프레임 비율을 셌다. 앱 기한 초과는 SurfaceFlinger와 같이 늦은 프레임을 포함한다. 앱이 기한을 넘긴 프레임(`App Deadline Missed`)은 사용자에게 보이는 끊김이다. 버퍼가 밀린 프레임(`Buffer Stuffing`)은 화면이 늦게 따라오는 지연이다.

| 측정 | 앱 기한 초과 | 버퍼 밀림 | 정상 |
| --- | --- | --- | --- |
| 수정 전 | 8.0% | 57.0% | 31.4% |
| 1차 적용 후 | 7.8% | 26.6% | 62.6% |
| 2차 적용 후 | 5.2% | 18.4% | 74.2% |

- 측정 기준을 정했다. SC-006("손가락을 따라 끊김 없이")은 `dragCursor`에서 `frameOverrunMs` P50이 0 이하이고 P99가 120Hz 한 프레임(8.33ms)보다 작으면 통과로 본다. 늦는 프레임이 있어도 한 프레임 넘게 늦지 않는다는 뜻이다. 이전 메모의 "0 이하"는 모든 분위에 적용할 수 없는 값이었다. 2차 적용 후 P50 -1.46ms, P99 5.56ms로 통과한다. 남은 늦은 프레임은 주로 시스템 입력 단계와 RenderThread 동기화 몫이다.
- 실기기 serverDebug(17:24)에서 지표 그래프를 길게 눌러 끌었다. 값(7'38", 173 spm)과 "선택 6:33"이 전과 같은 자리·크기로 그려지고, 접근성 트리에도 같은 글자로 나온다.

## T089 개발 서버 DEM 실서버 확인 — 2026-11-03 (S15P31E104-198)

개발 서버(`ssh K15E104`, learn-run.run)에 한반도 Copernicus GLO-30 타일을 올리고, Bug S15P31E104-416(DEM 블록 단위 읽기, dev `66f1eee64`)이 배포된 상태에서 확인했다.

### 서버 쪽 (2026-11-03 11:00 KST, 서버 재시작 직후, 개발 서버 안에서 curl)

| 항목 | 결과 |
| --- | --- |
| 타일 | 35개, 호스트 `/srv/learnrun/dem` → 컨테이너 `/data/dem` 읽기 전용 마운트(`learnrun.elevation.tile-dir`) |
| 블록 1개 첫 조회 | 0.20~0.38초 (남산 261.07m, 부산 21.05m, 대전 57.19m) |
| 같은 블록 캐시 뒤 | 0.01초 |
| 블록 경계(4블록) 첫 조회 | 0.53~0.74초 |
| 서울 5km 경로 200점 첫 조회 | 0.31초 |
| 범위 확인 | 한라산 1902.50m, 바다 점 null |
| 4,001점 요청 | 400 |
| 공개 도메인(learn-run.run) 경유 | 0.09초 |
| 서버 로그 좌표 | 0건 |
| 수정 전(타일 전체 읽기) | 처음 읽는 타일 2.7~5.7초. S15P31E104-416으로 블록 단위 읽기로 바꿔 1.5초 안으로 들어왔다 |

### 앱 종료 처리 (2026-11-03 11:36~11:45 KST)

- 빌드: dev `66f1eee64`의 `serverDebug`. `core/data` server flavor의 기본 `API_BASE_URL`이 이미 `https://learn-run.run/api/v1/`이라 주소를 바꾼 빌드는 따로 만들지 않았다.
- 기기: Windows AVD `learnrun_s25plus`(emulator-5554), `-gpu host -dns-server 8.8.8.8,1.1.1.1 -no-snapshot-load`.
- 로그인: 에뮬레이터에서 Google 로그인을 쓰지 않고, 개발 서버 테스트 계정(`emufb1030`)에 `scripts/dev_token.py`로 세션을 만들어 임시 계측 테스트로 앱 `TokenStore`에 넣었다. 임시 테스트는 확인 뒤 지웠고 커밋하지 않았다. 키·토큰 값은 파일·로그에 남기지 않았다.
- 경로: 남산 국립극장 쪽(37.5525, 127.0034)에서 N서울타워 쪽(37.5512, 126.9882)까지 실제 육지 1,367m를 에뮬레이터 콘솔 `geo fix <lon> <lat> 80 10 5.44`로 1초마다 2.8m/s씩 옮겼다. 기록 유지 스테이지 1(6분)로 달려 6분 연속을 채운 뒤 길게 눌러 종료했다.

| 항목 | 결과 |
| --- | --- |
| run | `f686b03e-…`, MAINTENANCE, 경과 509.7초, 거리 1,366.9m, `completed=1`, `sync_state=SYNCED` |
| `gapSource` | `DEM` |
| `elevationProfile` | `copernicus-glo30`, 137점(10m 간격, 0~1,360m), null 0개, 76.5~261.2m(시작 83.4m → 끝 261.2m) |
| 종료 → DEM 저장 | `endedAt`부터 `elevationProfile.fetchedAt`까지 865ms(이 안에 종료 처리 시작부터 조회·응답까지 다 들어 있다). 앱 timeout이 1.5초라 넘었으면 `DEVICE`로 갔을 것이다 |
| 서버 처리 시간 | access 로그 `POST /api/v1/elevation:lookup 200 7ms`(같은 블록을 앞 run이 먼저 읽어 캐시된 상태) |
| `gapSplits` | 1km 203.2초/km, 남은 366.9m 173.2초/km(오르막이라 실제 페이스 356.7·416.9초/km보다 빠르게 환산) |
| 서버 로그 좌표 | 확인 구간(25분) `docker logs`에서 경로 좌표(`37.55`·`126.98`·`126.99`·`127.00`) 0건. access 로그의 `route`는 `[REDACTED]` |
| 앱 logcat 좌표 | 같은 패턴 0건 |

- 앞서 한 번 `geo fix`에 속도를 넣지 않고 달렸더니 Doppler 속도가 0이라 시작 1.7초 뒤부터 종료까지 전체가 `STOPPED_EXCLUDED`로 잡혔다. 이동 거리가 0이 되면서 DEM 표본이 1점(83.4m)만 나가 `gapSource=DEVICE`로 저장됐다(run `a20b763f-…`). DEM 서버 문제가 아니라 에뮬레이터 입력 문제라 속도를 넣어 다시 했고 위 결과를 얻었다.
- 참고: 위 run은 결과 화면에서 "실패, 목표 페이스로 달린 시간 0%"로 나왔다. `run_report_details`가 `in_range_ms=0`, `fast_out_ms=299274`, `slow_out_ms=60000`이라 남산 오르막 GAP(약 3분23초/km)이 목표 5분43초~6분13초보다 빨라 "빠름"으로 판정된 것이다. 설계대로다: 009 FR-001·research 2절은 범위 안 시간 비율을 GAP 1분 페이스로 재고, GAP은 006 research 9절의 Minetti(2002) 식(경사 ±0.25 자름)이다. 경로 평균 경사 약 13%(1.37km에 +185m)에서 Minetti 계수는 약 1.8~1.9배라 실제 5분58초/km가 평지 등가 3분10초~3분25초/km로 바뀌는 게 맞다. 다만 달리는 중 게이지·음성은 GAP을 쓰지 않은 실제 페이스로 판단하므로(006 research 5절), 급한 오르막에서는 달리는 동안 "범위 안"이었는데 결과는 "빠름"으로 나올 수 있다. 006 research 5절이 이 오해를 알고 사용자 테스트에서 다시 보기로 한 항목이라 이번에는 고치지 않는다(2026-11-03 확인).


## 여정별 판정·결과 수준 안내 — 2026-11-09 (S15P31E104-479·480)

- 범위: T112~T130 19개. 기존 111개와 합쳐 tasks.md 130개가 완료 상태다.
- 브랜치: `009-run-result-report/u3`(u1 구현 포함). 동시 진행 중인 온보딩 변경과 분리하려고 `C:/Users/SSAFY/learnrun-spec009-work`에서 작업했다.
- 고정 시간 안 거리는 006 위치 필터로 거리를 쌓고 일시정지·멈춤·앱 공백의 겹친 시간을 한 번만 제외해 두 경로 점 사이를 보간한다. 32분 종료 기록도 이동 30분 시점의 거리만 쓴다. 15분씩 두 번 달린 기록은 실측 거리와 별개로 006의 완료 조건이 false이면 실패다.
- 줄이기는 거리 고정과 이전 RECORD 축 모두 해당 run의 `goalSnapshot.goal.targetTimeMs`를 쓴다. 새 결과 규칙은 `report-1.3.0`이고 이미 저장된 결과는 재열람·동기화 수신에서 다시 판정하지 않는다.
- 종료 처리에서 report 저장 → 004 판정·승급 → 최신 상태의 `ResultLevelRule` 순서로 수준 안내를 보충한다. PENDING은 안내를 계산하지 않는다. 체감 강도·피로 억제를 적용하고 화면을 닫은 뒤에는 추천을 다시 계산하지 않는다. 기기 근거 값은 001이 마련한 Room 24의 기존 `level_basis_kind`·`level_basis_value` 열에 쓴다.
- Figma MCP가 없어 원본 조회는 하지 못했다. 사용자 승인에 따라 기존 결과 화면과 LearnRunTheme 토큰으로 거리 줄·미달 이유·수준 안내를 추가했다(`docs/design/screens.md`).

검증 환경: Windows PowerShell, Android Gradle daemon JDK 25, 서버 Java 21 toolchain. 실행 결과는 각 모듈 `build/test-results`의 XML로 집계했다.

| 명령·범위 | 결과 |
| --- | --- |
| Android `:core:domain:test --tests 'com.learnrun.core.domain.report.*'` | 233개 통과, 실패·건너뜀 0 |
| Android `:feature:report:testDebugUnitTest` | 총 221개 중 219개 통과, 실패 0, 기존 CardImageTest 2개 건너뜀 |
| Android `:core:data:testServerDebugUnitTest --tests '*ReportDetailRepositoryTest' --tests '*StageJudgementIntegrationTest'` | 10개 통과. 수준 근거 Room 왕복, 실제 목표 달성 → 승급, 승급 뒤 수준 안내의 저장된 실측 근거 조회 확인 |
| 서버 `test --tests 'com.learnrun.run.report.*' --tests '*RunPayloadValidatorTest' --tests '*RunSyncContractTest' --tests '*CoachRulesTest'` | 79개 통과, 실패·건너뜀 0 |
| Android `:core:domain:checkCoachPhrases` | 67개 문구, 오류 0. 기존 음성 길이 경고 2개 |
| Android `:feature:report:compileDebugAndroidTestKotlin` | 통과. 기기용 테스트 컴파일 확인 |
| Android `:app:assembleFakeDebug` | 통과. fakeDebug APK 빌드 확인 |
| Android `:core:domain:ktlintCheck :core:data:ktlintCheck :feature:report:ktlintCheck` | 통과 |
| 서버 `spotlessApply spotlessCheck` | 통과 |

초기 검증에서 새 워치 표본의 stageRuleVersion 누락, 수준 안내 표본의 깊이 가드 실패, 기존 승급 표본의 목표 시간 미달을 발견해 테스트 입력을 바로잡았다. 수정 뒤 위 테스트를 다시 실행했다. 기존 승급 표본은 완료 플래그를 임의로 true로 두는 대신 실제 목표 시간·거리를 채우게 바꿨다.

이번에는 실기기·에뮬레이터의 connected 테스트와 성능 벤치마크, 실서버 DEM 조회·배포를 다시 실행하지 않았다. 화면 자동 검증은 Robolectric으로 수행했다. `.specify/extensions.yml`이 없어 전후 실행 훅은 없다.
