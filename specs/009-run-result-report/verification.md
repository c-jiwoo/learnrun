# 009 검증 기록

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
