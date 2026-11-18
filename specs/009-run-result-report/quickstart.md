# 009 검증 시나리오

006 없이 001 `SampleRunGenerator` 기록과 009 `ReportGoldenSamples`로 검증한다. 모든 시나리오는 seed `9009`, clock `2026-10-20T06:00:00Z`, `Asia/Seoul`, 목표 페이스 범위 `fast=360, slow=420`(초/km)를 기본으로 한다. DEM은 테스트에서 `FakeElevationRepository`(고정 고도 또는 `Unavailable`)로 바꾼다.

## 준비

```bash
cd android
./gradlew :core:domain:test --tests "com.learnrun.core.domain.report.*"
./gradlew :feature:report:testDebugUnitTest
./gradlew :core:data:testServerDebugUnitTest --tests "*UploadHold*"            # 짧은 기록 전송 보류
./gradlew :feature:tracking:testDebugUnitTest --tests "*ShortRunHold*"   # 006 종료 연동
./gradlew :feature:report:connectedDebugAndroidTest     # Compose UI, 에뮬레이터 API 28·37
./gradlew :benchmark:connectedBenchmarkAndroidTest      # 실기기 release 빌드
cd ../server
./gradlew test --tests "com.learnrun.elevation.*" --tests "*ReportConsistencyValidator*"
```

기대: 모든 테스트 통과. 같은 seed로 두 번 돌려도 결과 값이 같다.

카카오맵으로 경로 지도를 보려면 `android/local.properties`에 `learnrun.kakaoNativeAppKey=<네이티브 앱 키>`와 `learnrun.kakaoMapEnabled=true`를 넣고 ARM 실기기에서 debug 빌드로 실행한다. 키와 플래그는 커밋하지 않는다. 플래그 기본값은 false이고, 001이 카카오맵 사용을 정하기 전까지 release 빌드는 플래그를 켜지 않는다(research 5절). 카카오 개발자 콘솔에 Android 플랫폼(패키지명)과 debug·release 키 해시를 등록해야 지도가 뜬다(콘솔 세부 절차는 확인 필요, research 5절). 플래그가 꺼져 있거나(키가 있어도) 키가 없거나 x86_64 에뮬레이터·테스트에서는 지도 배경 없는 `RouteCanvas`로 그린다.

실행 결과는 `specs/009-run-result-report/verification.md`에 명령, 실행 일시, 기기·API 레벨, 통과·실패 수, 벤치마크 중앙값·P90, 표와 다른 항목을 남긴다.

## SC-002 손계산 표본 10개

`ReportGoldenSampleTest`가 표본마다 손계산 값과 비교한다. 비율은 소수 넷째 자리, 변동계수는 넷째 자리까지 같아야 한다.

| 표본 | 입력 요지 | 기대 비율 / 변동계수 / 통과 | 대응 |
| --- | --- | --- | --- |
| `G01_IN_RANGE_88` | 1분 창 25개 중 22개 범위 안, MAINTENANCE | 0.8800 / 구간 값대로 / true, 화면 "88% · 기준 70%" | US1-1 |
| `G02_IN_RANGE_65` | 창 20개 중 13개 | 0.6500 / - / false, 고칠 점 보임 | US1-2 |
| `G03_UNEVEN_SPLITS` | 창 25개 중 24개, 1km GAP 330·360·300·370·310초 | 0.9600 / 0.0817 / true, 고칠 점 `VARIATION` | US1-3 |
| `G04_BOUNDARY_70` | 창 20개 중 14개 | 0.7000 / - / true | FR-003 |
| `G05_BOUNDARY_696` | 범위 안 835초 / 판정 1200초 | 0.6958 / - / false, 화면 "69%" | research 2절 |
| `G06_RECORD_FAIL` | RECORD 5km 31:00 도전, 비율 0.80, 5km 도달 이동 31:20 | 0.8000 / - / false, 실측 1,880,000ms 저장 | US1-10, FR-035 |
| `G07_RECORD_PASS` | 같은 도전, 비율 0.75, 도달 30:50 | 0.7500 / - / true | FR-035 |
| `G08_PAUSES` | 12분에 일시정지 2분, 20분에 `segments` `STOPPED_EXCLUDED` 1분, 25분에 `SIGNAL_LOST` 20초 | 일시정지·멈춤 시간이 판정 시간에서 빠지고 끊김에서 창이 끊긴 값 | FR-001 |
| `G09_NO_DEM` | DEM `Unavailable`, 006 기기 고도 `gapSplits` 있음 | 006 `gapSplits` 그대로, `gapSource=DEVICE`, 고도 그래프 "없음". 기기 고도도 없는 변형은 원 페이스·`gapSource=NONE` | Edge(고도 없음) |
| `G10_SHORT_400M` | 004 목표 400m 달성, 이동 2:40 | 정상 판정, 완주 구간 0개라 변동계수 null | US1-8, FR-006 |

## US1 결과 화면

AI 대기 → 완료 전환은 일반 폭·좁은 폭·큰 글꼴에서 확인한다. 한 문장과 최대 길이 두 문장 모두 대기 카드와 높이가 같고 다음 항목의 y 좌표가 유지돼야 한다. 실패·시간 초과 상태가 되면 카드를 접는다(S15P31E104-277).

AI 미동의 기록은 010의 "설정에서 AI 피드백을 켤 수 있어요" 안내와 "설정 열기"를 보인다. 설정 열기는 기존 개인정보·동의 화면으로 이동하고 뒤로 가면 결과로 돌아온다. 설정에서 동의를 켜고 돌아오면 안내가 사라지고 그 run의 AI 자리는 비어 있다. 진입·노출 반응과 polling은 생성하지 않는다. 무효 측정·운영자 감춤·피드백 없음에는 이 안내를 표시하지 않는다(S15P31E104-276).

| 시나리오 | fixture | 기대 결과 | 대응 |
| --- | --- | --- | --- |
| 섹션 순서 | 001 `MAINTENANCE` + 피로 신호 + XP 적립 | (2026-11-16 변경, FR-008) 기록 종류(XP 합계) → 기록 → 판정 → 페이스 흐름 → 달린 경로 → 피로도 → 코치 → 체감 강도 → 오늘의 한 장 순, 맨 아래 "공유하기". 점수·별·"자세히 보기" 없음 | US1-4, FR-008 |
| 구간 페이스 고르기 | `G03_UNEVEN_SPLITS` | 판정 줄에 "구간 페이스 차이 8%"와 "들쭉날쭉", 통과 표시는 비율로만 정해짐 | US1-3, FR-002 |
| DEM GAP 확정 | 경사 기록 + DEM 고정 고도 fake | 종료 처리가 006 `GapCalculator`로 `gapSplits`를 한 번 쓰고 `gapSource=DEM`, 008 `FatigueFinalizer.finish`는 그 뒤 한 번 | research 6절 |
| 비교 대상 처음 넘음 | `MILESTONE_MARATHON`(누적 41.5km + 1km) | 이정표 `celebratedAt` null → 축하 1회 후 `MARK_CELEBRATED` sync, 재열람·이미 축하한 대상 → 축하 없음 | US1-5, FR-011 |
| 첫 측정 | 001 `FIRST_VALID` | 비율·통과 비움, 003 결과 흐름으로 이동 | US1-6, FR-005 |
| 케이던스 없음 | 001 `NO_CADENCE` | 케이던스·걸음 수 "측정 안 됨" | US1-7, FR-009 |
| 무효 측정 | 001 `INVALID_ASSESSMENT` | 무효 이유·해결 방법·"다시 재기"만, 체감 강도 없음 | US1-9 |
| 경로 지도 | 001 `MAINTENANCE`, 앱 키 없음 / 키 있음·플래그 off / 키 있음·플래그 on(ARM 실기기 debug) | 키 없음·플래그 off·에뮬레이터·release 빌드: `RouteCanvas`로 출발·도착·끊긴 구간. 키 있음·플래그 on: 카카오맵 위에 같은 표시. 서버로 경로 좌표를 보내는 요청 없음 | FR-008, research 5절 |
| 짧은 기록 | `SHORT_300M`(실패) | 판정 없음, "저장할까요?". 종료 직후 그 run의 `START` 외 outbox 행이 나가지 않음. 보관·응답 없이 닫기 → 전송. 버리기 → 로컬 기록·outbox 삭제, 서버 요청 없음. 결과 화면에서 프로세스 종료 → 다음 실행 때 전송, 복원된 결과 화면에 질문 없음. 이미 종료 영역이 서버에 반영된 기록은 버리기여도 지우지 않고 "판정 없이 보관" 문구. 시작 때 보낸 `START`가 전송 중일 때 버리기 → 그 행은 남고 늦게 온 ack는 무시 | FR-006, research 15절 |
| 짧은 기록 예외 | `G10_SHORT_400M`(004 목표 400m 달성) | 보류 없음, 정상 판정 | FR-006 |
| 3분 미만 러닝 | 이동 2:30, 거리 400m, 004 목표 미달성 | 결과 화면 없이 홈, "3분 미만 러닝은 저장하지 않아요". 로컬 기록 삭제, 서버 요청 없음 | FR-006 |
| 판정 중 | RECORD 도전, 종료 처리가 아직 report를 쓰지 않음(진행 중·실패 fake) | 통과 자리 "판정 중", 실측 자리 "계산 중" | FR-036 |
| 3초 표시 | 2시간 기록, DEM 1.4초 지연 fake | 종료 → 판정 줄·경로·요약·고칠 점 그려짐 3초 이내 | SC-001 |
| 칼로리 | 001 `NO_WEIGHT`, 5km 30분 | MET 9.991, 65kg, 324.7kcal(±0.1), `weightSource=DEFAULT` | FR-010 |

`ReportBenchmark.finishToResult`가 SC-001 시간을 잰다. 기대: 중앙값 3초 이내, P90도 3초 이내.

## US2 체감 강도

| 동작 | 기대 결과 | 대응 |
| --- | --- | --- |
| "힘들어요" 탭 | `perceivedExertion=4`, 표정 강조 | US2-1 |
| 고르지 않고 닫기 | null로 저장, 011 상세에서 입력 가능 | US2-2, FR-015 |
| 다른 표정으로 변경 | 새 값으로 바뀜. 화면을 나간 뒤에는 011에서만 변경 | US2-3 |
| 4~5 선택 | 추천이 다시 계산돼 `CHALLENGE` 억제(`RPE_HIGH`) | US2-4 |

## US3 고칠 점·추천

`ImprovementSelectorTest`, `RecommendationPolicyTest`.

| 입력 | 기대 결과 | 대응 |
| --- | --- | --- |
| 008 `CADENCE_DROP_15MIN` 기록 | 고칠 점 하나 "15분부터 케이던스가 떨어졌어요" | US3-1, FR-018 |
| `G03_UNEVEN_SPLITS` | "페이스를 고르게 가요" 하나 | US3-2 |
| 피로 없음, 변동 작음, 범위 밖 시간 10% 미만 | `report.fix.none` "지금처럼 달려요" 하나 | FR-017 |
| CHALLENGE, 비율 0.96, 억제 없음 | `CHALLENGE` 추천, 응답 버튼 없음, 004 예약 없음 | US3-3, SC-004 |
| 같은 조건 + 체감 5 | `MAINTENANCE`, reason `RPE_HIGH`, 다음 러닝 기록 도전 선택 가능 | US3-4, SC-004 |
| MAINTENANCE 기록 | `MAINTENANCE`, reason `NOT_CHALLENGE` | US3-5 |
| 010 fake 문장이 "다음엔 기록 도전" | 추천이 `MAINTENANCE`면 010이 버림, 고칠 점만 보임 | US3-6 |
| 추천을 보고 닫기 | `userChoice`·`chosenAt` null(응답 없음), 추천 내용 저장 | US3-7, FR-021 |
| 모든 표본 | 고칠 점이 정확히 1개 | SC-003 |

## US4 지표 그래프

(2026-11-16 폐기: 별도 지표 그래프 화면과 진입을 없앴다(FR-012·FR-022~FR-028, SC-006·SC-007). 맞바람 구간(`HEADWIND`)도 저장하지 않는다. 이 절은 더 실행하지 않는다.)

| 시나리오 | 기대 결과 | 대응 |
| --- | --- | --- |
| 페이스·케이던스·고도 기록 | 지표별 차트가 같은 시간축으로 쌓이고 한 차트에 단위가 다른 선이 없음 | US4-1, FR-022 |
| 20분 지점 탭 | 세로 커서와 페이스·GAP·케이던스·고도(·심박) 값, 값은 원본 시계열 값 | US4-2, FR-023 |
| 처음 1km, 15분 피로, 23~25분 `HEADWIND`, 30분 일시정지 | 네 띠 시작·끝이 기록 값(`segments` 포함)과 같음 | US4-3, SC-007 |
| 심박 일부를 나중에 채움 | 먼저 그린 뒤 Room 갱신으로 빈 구간이 채워짐 | US4-5, FR-027 |
| 워치 시각이 휴대폰보다 3초 빠른 기록(013이 보정해 저장) | 심박 점이 경로 점과 같은 시간축(±2초)에 놓이고 009가 다시 보정하지 않음 | FR-027 |
| 2시간 기록 | 지표당 표시 점 ≤ 600, `ReportBenchmark.dragCursor` 프레임 드롭 0 | US4-6, SC-006 |
| 011 상세에서 열기 | 같은 `SyncedMetricCharts` 화면(011 `LineChart` 기본형 위) | US4-7, FR-028 |

## US5 기록 카드

| 동작 | 기대 결과 | 대응 |
| --- | --- | --- |
| "오늘의 한 장" → 사진 선택 | 스테이지·달린 시간·"목표 페이스를 지킨 시간 N%" 미리보기 | US5-1 |
| 비교 문구 켜기 | 011 문구 추가 | US5-2 |
| 공유 | 공유 시트 열림, 3번 탭 이내, PNG에 EXIF 없음·좌표 문자열 없음 | US5-3, SC-008 |
| 사진 없이 닫기 | `AUTO` 카드 저장, 011 앨범 "자동" | US5-4 |
| 선택기 취소 | 자동 카드만 생성 | US5-5 |

## 화면 이동 (FR-037)

| 진입 | 닫기 후 |
| --- | --- |
| 러닝 종료 | 홈(스테이지), 뒤로 가기로 결과가 다시 열리지 않음 |
| 첫 측정·재측정 | 003 흐름(체감 강도·사다리 선택, 무효면 다시 재기) 뒤 홈 |

결과 화면은 006 종료 직후에만 연다. 011 상세는 결과 화면을 다시 열지 않고 같은 내용을 직접 보인다(2026-11-06). route는 `report/{runId}` 하나다.

## 서버

서버 테스트는 001 `ApiIntegrationTest`(Testcontainers PostgreSQL 16, Docker가 없으면 embedded PostgreSQL)와 `server/src/test/resources/elevation/`의 샘플 GeoTIFF 타일로 돈다. 샘플 타일은 테스트 코드(`DemSampleTiles`)가 만들 뿐 `local` profile에는 연결되지 않는다. 로컬 서버는 `LEARNRUN_ELEVATION_TILE_DIR`를 비우면 타일 0개로 떠서 모든 조회가 `503`이므로, `LAT_MIN=37 LAT_MAX=37 LON_MIN=126 LON_MAX=127 infra/dev-server/fetch-dem.sh <dir>`로 서울 부근 타일을 받아 그 폴더를 넘긴다. 한반도 전체 타일 적재·배포·실서버 확인은 EC2를 받은 뒤 한다(tasks Phase 9 T089).

```bash
cd server
./gradlew bootRun --args='--spring.profiles.active=local'
curl -s -X POST http://localhost:8080/api/v1/elevation:lookup \
  -H "Authorization: Bearer $DEV_TOKEN" -H "Content-Type: application/json" \
  -d '{"points":[{"latitude":37.5665,"longitude":126.9780},{"latitude":33.0,"longitude":125.0}]}'
```

기대: `200`, `dataset="copernicus-glo30"`, 첫 값은 숫자(샘플 타일 범위 안), 바다 점은 null. 샘플 타일 밖 점도 null이다. 4,001개 점은 `400`. `learnrun.elevation.tile-dir`를 비우거나 빈 디렉터리로 띄우면 `503`, `error.code="ELEVATION_UNAVAILABLE"`. 서버 로그에 좌표가 없다. `ReportConsistencyValidator` 테스트는 비율 0.69 + `passed=true`, RECORD 도전 실측 null + `passed=true`, 확정 비율 변경 mutation을 각각 422로 거절한다.

## report-1.4.0 변경 검증 (T131~T138, 구현 뒤 실행)

(2026-11-16 취소, S15P31E104-622) T131~T138을 하지 않아 이 절은 실행하지 않는다. 늘리기 판정은 실제 거리 ≥ 목표 거리다.

001 계약 1.7.0 필드가 들어온 뒤 검증한다. 아래는 새 검증 항목이며 기존 실행 결과를 뜻하지 않는다.

| 대상 | 입력·기대 결과 |
| --- | --- |
| 판정 엔진 | 완료·범위 85%·깊이 가드 통과, 목표 5km에서 판정 거리 4.97km·4.95km는 통과, 4.95km 바로 아래는 실패. 기록 유지·도전 동일 |
| GAP 거리 | 실제 4.88km·GAP 5.02km면 통과, 고도 없음이면 null·실제 거리로 실패. DEM → 기기 고도 → 없음 순서, 정지 제외·끝점 보간·30분 이후 제외 확인 |
| 처짐 저장 | 가드 실패 true, 통과 false, 미판정 null. 종료 저장 후 재열람·다른 기기 수신에서도 값 보존·재계산 없음 |
| 서버 | EXTEND 통과의 판정 거리 ≥ 목표 × 0.99, paceCollapsed=true이면 passed=false, GAP 음수 거절·0 허용. ReportRulesParityTest 버전·0.99 일치 |
| 이전 report | report-1.4.0 전은 예전 규칙으로 검사하고 재판정하지 않음. 1.7.0 전 paceCollapsed null은 기존 소거법 표시 |
| 결과 화면 | 미완료 → 처짐 → 범위 70% 미달 → 거리 부족 또는 목표 기록 미달 순서. 처짐·거리 부족 동시 실패는 처짐 이유. 실제 거리·기록 줄 항상 표시, 판정 거리가 다르면 "경사 반영 5.02km" 추가 |
| 거리만 부족 | 목표 5km·판정 거리 4.88km는 "페이스는 지켰지만 목표까지 120m 모자라요". 99% 통과 기준과 별개로 부족 거리는 원래 목표와 비교 |
| 회귀 | 줄이기 목표 기록, 버티기, 범위 폭 ±15초, 범위 안 70%, 깊이 가드 +30초 유지 |
