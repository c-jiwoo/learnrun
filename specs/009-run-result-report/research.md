# 009 기술 결정

기준일: 2026-10-19. 공통 스택·동기화·시간 규칙은 001 [research.md](../001-foundation/research.md)를 따른다. 초안 값은 `shared/rules/report-rules.json`(`version: "report-1.0.0"`)에 두고 팀 확정 전 임시 값이다. 버전 관리 방식은 008 research 10절과 같다.

## 1. 판정 위치와 서버 역할

- **Decision**: 휴대폰 `core/domain/report`의 `ReportJudgementEngine`(001 `JudgementEngine` 구현)이 종료 직후 계산하고 001 report 영역에 한 번 쓴다. 서버는 다시 계산하지 않고 `ReportConsistencyValidator`로 관계만 검사한다: `passed`는 `inRangeTimeRatio ≥ 0.70`과 같아야 하고, RECORD 축 기록 도전은 실측 기록이 있고 `movingMs ≤ challengeGoal.targetTimeMs`여야 하며, 목표 페이스가 없으면 비율·통과가 null이어야 한다. 이미 저장된 비율·변동계수·통과·실측 기록을 바꾸는 mutation은 422 `REPORT_FINALIZED`로 거절한다.
- **Rationale**: SC-001 3초와 오프라인 표시에는 기기 계산이 필요하다. 001은 서버가 Android 모듈을 가져오지 않으므로 시계열 계산을 서버에 다시 구현하면 두 벌을 유지해야 한다. 값의 정확도는 손계산 golden 표본(SC-002)으로 CI에서 지키고, 서버는 승급과 바로 이어지는 관계만 지킨다. 대상은 본인 기록이라 조작 이득이 본인에게만 돌아간다.
- **Alternatives considered**: 서버 전체 재계산은 DEM·GAP·멈춤 처리까지 두 번 구현해야 하고 오프라인 결과와 달라질 수 있다. 서버 판정만 쓰면 오프라인에서 결과를 못 보여 준다.

## 2. 1분 GAP 페이스와 범위 안 시간 비율

- **Decision**: `core/domain/report/MinutePaceSeries`(009 소유, 008도 같이 씀)가 이동 시간 축으로 1분 창을 자른다. 입력은 경로 점, `pauses`, 001 1.1.0 `Tracking.segments`, 점 사이 GAP 거리(호출하는 쪽이 006 `GapCalculator`로 만든 값, 없으면 null)다. 자동·수동 일시정지와 `STOPPED_EXCLUDED`(006이 기록한 멈춤)는 빼고 시계를 멈춘다. `SIGNAL_LOST`·`APP_GAP`에서는 창을 끊고 그 구간을 어느 창에도 넣지 않는다. `HEADWIND`는 계산에 영향을 주지 않고 그래프 띠로만 쓴다. 창 페이스 = 창 이동 시간 ÷ 창 GAP 거리(GAP이 없으면 원 거리). 마지막 창은 실제 길이로 넣는다. 위치를 잃어 거리를 알 수 없는 창은 분자·분모 모두에서 뺀다. 비율 = 범위 안(`fast ≤ pace ≤ slow`) 창 시간 합 ÷ 판정 창 시간 합. 판정 창 시간 합이 0이면 비율·통과는 null이다. 저장은 0~1 Double 원값, 화면은 백분율을 **내림**한 정수로 보여 준다.
- **Rationale**: FR-001 그대로다. 내림 표시는 69.6%를 "70% · 기준 70% 미통과"로 보이는 모순을 막는다. 창 단위 판정이라 손계산 표본(SC-002)을 만들기 쉽다. 멈춤·끊김을 `segments` 하나로 받으므로 `Pause.kind`에 새 값이 필요 없다.
- **Alternatives considered**: 경로 점마다 순간 페이스로 시간 가중하면 GPS 노이즈에 민감하고 손계산이 어렵다. 1km 구간 단위는 해상도가 낮다. 008이 따로 1분 창을 만들면 리포트 숫자와 피로 판정이 어긋날 수 있다.

## 3. 구간 페이스 변동 폭

- **Decision**: 1km GAP 구간 페이스(종료 처리에서 확정한 `gapSplits`, GAP 없으면 `splits`)에서 1km를 다 채운 구간만 골라 모표준편차 ÷ 평균을 변동계수(0~1)로 001 계약 1.1.0의 새 필드 `Report.splitPaceCv`에 저장한다. 페이스가 null인 구간은 뺀다. 남은 구간이 2개 미만이면 null. 0.08 이상이면 "큰 변동 폭"이다. 화면 "구간 페이스 고르기"는 "구간 페이스 차이 N%"와 고름 정도(고름 / 보통 / 들쭉날쭉: <4%, 4~8%, ≥8%, 초안)로 보여 준다.
- **Rationale**: spec Assumptions의 변동계수 정의를 따른다. 모표준편차는 구간 수와 관계없이 같은 식이라 손계산과 맞추기 쉽다.
- **Alternatives considered**: 최고 − 최저는 이상치 하나에 크게 흔들린다. 001 1.0.0 필드 `splitPaceVariationSecPerKm`는 초/km 단위라 0~1 변동계수를 넣지 않는다. 001 1.1.0에서 이 필드는 deprecated로 남기고(삭제·개명은 major라 하지 않음) 009는 쓰지 않는다.

## 4. 지표 그래프

- **Decision**: Compose Canvas로 직접 만든다. 선·막대 기본형(`LineChart`, `BarChart`)은 011이 자기 Foundational에서 `core/designsystem/chart`에 만들고, 009는 `LineChart`를 재사용·확장해 `core/designsystem/chart/SyncedMetricCharts`를 만든다. 009가 기본형에 더하는 것은 외부에서 주는 커서 시각, 시간 구간 배경 띠, y 범위 띠 옵션뿐이다. `SyncedMetricCharts`는 지표별 작은 차트를 세로로 쌓고, 끌기·누르기 위치를 시각 하나(`cursorAt`)로 올려 모든 차트가 공유한다. 선 `Path`는 데이터가 바뀔 때만 만들고, 커서는 `drawWithContent` 위 레이어에만 다시 그린다. 페이스는 10초 이동 평균 후 LTTB로 지표당 600점 이하로 줄이고, 커서 값은 원본 시계열에서 이진 탐색으로 찾는다. 배경 띠는 시각 구간 목록으로 그린다.
- **Rationale**: 공유 커서·시간 구간 띠·지표별 y축이 핵심인데 Canvas면 모두 한 컴포넌트 안에서 해결된다. 지표당 600점이면 5개 차트를 그려도 프레임 예산 안에 든다(SC-006은 Macrobenchmark로 검증). 011 상세도 같은 컴포넌트를 쓴다(FR-028). 011 요약·성장세 화면이 P1이라 기본형이 009 그래프(P2)보다 먼저 필요하므로 011이 만든다.
- **Alternatives considered**: Vico(Compose)는 단일 차트 marker는 좋지만 여러 차트의 커서 동기화와 x축 구간 띠를 decoration으로 따로 맞춰야 하고 버전 업에 API가 자주 바뀌었다. MPAndroidChart는 View 기반이고 유지보수가 멈췄다.

## 5. 경로 지도

- **Decision**: **확인 필요(후속: 009, 001 법무)**. 임시 기본값은 외부 지도 없이 `core/designsystem/route/RouteCanvas`로 경로 선·출발·도착 점·끊긴 구간을 그린다. 렌더러를 `RouteMapRenderer` 인터페이스 뒤에 두어 나중에 지도 SDK로 바꾼다. 후보 1순위는 Naver Maps Android SDK(국내 지도 품질, 한국어 지명)이고 Kakao Maps SDK, Google Maps SDK for Android를 함께 비교한다. 비교 항목은 과금·무료 한도, 키 관리, 약관상 위치 처리, 지도 타일 요청으로 provider에 전달되는 위치 범위, minSdk 28 지원이다.
- **Rationale**: 001 research 9절이 좌표를 외부 provider에 보내는 기본값을 막았다. 지도 없이도 FR-008의 출발·도착·끊긴 구간 요구는 채운다. 기기 안 렌더링이라 3초 표시에 영향이 없다.
- **Alternatives considered**: 처음부터 Google Maps를 쓰면 국내 상세 지도 품질과 위치 전송 검토가 남는다. 정적 지도 이미지 API는 좌표를 URL로 보낸다. OSM 타일 직접 사용은 공용 타일 서버 이용 정책상 앱 트래픽에 맞지 않는다.

## 6. 고도(DEM)와 GAP

- **Decision**:
  - 고도 원본: 우리 서버에 DEM 타일을 두고 `POST /elevation:lookup`([contracts/openapi.yaml](contracts/openapi.yaml))으로 조회한다. **확인 필요(후속: 009)**: 국토지리정보원 수치표고모델(5m, 지표면 DEM)의 공공누리 유형·상업 이용 조건. 임시 기본값은 Copernicus DEM GLO-30(30m, 무료·상업 이용 가능, 출처 표기)이며 한반도 범위(N33~N39, E124~E132) 타일을 서버에 미리 받아 둔다. 서버는 `mil.nga:tiff`로 읽고 쌍선형 보간한다.
  - 조회: 종료 처리에서 경로를 누적 거리 10m 간격(최대 4,000점)으로 뽑아 한 번 보낸다. timeout 1.5초. 실패·오프라인이면 006이 기기 고도로 쓴 `gapSplits`를 그대로 두고(`gapSource=DEVICE`), 기기 고도도 없으면 원 페이스로 계산한다(`gapSource=NONE`). DEM 실패 시 고도 그래프는 "없음"이다. 나중에 다시 조회해 결과를 바꾸지 않는다.
  - GAP 계산식은 006 `GapCalculator`(`core/domain/tracking/gap`, Minetti, 경사 ±0.25, 수평 30m 평활) 하나다. 009는 별도 식을 두지 않는다. `FinalizeRunResultUseCase`가 DEM 고도를 `GapCalculator`에 넣어 1km `gapSplits`를 다시 계산하고 tracking 영역에 한 번 쓴다. 이 use case가 `gapSplits` 확정값의 유일한 writer다([contracts/gap-elevation.md](contracts/gap-elevation.md)).
  - 달리는 중 GAP은 006이 기압계·GPS 고도로 계산한 `LiveGap`이고 008 판정에 쓴다. 1분 창 GAP 거리도 `gapSource`에 맞춰 DEM 고도 또는 기기 고도로 같은 `GapCalculator`를 불러 만든다.
- **Rationale**: spec Assumptions가 GPS 고도 대신 DEM을 요구한다. 좌표는 어차피 우리 서버로 동기화되므로 자체 서버 조회는 외부 전송을 늘리지 않는다. 요청은 저장·로그하지 않는다. GLO-30은 건물·수목 높이가 섞인 DSM이라 도심에서 오차가 있어, `GapCalculator`의 평활화·경사 상한으로 줄이고 NGII DEM 확인 후 바꾼다. 계산식이 하나여야 006·008·009·011이 같은 `gapSplits`를 본다.
- **Alternatives considered**: Google Elevation API는 좌표를 외부로 보내고 과금된다. Open-Elevation·OpenTopoData 공용 API는 SLA가 없고 외부 전송이다. 기기에 DEM을 넣으면 한반도 30m만 수백 MB라 앱 크기에 맞지 않는다. 기압계 고도는 기기마다 없고 절대값이 흔들린다.

## 7. 목표 거리 실측 기록

- **Decision**: RECORD 축 기록(측정 포함)에서 경로 점의 누적 거리(006과 같은 `DistanceAccumulator`)가 목표 거리를 처음 넘는 두 점 사이를 시간 선형 보간해 `reachedAt`을 구하고, 그 시각까지의 이동 시간(일시정지·멈춤 제외)을 `movingMs`로 저장한다. 목표 거리를 못 채우면 행을 만들지 않는다. 종료 처리에서 한 번 계산하고 재열람 때 계산하지 않는다. "워치만"은 013이 수신 완료를 알린 뒤 계산한다.
- **Rationale**: FR-034, 001 `TargetDistanceMeasurement`. 보간하지 않으면 경로 점 간격(1~5초)만큼 기록이 늘어난다.
- **Alternatives considered**: 1km 구간 합으로 계산하면 목표 거리가 1km 배수가 아닐 때 틀린다. 전체 달리기 시간·예상 기록 대체는 spec이 금지한다.

## 8. 칼로리

- **Decision**: `MetCalorieEstimator`(001 `CalorieEstimator` 구현, 011과 공유)는 평균 이동 속도(거리 ÷ 이동 시간, GAP 아님)로 MET를 고르고 `kcal = MET × 시작 당시 체중(kg) × 이동 시간(h)`로 계산한다. MET 표는 Compendium of Physical Activities 2011의 걷기·달리기 값(예: 6.4km/h 걷기 5.0, 8.0km/h 달리기 8.3, 9.7km/h 9.8, 11.3km/h 11.0, 12.9km/h 11.8, 16.1km/h 14.5)을 속도 사이 선형 보간하고 양 끝은 고정한다. 6.4km/h 미만은 걷기 표, 이상은 달리기 표다. 버전 `met-1.0.0`. **확인 필요(후속: 009·011)**: 2024 개정판 값과 대조. 임시 기본값은 2011 값이다. 체중이 없으면 001 시작 조건의 기본 65kg과 `weightSource=DEFAULT`를 그대로 쓴다.
- **Rationale**: FR-010, 011 FR-004. 001 `CalorieEstimate`가 평균 페이스 하나만 저장하므로 계산 근거와 결과가 일치한다.
- **Alternatives considered**: 1분 창별 MET 합산은 더 정확하지만 001 근거 필드로 재현할 수 없다. 심박 기반 식은 워치 없는 사용자에게 쓸 수 없다.

## 9. 고칠 점과 추천

- **Decision**:
  - 고칠 점(FR-017): 008 `ImprovementHint`가 있으면 그 문구 → 변동계수 ≥ 0.08이면 `report.fix.variation`("페이스를 고르게 가요") → 범위 밖 시간이 판정 시간의 10%(초안) 이상이면 빠름·느림 중 긴 쪽(`report.fix.fast` "처음엔 조금 천천히 가요", `report.fix.slow` "목표 페이스에 조금 더 머물러 봐요") → 그 외 `report.fix.none`("지금처럼 달려요"). 항상 정확히 하나를 낸다(SC-003). 문구는 코치 규칙 checker를 통과한 초안이다.
  - 추천(FR-019·FR-020): `CHALLENGE`이고 비율 ≥ 0.95이며 억제 사유가 없으면 `CHALLENGE`, 측정이면 `NONE`, 그 외는 `MAINTENANCE`. 억제 사유 코드는 `FATIGUE_SIGNAL`(`FATIGUE`·`OVERLOAD` 신호), `RPE_HIGH`(체감 4~5), `CHECKIN_FATIGUE_HIGH`(체크인 피로 4~5). 결과 화면에서 체감 강도를 고르면 다시 계산하고, 화면을 나갈 때 확정해 저장한다. 011에서 체감을 나중에 바꿔도 다시 계산하지 않는다.
  - 응답: "알겠어요" 버튼 하나. 누르면 `userChoice="ACKNOWLEDGED"`, `chosenAt` 저장. 안 누르면 둘 다 null(응답 없음). 004에 아무것도 넘기지 않는다.
- **Rationale**: spec FR-017~FR-021과 004 FR-018. 고칠 점 "없음"도 문구가 있어야 "항상 한 개"를 지킨다.
- **Alternatives considered**: 여러 고칠 점 나열은 SC-003 위반이다. 추천을 004 예약으로 넘기는 방식은 004 개정으로 없어졌다.

## 10. 기록 카드와 공유

- **Decision**: 사진은 AndroidX `PickVisualMedia(ImageOnly)`로 고른다(API 28~29는 라이브러리가 문서 선택기로 대체). 카드는 미리보기 composable을 `rememberGraphicsLayer()`로 기록해 `toImageBitmap()`으로 1080×1350 PNG를 만들고 앱 `cacheDir/cards/`에 저장한 뒤 `FileProvider` URI로 `ACTION_SEND` + `Intent.createChooser`를 연다. 사진은 Bitmap으로 다시 그리므로 EXIF(위치 포함)가 결과 파일에 남지 않는다. 카드에는 스테이지·달린 시간·"목표 페이스로 달린 시간 N%"·선택한 비교 문구만 얹고 경로·위치·닉네임을 넣지 않는다. 탭 수는 "오늘의 한 장" → 사진 선택 → 공유 3번이다.
  - 사진 없이 결과 화면을 나가면 자동 카드(디자인 시스템 배경)를 만든다. 카드 메타데이터는 Room `record_cards`에만 두고 서버로 보내지 않는다. 사진 카드 이미지는 그 기기에만 있고, 다른 기기의 앨범은 기록 값으로 자동 카드를 다시 만든다.
- **Rationale**: Photo Picker는 저장소 권한이 필요 없어 권한 거절 흐름(US5-5)이 거의 생기지 않는다. 선택기를 쓸 수 없거나 취소하면 자동 카드만 만든다. 사진을 서버에 올리지 않으면 동의·보관 문제가 생기지 않는다.
- **Alternatives considered**: `READ_MEDIA_IMAGES` 권한 요청은 Play 정책상 전체 사진 접근 사유가 필요하다. View `drawToBitmap`은 Compose 화면 밖 렌더링에 불편하다. 서버 카드 이미지 저장은 MVP1 범위를 넘는다.

## 11. 비교 대상 축하

- **Decision**: 넘어선 대상 계산과 저장은 011(RC-07, FR-019)의 누적 거리 이정표가 맡고, 009는 그 행의 `celebratedAt`만 쓴다. 이정표는 달리기를 처음 완료 저장한 기기에서만 만들어지므로 축하도 그 기기의 종료 직후 결과 화면에서만 띄우고 재열람에서는 띄우지 않는다. `celebratedAt`이 null인 행만 축하하고, 값을 채운 뒤 011 sync(`MARK_CELEBRATED`)로 서버에 보낸다. 서버는 처음 값만 남긴다.
- **Rationale**: Edge Cases "두 기기에서 같은 달리기를 보더라도 두 번 축하하지 않는다"는 계정 단위 원본이 필요한데, 011 이정표가 이미 `(userId, targetKey)` unique와 first-wins 규칙을 가진다. 같은 사실을 두 표에 두지 않는다.
- **Alternatives considered**: 009 전용 `milestone_celebrations` 표와 `PUT /me/milestone-celebrations/{targetId}` 선점 API는 011 이정표와 같은 데이터를 중복 저장해 버렸다. report 영역에 축하 여부를 넣으면 다른 기록 사이 중복을 서버가 막지 못한다.

## 12. 화면 이동·판정 중·짧은 기록

- **Decision**:
  - 이동(FR-037): Navigation Compose route `report/{runId}?entry=FINISH|RECORDS|NOTIFICATION`. `FINISH`·`NOTIFICATION`에서 닫으면 `popUpTo(stage)`로 홈, `RECORDS`면 `popBackStack()`. `ASSESSMENT` 기록은 003 결과 route로 넘기고 003 흐름이 끝난 뒤 홈으로 간다.
  - 판정 중(FR-036): 001 `judgement.status == PENDING`이면 통과 자리에 "판정 중", 실측 기록 자리에 "계산 중"을 보인다. PENDING은 RECORD 기록 도전에서 013 수신 완료 전처럼 실측 기록을 아직 계산할 수 없을 때만 생긴다.
  - 짧은 기록(FR-006): 거리 < 500m 또는 이동 < 3분이고 004가 배치한 목표를 채우지 않았으면 판정하지 않고 "저장할까요?"를 묻는다. 저장하면 비율·통과 null로 report를 쓰고, 버리면 서버 ack 전인 기록만 로컬에서 기록·outbox를 함께 지운다. 이미 서버에 올라간 기록은 지우지 않고 판정 없이 남긴다(spec FR-006).
- **Rationale**: spec FR-006·FR-036·FR-037, 004 Assumptions의 "판정 중" 정의.
- **Alternatives considered**: 결과 화면을 back stack에 남기면 홈에서 뒤로 가기로 다시 결과가 열린다.

## 13. 초안 값 표

| 키 | 값 | 출처 |
| --- | --- | --- |
| `passRatio` | 0.70 | spec |
| `recordChallengeRequiresTargetTime` | true | spec(FR-035 초안) |
| `largeVariationCv` | 0.08 | spec |
| `variationBands` | 0.04 / 0.08 | plan 초안 |
| `challengeRecommendRatio` | 0.95 | spec |
| `suppressRpeMin`, `suppressCheckInFatigueMin` | 4, 4 | spec |
| `minDistanceMeters`, `minMovingMs` | 500, 180000 | spec |
| `paceSmoothingMs`, `chartMaxPoints` | 10000, 600 | spec |
| `defaultWeightKg` | 65 | 001·spec |
| `outOfRangeFixRatio` | 0.10 | plan 초안 |
| `demTimeoutMs`, `demSampleSpacingMeters`, `demMaxPoints` | 1500, 10, 4000 | plan 초안 |
| `metVersion` | met-1.0.0 | plan 초안 |
| `cardSizePx` | 1080×1350 | plan 초안 |

## 14. spec·계약과 맞춘 결과 (2026-10-19 분석 반영)

맞춘 것:

1. 변동계수: 001 1.1.0 새 필드 `Report.splitPaceCv`(0~1)에 쓴다. `splitPaceVariationSecPerKm`는 deprecated로 남고 009는 쓰지 않는다(3절).
2. 고칠 점·GAP 출처·DEM 고도: 001 1.1.0 `Report.improvement`·`Report.gapSource`(`DEM`/`DEVICE`/`NONE`)·`Report.elevationProfile`([data-model.md](data-model.md) 1·2절).
3. XP 자리: spec FR-008 순서에 넣었다(판정 줄 같은 줄, [contracts/screen-slots.md](contracts/screen-slots.md)). 추천·인터벌·피로 자리와 "자세히 보기"(FR-012) 위치도 FR-008에 넣었다.
4. 비교 대상 축하: spec Key Entities·FR-011을 011 누적 거리 이정표 참조로 고쳤다(11절).
5. 맞바람 띠: 001 1.1.0 `Tracking.segments`의 `HEADWIND`로 그린다.
6. 멈춘 구간: spec Edge Cases·FR-001을 "006이 기록한 멈춤(판정 제외) 구간"으로 고쳤다. `Tracking.segments`의 `STOPPED_EXCLUDED`를 읽고 `Pause.kind`에 새 값을 요청하지 않는다.
7. FR-006 버리기: 서버 반영 전에만 지우고 반영 뒤에는 판정 없이 보관한다고 spec에 넣었다(12절).
8. GAP: 계산식은 006 `GapCalculator` 하나, 확정 `gapSplits`의 writer는 009 `FinalizeRunResultUseCase` 하나다(6절).
9. FR-017 "없음": 기본 문구 하나(`report.fix.none`)를 보인다고 spec에 넣었다(9절).

남은 것(괄호 안이 임시 동작):

1. Edge Cases의 "GPS 이상으로 버린 구간"은 `segments`의 `SIGNAL_LOST`로 그리고, 그 밖에 연속 점 시각 차가 10초를 넘으면 끊긴 구간으로 그린다.
2. US5-5 "사진 접근 권한 거절"은 Photo Picker를 쓰면 권한 요청이 없다(선택기 사용 불가·취소를 같은 흐름으로 처리).
3. 인터벌 기록은 001에서 전체 `inRangeTimeRatio`가 null이고 통과는 007 FR-016이 정하는데, FR-008 맨 위 줄에 무엇을 보일지 spec에 없다(맨 위는 통과 여부와 "빠른 구간 평균 달성률 N% · 기준 70%", 비율 줄 생략).
