# 009 기술 결정

기준일: 2026-10-19(2026-10-21 clarify 반영: 5·6·12·15절). 공통 스택·동기화·시간 규칙은 001 [research.md](../001-foundation/research.md)를 따른다. 초안 값은 `shared/rules/report-rules.json`(`version: "report-1.3.0"`. 2026-11-09에 계획한 `report-1.4.0`은 2026-11-16 폐기, S15P31E104-622)에 두고 팀 확정 전 임시 값이다. 버전 관리 방식은 008 research 10절과 같다.

## 1. 판정 위치와 서버 역할

- **Decision**: 휴대폰 `core/domain/report`의 `ReportJudgementEngine`(001 `JudgementEngine` 구현)이 종료 직후 계산하고 001 report 영역에 한 번 쓴다. 서버는 다시 계산하지 않고 `ReportConsistencyValidator`로 관계만 검사한다. `report-1.3.0`에서 통과는 완료·비율 70% 이상·깊이 가드 통과와 여정별 조건을 만족해야 한다(2026-11-16 S15P31E104-622로 계획했던 report-1.4.0의 경사 보정 거리·0.99 여유·`paceCollapsed` 저장은 폐기). 늘리기는 고정 시간 안 실제 거리 `distanceMeters` ≥ 그 러닝 목표 거리, 줄이기는 기록 유지·도전 모두 실측 기록이 있고 그 러닝 목표 기록 이하여야 한다(목표 기록이 없으면 실측 기록 존재만). 버티기는 공통 조건만 쓴다. 서버는 EXTEND 통과의 실제 거리 조건과 깊이 가드 버전의 실패 허용을 검사한다. 목표 페이스가 없으면 비율·통과는 null이다. 이전 report는 해당 버전의 규칙으로 검사하고 재판정하지 않는다. 이미 저장된 비율·변동계수·통과·실측 기록을 바꾸는 mutation은 001 계약대로 409 `INVALID_TRANSITION`(reason `REPORT_FINALIZED`)으로 거절한다. 비율·통과 관계가 어긋나면 422 `INVALID_TRANSITION`(reason `REPORT_INCONSISTENT`)이다. `REPORT_INCONSISTENT`를 001 reason 목록에 넣을지는 001 담당과 맞춘다.
- **Rationale**: SC-001 3초와 오프라인 표시에는 기기 계산이 필요하다. 001은 서버가 Android 모듈을 가져오지 않으므로 시계열 계산을 서버에 다시 구현하면 두 벌을 유지해야 한다. 값의 정확도는 손계산 golden 표본(SC-002)으로 CI에서 지키고, 서버는 승급과 바로 이어지는 관계만 지킨다. 대상은 본인 기록이라 조작 이득이 본인에게만 돌아간다.
- **Alternatives considered**: 서버 전체 재계산은 DEM·GAP·멈춤 처리까지 두 번 구현해야 하고 오프라인 결과와 달라질 수 있다. 서버 판정만 쓰면 오프라인에서 결과를 못 보여 준다.

## 2. 1분 GAP 페이스와 범위 안 시간 비율

- **Decision**: `core/domain/report/MinutePaceSeries`(009 소유, 008도 같이 씀)가 이동 시간 축으로 1분 창을 자른다. 입력은 경로 점, `pauses`, 001 1.1.0 `Tracking.segments`, 점 사이 GAP 거리(호출하는 쪽이 006 `GapCalculator`로 만든 값, 없으면 null)다. 일시정지와 `STOPPED_EXCLUDED`(006이 기록한 멈춤)는 빼고 시계를 멈춘다. `SIGNAL_LOST`·`APP_GAP`에서는 창을 끊고 그 구간을 어느 창에도 넣지 않는다. `HEADWIND`는 계산에 영향을 주지 않고 그래프 띠로만 쓴다. 창 페이스 = 창 이동 시간 ÷ 창 GAP 거리(GAP이 없으면 원 거리). 마지막 창은 실제 길이로 넣는다. 위치를 잃어 거리를 알 수 없는 창은 분자·분모 모두에서 뺀다. 비율 = 범위 안(`fast ≤ pace ≤ slow`) 창 시간 합 ÷ 판정 창 시간 합. 판정 창 시간 합이 0이면 비율·통과는 null이다. 저장은 0~1 Double 원값, 화면은 백분율을 **내림**한 정수로 보여 준다.
- **Rationale**: FR-001 그대로다. 내림 표시는 69.6%를 "70% · 기준 70% 실패"로 보이는 모순을 막는다. 창 단위 판정이라 손계산 표본(SC-002)을 만들기 쉽다. 멈춤·끊김을 `segments` 하나로 받으므로 `Pause.kind`에 새 값이 필요 없다.
- **Alternatives considered**: 경로 점마다 순간 페이스로 시간 가중하면 GPS 노이즈에 민감하고 손계산이 어렵다. 1km 구간 단위는 해상도가 낮다. 008이 따로 1분 창을 만들면 리포트 숫자와 피로 판정이 어긋날 수 있다.

## 3. 구간 페이스 변동 폭

- **Decision**: 1km GAP 구간 페이스(종료 처리에서 확정한 `gapSplits`, GAP 없으면 `splits`)에서 1km를 다 채운 구간만 골라 모표준편차 ÷ 평균을 변동계수(0~1)로 001 계약 1.1.0의 새 필드 `Report.splitPaceCv`에 저장한다. 페이스가 null인 구간은 뺀다. 남은 구간이 2개 미만이면 null. 0.08 이상이면 "큰 변동 폭"이다. 화면 "구간 페이스 고르기"는 "구간 페이스 차이 N%"와 고름 정도(고름 / 보통 / 들쭉날쭉: <4%, 4~8%, ≥8%, 초안)로 보여 준다.
- **Rationale**: spec Assumptions의 변동계수 정의를 따른다. 모표준편차는 구간 수와 관계없이 같은 식이라 손계산과 맞추기 쉽다.
- **Alternatives considered**: 최고 − 최저는 이상치 하나에 크게 흔들린다. 001 1.0.0 필드 `splitPaceVariationSecPerKm`는 초/km 단위라 0~1 변동계수를 넣지 않는다. 001 1.1.0에서 이 필드는 deprecated로 남기고(삭제·개명은 major라 하지 않음) 009는 쓰지 않는다.

## 4. 지표 그래프

(2026-11-16 폐기: 결과·기록 상세의 별도 지표 그래프 화면과 진입을 없앴다(spec FR-012·FR-022~FR-028). 아래는 당시 결정이고, 카드 안 그래프는 spec FR-041·FR-049를 따른다.)

- **Decision**: Compose Canvas로 직접 만든다. 선·막대 기본형(`LineChart`, `BarChart`)은 011이 자기 Foundational에서 `core/designsystem/chart`에 만들고, 009는 `LineChart`를 재사용·확장해 `core/designsystem/chart/SyncedMetricCharts`를 만든다. 009가 기본형에 더하는 것은 외부에서 주는 커서 시각, 시간 구간 배경 띠, y 범위 띠 옵션뿐이다. `SyncedMetricCharts`는 지표별 작은 차트를 세로로 쌓고, 끌기·누르기 위치를 시각 하나(`cursorAt`)로 올려 모든 차트가 공유한다. 선 `Path`는 데이터가 바뀔 때만 만들고, 커서는 `drawWithContent` 위 레이어에만 다시 그린다. 페이스는 5초 이동 평균 후 LTTB로 지표당 600점 이하로 줄이고, 커서 값은 원본 시계열에서 이진 탐색으로 찾는다. 배경 띠는 시각 구간 목록으로 그린다.
- **Rationale**: 공유 커서·시간 구간 띠·지표별 y축이 핵심인데 Canvas면 모두 한 컴포넌트 안에서 해결된다. 지표당 600점이면 5개 차트를 그려도 프레임 예산 안에 든다(SC-006은 Macrobenchmark로 검증). 011 상세도 같은 컴포넌트를 쓴다(FR-028). 011 요약·성장세 화면이 P1이라 기본형이 009 그래프(P2)보다 먼저 필요하므로 011이 만든다.
- **Alternatives considered**: Vico(Compose)는 단일 차트 marker는 좋지만 여러 차트의 커서 동기화와 x축 구간 띠를 decoration으로 따로 맞춰야 하고 버전 업에 API가 자주 바뀌었다. MPAndroidChart는 View 기반이고 유지보수가 멈췄다.

## 5. 경로 지도

- **Decision** (2026-10-21 clarify): 카카오맵 Android SDK v2 위에 경로 선·출발·도착 표시·끊긴 구간을 그린다.
  - 구조: 화면은 `core/designsystem/route/RouteMapRenderer` 인터페이스만 안다. 구현은 두 개다.
    - `KakaoRouteMap`(`feature/report/route/`): `MapView` + `KakaoMap`의 경로 선(RouteLine)과 출발·도착 라벨로 그린다. 끊긴 구간은 선을 나눠 점선 스타일로 그린다. 카메라는 경로 경계 상자에 맞춘다.
    - `RouteCanvas`(`core/designsystem/route/`): 지도 배경 없이 Compose Canvas로 같은 내용을 그리는 fallback이다.
  - 고르는 규칙: 카카오맵 플래그(`BuildConfig.KAKAO_MAP_ENABLED`)가 꺼져 있거나, 앱 키가 비어 있거나, SDK 초기화·인증이 실패하거나(`MapLifeCycleCallback.onMapError`), 기기 ABI가 SDK 지원 대상(`armeabi-v7a`·`arm64-v8a`)이 아니면 `RouteCanvas`를 쓴다. x86_64 에뮬레이터와 JVM·Compose UI 테스트는 항상 `RouteCanvas`로 돈다. 지도가 늦게 뜨거나 실패해도 결과 화면의 다른 블록은 기다리지 않는다(SC-001은 경로 블록 자리가 그려진 시점, `RouteCanvas`는 바로 그림).
  - 의존성(공식 문서 2026-10-21 확인): maven 저장소 `https://devrepo.kakao.com/nexus/repository/kakaomap-releases/`, `com.kakao.maps.open:android:2.15.2`, `Application`에서 `KakaoMapSdk.init(context, 네이티브 앱 키)`, Android 6.0(API 23) 이상·OpenGL ES 2.0 이상, `INTERNET` 권한, 카카오 개발자 콘솔에 Android 플랫폼(패키지명) 등록 후 키 해시 등록.
  - 앱 키: 저장소에 커밋하지 않는다. `local.properties`의 `learnrun.kakaoNativeAppKey`(또는 같은 이름의 Gradle property)를 읽어 `BuildConfig.KAKAO_NATIVE_APP_KEY`로 넣고, 값이 없으면 빈 문자열로 빌드되어 `RouteCanvas`로 동작한다. CI도 키 없이 돈다. debug·release 키 해시는 각자 콘솔에 등록한다.
  - 사용 플래그: 키와 별도로 `learnrun.kakaoMapEnabled`(`local.properties` 또는 Gradle property, 기본 false)를 읽어 `BuildConfig.KAKAO_MAP_ENABLED`로 넣는다. 키가 있어도 플래그가 꺼져 있으면 `KakaoMapSdk.init`을 부르지 않고 `RouteCanvas`를 쓴다. 키가 CI·배포 빌드에 실수로 들어가도 위치 범위가 카카오로 나가지 않게 하려는 장치다. release 빌드는 아래 001 결정이 나오기 전까지 property 값과 상관없이 false로 고정한다.
  - 위치 전송 범위: 경로 좌표는 SDK 안에서 로컬로 그리고 서버(우리 서버·카카오)로 올리지 않는다. 지도 타일 요청에는 화면에 보이는 영역(타일 좌표·확대 수준)이 실려 카카오로 간다. 즉 "대략 어디를 달렸는지"는 카카오에 전달된다.
  - **확인 필요(001 담당 결정)**: 001 research 9절은 "좌표를 외부 provider에 보내는 기본값을 허용하지 않는다"고 정했다. 타일 요청으로 보이는 영역이 전달되는 것이 이 원칙에 걸리는지, 위치정보 처리 방침·동의 문구에 카카오 지도 사용을 넣어야 하는지 001 담당이 정한다. 001 문서는 009에서 고치지 않는다. 임시 동작: 카카오맵은 플래그를 직접 켠 로컬(debug) 빌드에서만 쓰고, release 빌드는 플래그가 꺼진 채 `RouteCanvas`로 나간다. 경로 좌표는 SDK 밖으로 보내지 않으며, 앱 키는 `local.properties`·BuildConfig로만 넣는다. 001 결정이 "허용"이면 release의 플래그 고정만 풀고, "불가"면 지금처럼 꺼 두면 되므로 화면 코드는 바꾸지 않는다.
  - **확인 필요(후속: 009)**: 카카오맵 SDK 이용 약관·무료 사용량과 초과 과금, SDK가 타일 외에 보내는 통계·로그 항목, 키 해시 등록 절차의 콘솔 화면 세부, 2.15.2가 targetSdk 37·Kotlin 2.2.20·R8 설정과 충돌하지 않는지(consumer ProGuard 규칙 포함). 문서에 x86 ABI 언급이 없어 에뮬레이터 지원 여부도 실제로 확인한다.
- **Rationale**: clarify로 지도 배경을 쓰기로 했다. 국내 지도·한국어 지명 품질이 좋고 SDK가 경로 선·라벨을 기본 제공한다. 렌더러 인터페이스를 두면 001 결정·키 미설정·테스트 환경에서 같은 화면을 `RouteCanvas`로 그릴 수 있고, 011 상세도 같은 인터페이스를 쓴다.
- **Alternatives considered**: Naver Maps SDK는 품질이 비슷하지만 clarify에서 카카오로 정했다. Google Maps SDK는 국내 상세 지도 품질이 떨어진다. 정적 지도 이미지 API는 경로 좌표를 URL로 보내 001 원칙에 더 크게 걸린다. 지도 없이 `RouteCanvas`만 쓰는 안은 fallback으로 남긴다.

## 6. 고도(DEM)와 GAP

- **Decision**:
  - 고도 원본: 우리 서버에 DEM 타일을 두고 `POST /elevation:lookup`([contracts/openapi.yaml](contracts/openapi.yaml))으로 조회한다. **확인 필요(후속: 009)**: 국토지리정보원 수치표고모델(5m, 지표면 DEM)의 공공누리 유형·상업 이용 조건. 임시 기본값은 Copernicus DEM GLO-30(30m, 무료·상업 이용 가능, 출처 표기)이며 한반도 범위(N33~N39, E124~E132) 타일을 서버에 미리 받아 둔다. 서버는 `mil.nga:tiff`로 읽고 쌍선형 보간한다.
  - 조회: 종료 처리에서 경로를 누적 거리 10m 간격(최대 4,000점)으로 뽑아 한 번 보낸다. timeout 1.5초. 실패·오프라인이면 006이 기기 고도로 쓴 `gapSplits`를 그대로 두고(`gapSource=DEVICE`), 기기 고도도 없으면 원 페이스로 계산한다(`gapSource=NONE`). DEM 실패 시 고도 그래프는 "없음"이다. 나중에 다시 조회해 결과를 바꾸지 않는다.
  - GAP 계산식은 006 `GapCalculator`(`core/domain/tracking/gap`, Minetti, 경사 ±0.25, 수평 30m 평활) 하나다. 009는 별도 식을 두지 않는다. `FinalizeRunResultUseCase`가 DEM 고도를 `GapCalculator`에 넣어 1km `gapSplits`를 다시 계산하고 tracking 영역에 한 번 쓴다. 이 use case가 `gapSplits` 확정값의 유일한 writer다([contracts/gap-elevation.md](contracts/gap-elevation.md)).
  - 달리는 중 GAP은 006이 기압계·GPS 고도로 계산한 `LiveGap`이고 008 판정에 쓴다. 1분 창 GAP 거리도 `gapSource`에 맞춰 DEM 고도 또는 기기 고도로 같은 `GapCalculator`를 불러 만든다.
  - 구현 범위(2026-10-21 clarify): 서버 `POST /elevation:lookup`(타일 로더·보간·컨트롤러)과 앱 `ElevationRepository` 연동을 이번에 모두 만든다. 검증은 두 가지로 한다. 서버 테스트는 001과 같은 Testcontainers PostgreSQL 16(Docker 없으면 embedded PostgreSQL) 기반 `ApiIntegrationTest`에서 저장소에 넣은 작은 샘플 GeoTIFF 타일(서울 일부·바다 한 칸, 수백 KB 이하)로 돌린다. 앱 연동은 로컬 서버(`local` profile, 같은 샘플 타일)에 에뮬레이터를 붙여 quickstart `curl`과 종료 처리로 확인한다. 한반도 전체 DEM 타일 적재, 서버 배포, 실서버에서 앱 연동 확인은 tasks Phase 9 T089에서 한다. 처음에는 EC2 지급 뒤로 잡았지만 2026-11-03에 지금 쓰는 개발 서버(`ssh K15E104`, learn-run.run)에 올리기로 정했다. 그 전까지 실제 앱은 DEM 조회가 실패하는 경로(006 기기 고도 GAP `gapSource=DEVICE`, 고도 그래프 "없음")로 동작하며, 이 경로는 이미 정상 흐름이라 기능이 막히지 않는다.
  - 타일 경로는 설정값(`learnrun.elevation.tile-dir`)이다. 디렉터리가 설정되지 않았거나 비어 있으면 서버는 503 `ELEVATION_UNAVAILABLE`(001 오류 형식)을 돌려준다. 타일은 있는데 그 점에 데이터가 없으면(바다·타일 범위 밖) 그 점만 null이다. 이렇게 나눠야 운영에서 "타일 미적재"와 "정상 응답이지만 데이터 없음"을 구분할 수 있다. 앱은 503을 다른 실패와 같게 `Unavailable`로 처리하고, 값이 모두 null인 응답도 실패와 같게 보고 `elevationProfile`을 저장하지 않는다.
  - 실서버 적재(T089): 타일은 개발 서버 호스트 `/srv/learnrun/dem`에 `infra/dev-server/fetch-dem.sh`로 받는다(N33~N38·E124~E131 타일, 바다만 있는 타일은 원본에 없어 404로 건너뜀). API 컨테이너는 이 폴더를 `/data/dem`에 읽기 전용으로 마운트하고 `LEARNRUN_ELEVATION_TILE_DIR=/data/dem`으로 읽는다(`compose.yaml`, `deploy.sh` 후보 컨테이너 같음). 색인은 기동 때 한 번이라 받은 뒤 서버를 다시 띄운다. 절차는 [infra/README.md](../../infra/README.md) `DEM 고도 타일(009)`.
  - 실서버 확인(T089): 기동 로그 "DEM 타일 N개를 색인했어요"의 N이 받은 파일 수와 같은지, `POST /api/v1/elevation:lookup`에 남산 정상(37.5512, 126.9882)을 넣어 약 260m가 오는지, 앱 종료 처리 뒤 report에 `gapSource=DEM`·`elevationProfile`이 저장되는지, 응답 시간, 서버 로그에 좌표가 없는지를 본다. 결과는 `verification.md`에 덧붙인다.
  - 실제 타일 확인(2026-10-22, `CopernicusTileReadTest`, `LEARNRUN_DEM_TEST_DIR`로 받은 폴더를 줄 때만 돔): GLO-30 COG는 3600×3600 전체 해상도 IFD 하나와 overview IFD 3개(tiled, DEFLATE, predictor 3, float32)이고 `DemTileStore`가 첫 IFD로 그대로 읽는다. 남산 정상 261.1m, 한강(반포대교 부근) 3.5m, 수락산 정상 589.9m(실제 637m, 30m 칸 보간), 한강(잠실 부근) 3.5m. 타일에 GDAL nodata 태그가 없어 받은 타일 안의 바다 칸은 null이 아니라 0m다(바다만 있는 타일은 없으므로 null). 타일 하나를 처음 읽는 데 약 1.3~1.7초가 걸려(개발 PC) 캐시에 없는 타일을 지나는 첫 조회는 앱 timeout 1.5초를 넘길 수 있다. 실서버에서 응답 시간을 보고 넘기면 기동 때 미리 읽기나 `max-cached-tiles` 조정을 정한다.
  - 블록 단위 읽기(2026-11-03, S15P31E104-416): 개발 서버에서 캐시에 없는 타일 첫 조회가 2.7~5.7초(캐시된 타일 0.01초)라 앱 timeout 1.5초를 넘겨 재시작 직후·캐시가 밀린 뒤 기록이 고도 없이 저장됐다. 그래서 타일 전체를 풀지 않고 점이 속한 COG 내부 블록(1024×1024칸)과 쌍선형 보간에 필요한 이웃 블록만 `readRasters(ImageWindow)`로 읽는다(tiff-java는 창에 걸친 블록만 압축을 푼다). 캐시는 블록 단위 LRU `max-cached-blocks`(기본 48개, 블록 하나 약 4MB라 약 192MB. 예전 타일 4개 약 208MB 이하)다. N37_E126 개발 PC 측정: 파일 열기·디렉터리 파싱 25~75ms(tiff-java가 파일 29MB를 통째로 메모리에 올림), 블록 1개 첫 읽기 150ms(이후 약 90ms), 블록 경계 2×2 창(블록 4개) 400ms, 타일 전체 1.5초. 파싱한 디렉터리는 파일 전체 바이트를 들고 있어 타일별로 두지 않고, 한 번 읽을 때 그 점에 필요한 블록을 파일 한 번 열어 같이 읽는다. negative cache(`failed-tile-retry`)와 타일별 락은 그대로다.
- **Rationale**: spec Assumptions가 GPS 고도 대신 DEM을 요구한다. 좌표는 어차피 우리 서버로 동기화되므로 자체 서버 조회는 외부 전송을 늘리지 않는다. 요청은 저장·로그하지 않는다. GLO-30은 건물·수목 높이가 섞인 DSM이라 도심에서 오차가 있어, `GapCalculator`의 평활화·경사 상한으로 줄이고 NGII DEM 확인 후 바꾼다. 계산식이 하나여야 006·008·009·011이 같은 `gapSplits`를 본다.
- **Alternatives considered**: Google Elevation API는 좌표를 외부로 보내고 과금된다. Open-Elevation·OpenTopoData 공용 API는 SLA가 없고 외부 전송이다. 기기에 DEM을 넣으면 한반도 30m만 수백 MB라 앱 크기에 맞지 않는다. 기압계 고도는 기기마다 없고 절대값이 흔들린다.

## 7. 목표 거리 실측 기록

- **Decision**: RECORD 축 기록(측정 포함)에서 경로 점의 누적 거리(006과 같은 `DistanceAccumulator`)가 목표 거리를 처음 넘는 두 점 사이를 시간 선형 보간해 `reachedAt`을 구하고, 그 시각까지의 이동 시간(일시정지·멈춤 제외)을 `movingMs`로 저장한다. 목표 거리를 못 채우면 행을 만들지 않는다. 종료 처리에서 한 번 계산하고 재열람 때 계산하지 않는다. "워치만"은 013이 수신 완료를 알린 뒤 계산한다.
- **Rationale**: FR-034, 001 `TargetDistanceMeasurement`. 보간하지 않으면 경로 점 간격(1~5초)만큼 기록이 늘어난다.
- **Alternatives considered**: 1km 구간 합으로 계산하면 목표 거리가 1km 배수가 아닐 때 틀린다. 전체 러닝 시간·예상 기록 대체는 spec이 금지한다.

## 8. 칼로리

- **Decision**: `MetCalorieEstimator`(001 `CalorieEstimator` 구현, 011과 공유)는 평균 이동 속도(거리 ÷ 이동 시간, GAP 아님)로 MET를 고르고 `kcal = MET × 시작 당시 체중(kg) × 이동 시간(h)`로 계산한다. MET 표는 Compendium of Physical Activities 2011의 걷기·달리기 값(예: 6.4km/h 걷기 5.0, 8.0km/h 러닝 8.3, 9.7km/h 9.8, 11.3km/h 11.0, 12.9km/h 11.8, 16.1km/h 14.5)을 속도 사이 선형 보간하고 양 끝은 고정한다. 6.4km/h 미만은 걷기 표, 이상은 러닝 표다. 버전 `met-1.0.0`. **확인 필요(후속: 009·011)**: 2024 개정판 값과 대조. 임시 기본값은 2011 값이다. 체중이 없으면 001 시작 조건의 기본 65kg과 `weightSource=DEFAULT`를 그대로 쓴다.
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

- **Decision**: 사진은 AndroidX `PickVisualMedia(ImageOnly)`로 고른다(API 28~29는 라이브러리가 문서 선택기로 대체). 카드는 미리보기 composable을 `rememberGraphicsLayer()`로 기록해 `toImageBitmap()`으로 1080×1350 PNG를 만들고 보관용 파일은 앱 내부 저장소 `filesDir/cards/{id}.png`에 두고(011 앨범이 계속 열어야 해서 OS가 지울 수 있는 cacheDir는 쓰지 않는다), 공유할 때만 `cacheDir/cards/`에 복사본을 만들어 그 경로만 `FileProvider` URI로 내보내 `ACTION_SEND` + `Intent.createChooser`를 연다. 사진은 Bitmap으로 다시 그리므로 EXIF(위치 포함)가 결과 파일에 남지 않는다. 카드에는 스테이지·달린 시간·"목표 페이스를 지킨 시간 N%"·선택한 비교 문구만 얹고 경로·위치·닉네임을 넣지 않는다. 탭 수는 "오늘의 한 장" → 사진 선택 → 공유 3번이다.
  - 사진 없이 결과 화면을 나가면 자동 카드(디자인 시스템 배경)를 만든다. 카드 메타데이터는 Room `record_cards`에만 두고 서버로 보내지 않는다. 사진 카드 이미지는 그 기기에만 있고, 다른 기기의 앨범은 기록 값으로 자동 카드를 다시 만든다.
- **Rationale**: Photo Picker는 저장소 권한이 필요 없어 권한 거절 흐름(US5-5)이 거의 생기지 않는다. 선택기를 쓸 수 없거나 취소하면 자동 카드만 만든다. 사진을 서버에 올리지 않으면 동의·보관 문제가 생기지 않는다.
- **Alternatives considered**: `READ_MEDIA_IMAGES` 권한 요청은 Play 정책상 전체 사진 접근 사유가 필요하다. View `drawToBitmap`은 Compose 화면 밖 렌더링에 불편하다. 서버 카드 이미지 저장은 MVP1 범위를 넘는다.

## 11. 비교 대상 축하

- **Decision**: 넘어선 대상 계산과 저장은 011(RC-07, FR-019)의 누적 거리 이정표가 맡고, 009는 그 행의 `celebratedAt`만 쓴다. 이정표는 러닝을 처음 완료 저장한 기기에서만 만들어지므로 축하도 그 기기의 종료 직후 결과 화면에서만 띄우고 재열람에서는 띄우지 않는다. `celebratedAt`이 null인 행만 축하하고, 값을 채운 뒤 011 sync(`MARK_CELEBRATED`)로 서버에 보낸다. 서버는 처음 값만 남긴다.
- **Rationale**: Edge Cases "두 기기에서 같은 러닝을 보더라도 두 번 축하하지 않는다"는 계정 단위 원본이 필요한데, 011 이정표가 이미 `(userId, targetKey)` unique와 first-wins 규칙을 가진다. 같은 사실을 두 표에 두지 않는다.
- **Alternatives considered**: 009 전용 `milestone_celebrations` 표와 `PUT /me/milestone-celebrations/{targetId}` 선점 API는 011 이정표와 같은 데이터를 중복 저장해 버렸다. report 영역에 축하 여부를 넣으면 다른 기록 사이 중복을 서버가 막지 못한다.

## 12. 화면 이동·판정 중·짧은 기록

- **Decision**:
  - 이동(FR-037): Navigation Compose route `report/{runId}`. 닫으면 `popUpTo(stage)`로 홈. `ASSESSMENT` 기록은 003 결과 route로 넘기고 003 흐름이 끝난 뒤 홈으로 간다. 진입 경로 인자(`entry=FINISH|RECORDS|NOTIFICATION`)는 011 상세가 결과 화면을 다시 열지 않게 되면서 뺐다(2026-11-06).
  - 판정 중(FR-036): 001 `judgement.status == PENDING`이면 통과 자리에 "판정 중", 실측 기록 자리에 "계산 중"을 보인다. PENDING은 RECORD 기록 도전에서 013 수신 완료 전처럼 실측 기록을 아직 계산할 수 없을 때만 생긴다.
  - 짧은 기록(FR-006): 거리 < 500m 또는 이동 < 3분이고 004가 배치한 목표를 채우지 않았으면 판정하지 않고(report는 비율·통과 null, `TOO_SHORT`) "저장할까요?"를 묻는다. 서버 전송 보류와 해제는 아래 15절을 따른다. "보관"이면 보류를 푼다. "버리기"면 로컬에서 기록·보류 중 outbox를 함께 지운다. 이미 종료 영역이 서버에 반영된 기록은 지우지 않고 판정 없이 남긴다(spec FR-006).
- **Rationale**: spec FR-006·FR-036·FR-037, 004 Assumptions의 "판정 중" 정의.
- **Alternatives considered**: 결과 화면을 back stack에 남기면 홈에서 뒤로 가기로 다시 결과가 열린다.

## 13. 초안 값 표

| 키 | 값 | 출처 |
| --- | --- | --- |
| `passRatio` | 0.70 | spec |
| 늘리기 목표 거리 배율 | 1.0 | spec FR-043. 2026-11-09 초안 0.99는 2026-11-16 폐기(S15P31E104-622) |
| `recordChallengeRequiresTargetTime` | true | spec(FR-035 초안) |
| `largeVariationCv` | 0.08 | spec |
| `variationBands` | 0.04 / 0.08 | plan 초안 |
| `challengeRecommendRatio` | 0.95 | spec |
| `suppressRpeMin`, `suppressCheckInFatigueMin` | 4, 4 | spec |
| `minDistanceMeters`, `minMovingMs` | 500, 180000 | spec |
| `paceSmoothingMs`, `chartMaxPoints` | 5000, 600 | spec (2026-10-30 짧은 변화 보존) |
| `defaultWeightKg` | 65 | 001·spec |
| `outOfRangeFixRatio` | 0.10 | plan 초안 |
| `demTimeoutMs`, `demSampleSpacingMeters`, `demMaxPoints` | 1500, 10, 4000 | plan 초안 |
| `metVersion` | met-1.0.0 | plan 초안 |
| `cardSizePx` | 1080×1350 | plan 초안 |

## 14. spec·계약과 맞춘 결과 (2026-10-19 분석 반영)

맞춘 것:

1. 변동계수: 001 1.1.0 새 필드 `Report.splitPaceCv`(0~1)에 쓴다. `splitPaceVariationSecPerKm`는 deprecated로 남고 009는 쓰지 않는다(3절).
2. 고칠 점·GAP 출처·DEM 고도: 001 1.1.0 `Report.improvement`·`Report.gapSource`(`DEM`/`DEVICE`/`NONE`)·`Report.elevationProfile`([data-model.md](data-model.md) 1·2절).
3. XP 자리: spec FR-008 순서에 넣었다(판정 줄 같은 줄, [contracts/screen-slots.md](contracts/screen-slots.md)). 추천·피로 자리와 "자세히 보기"(FR-012) 위치도 FR-008에 넣었다.
4. 비교 대상 축하: spec Key Entities·FR-011을 011 누적 거리 이정표 참조로 고쳤다(11절).
5. 맞바람 띠: 001 1.1.0 `Tracking.segments`의 `HEADWIND`로 그린다. (2026-11-16 폐기, S15P31E104-622: 맞바람 구간은 저장하지 않고 지표 그래프도 없앴다. 달리는 중 맞바람 음성 안내만 남는다.)
6. 멈춘 구간: spec Edge Cases·FR-001을 "006이 기록한 멈춤(판정 제외) 구간"으로 고쳤다. `Tracking.segments`의 `STOPPED_EXCLUDED`를 읽고 `Pause.kind`에 새 값을 요청하지 않는다.
7. FR-006 버리기: 서버 반영 전에만 지우고 반영 뒤에는 판정 없이 보관한다고 spec에 넣었다(12절). 2026-10-21 clarify로 짧은 기록은 사용자가 답할 때까지 전송을 보류하도록 바꿨다(15절).
8. GAP: 계산식은 006 `GapCalculator` 하나, 확정 `gapSplits`의 writer는 009 `FinalizeRunResultUseCase` 하나다(6절).
9. FR-017 "없음": 기본 문구 하나(`report.fix.none`)를 보인다고 spec에 넣었다(9절).

남은 것(괄호 안이 임시 동작):

1. Edge Cases의 "GPS 이상으로 버린 구간"은 `segments`의 `SIGNAL_LOST`로 그리고, 그 밖에 연속 점 시각 차가 10초를 넘으면 끊긴 구간으로 그린다.
2. US5-5 "사진 접근 권한 거절"은 Photo Picker를 쓰면 권한 요청이 없다(선택기 사용 불가·취소를 같은 흐름으로 처리).
3. (2026-11-05 인터벌 제거로 삭제)
4. 2026-10-21 clarify 반영: 서버 DEM 범위(6절), 카카오맵 경로 지도(5절), 짧은 기록 전송 보류(15절). 5절의 001 원칙 관계와 15절의 서버 미완료 run 정리는 확인 필요로 남겼다.

## 15. 짧은 기록 전송 보류 (2026-10-21 clarify)

- **Decision**:
  - 보류 대상: 006 종료 처리에서 `ShortRunPolicy.shouldHold(start, tracking, rules)`(`core/domain/report`, 009 소유)가 true인 기록. 조건은 FR-006과 같다: 거리 < 500m 또는 이동 < 3분, 004가 배치한 목표를 채운 스테이지 러닝(`tracking.completed == true`)가 아님, 측정(`ASSESSMENT`)이 아님, 종료 사유가 `START_FAILED`가 아님. 기준값은 `report-rules.json`의 `minDistanceMeters`·`minMovingMs`를 그대로 쓴다.
  - 보류 방법: Room `run_upload_holds(runId PK, heldAt)` 표를 둔다. 006이 `RunRepository.finish`로 종료 tracking을 쓰는 같은 트랜잭션에서 이 행을 넣는다(001 `RunRepository.finish`에 `holdUpload: Boolean` 인자 추가, 기본 false). 트랜잭션을 나누면 그 사이에 `SyncWorker`가 tracking 행을 보낼 수 있어서다. 001 `SyncCoordinator`는 hold 행이 있는 run의 `START`를 뺀 영역 outbox 행(`TRACKING`·보충 묶음·`REPORT`·004 `JUDGEMENT`)을 보내지 않고 남겨 둔다. `START` 행은 러닝 시작 때 이미 보냈으므로 그대로다(001 1.1.0 규칙). 진행 중 tracking 행을 보내지 않는 기존 규칙과 같은 자리에 조건 하나를 더하는 것이다.
  - 풀기(전송): 아래 셋 중 먼저 오는 때에 hold 행을 지우고 sync를 깨운다. outbox 행은 그대로라 지우는 순간부터 평소처럼 나간다.
    1. "보관"을 고름: hold 행을 지운다. report(비율·통과 null, `TOO_SHORT`)는 종료 처리가 묻기 전에 이미 로컬에 썼으므로 그 outbox 행도 같이 나간다.
    2. 응답 없이 결과 화면을 나감: `ResultViewModel`이 화면 이탈(닫기·뒤로 가기, `onCleared`)에서 "보관"과 같은 처리를 한다.
    3. 앱 종료: 프로세스가 죽으면 위 두 경로가 돌지 않는다. 그래서 **다음 프로세스 시작 때** 남은 hold 행을 모두 풀고 보낸다. `Application.onCreate`에서 계정 DB를 연 직후 `ReleaseStaleUploadHolds`를 한 번 부르고, 그 뒤에 `SyncWorker`를 예약한다. 시작 시점에는 결과 화면이 열려 있을 수 없으므로 남은 hold는 모두 "응답 없음"이다. 시스템이 프로세스 종료 뒤 결과 화면 back stack을 복원해도 hold가 이미 풀렸으므로 "저장할까요?"를 다시 묻지 않고 판정 없이 보관된 상태로 보인다.
  - 버리기: 한 트랜잭션에서 hold 행, 그 run의 보내지 않은 outbox 행, run 집계(경로·구간 포함), 009 `run_report_details`를 지운다. 001 data-model 16절의 "outbox 삭제는 ack 반영과 같은 트랜잭션에서만"의 예외이며 이 경로 하나만 허용한다. 종료 tracking 영역이 이미 서버에 ack된 기록(hold 전에 다른 경로로 보낸 경우)은 지우지 않고 "보관"과 같이 처리하고 "판정 없이 보관" 문구를 보인다(FR-006). 지우는 outbox 행은 `PENDING`만이다. `SYNCING` 행(예: 시작 때 보낸 `START`가 아직 전송 중)은 건드리지 않는다. 그 뒤 ack가 왔을 때 대상 outbox 행이나 run 행이 없으면 001 sync는 오류 없이 무시한다. 그래야 늦게 온 ack 때문에 sync가 실패하거나 같은 행을 반복해서 보내지 않는다.
  - (2026-11-16 폐기, S15P31E104-622: "워치만" 방식을 없애 이 예외도 없다.) "워치만" 기록: 013이 휴대폰으로 넘긴 뒤 저장하는 경로라 006 종료 처리를 거치지 않는다. 013이 정하기 전까지 hold를 만들지 않는다(임시). 대신 결과 화면은 짧은 기록이면 결과 알림 진입에서 똑같이 "저장할까요?"를 묻는다. hold가 없어 기록이 이미 서버로 나가므로 "버리기"를 골라도 지우지 않고 "판정 없이 보관" 안내 문구를 보인다(spec FR-006 예외). **확인 필요(후속: 013)**: 013 수신 저장에도 같은 hold를 걸지. 걸게 되면 이 예외를 없앤다.
- **Rationale**: clarify 결정을 그대로 따른다. 종료 순간 사용자는 아직 답하지 않았으므로 서버에 올리지 않아야 "버리기"가 로컬 삭제만으로 끝난다. 프로세스 종료 순간에는 코드를 확실히 돌릴 수 없으므로 "앱이 종료되면 보낸다"는 다음 실행 때 보내는 것으로 보장한다. hold를 outbox 행 상태가 아니라 별도 표로 두면 006 종료 뒤 009·004가 추가로 만드는 report·GAP 보충·judgement 행도 같은 조건 하나로 막힌다.
- **Alternatives considered**: outbox `state`에 `HELD`를 더하면 run 하나에 행이 여러 개 생길 때마다 상태를 맞춰야 하고 001 상태 전이(`PENDING → SYNCING → SYNCED`)를 바꿔야 한다. 결과 화면에서 일정 시간(예: 5분) 뒤 자동 해제는 clarify 결정에 없는 규칙을 더한다. `ProcessLifecycleOwner` `ON_STOP`에서 푸는 방식은 앱을 잠깐 내려도 풀려 버려 "버리기"를 못 하게 된다. WorkManager 지연 작업으로 푸는 방식은 프로세스가 죽어도 돌지만 결과 화면이 열려 있는지 알 수 없다.
- **결정(001 담당, 2026-10-26)**: 서버는 시작한 지 24시간이 지나도 종료되지 않은 run(`ended_at` 없음)을 만료로 표시한다(001 T179·T180, S15P31E104-264). 행은 지우지 않고 `expiredAt`을 붙여 다른 기기에 알리며, 다른 기기는 보낼 outbox 행이 없으면 그 run을 로컬에서 지운다. 만료 뒤 종료 tracking이 올라오면 서버는 받아서 만료를 푼다(오프라인으로 늦게 올라오는 "보관" 기록 보호). 009는 따로 구현하지 않는다. 만료 전 24시간 동안은 서버에 시작 영역이 남고, 001 `InitialRestore`는 `endedAt`이 없는 서버 run을 완료 기록으로 보지 않는다.


## 16. 늘리기 거리 여유·경사 보정·처짐 저장 (2026-11-09)

- **Decision**: (2026-11-16 폐기, S15P31E104-622: 실제 거리만 쓰고 두 필드는 만들지 않는다.) 001 계약 1.7.0이 `FixedTimeDistanceMeasurement.gapDistanceMeters?`·`Report.paceCollapsed?`를 추가하고 009가 계산·저장·판정·표시한다. 같은 고정 시간 구간의 GAP 거리는 페이스 판정과 같은 DEM → 기기 고도 → 없음 순서로 계산하며 고도 자료가 없으면 null이다. 판정 거리는 GAP 거리 우선, 없으면 실제 거리다. 기록 유지·도전 모두 목표 거리 × 0.99 이상이어야 한다.
- **Rationale**: 30분 누적 거리는 1~3분 창의 GPS 흔들림이 상쇄되고 한쪽 편향(1~3%)이 남는다는 팀 판단으로 1% 여유를 초안으로 둔다. 70%·처짐의 페이스 여유를 거리에 다시 주면 거리 조건이 페이스 판정과 같아져 의미가 없어진다. GAP 거리로 판정하면 언덕이라는 이유만으로 거리 조건에서 실패하는 문제도 줄인다.
- **Decision**: (2026-11-16 폐기, S15P31E104-622: 저장하지 않고 화면에서 다시 계산한다.) `paceCollapsed`는 true·false·미판정 null로 저장한다. 화면은 저장값을 읽고 1.7.0 전 null만 기존 소거법을 쓴다. 실패 이유는 미완료 → 처짐 → 범위 70% 미달 → 거리 부족 또는 목표 기록 미달 순서다. 실제 거리·기록 줄은 항상 보이고 판정 거리가 다르면 경사 반영 거리를 덧붙인다. 거리 부족 문구는 원래 목표와 판정 거리의 차이를 쓴다. 규칙 버전은 `report-1.4.0`이며 이전 결과를 다시 판정하지 않는다.
