# 015 기술 조사와 결정

기준일 2026-10-22. [spec.md](spec.md)의 Clarifications를 우선한다. 아래 결정은 구현 계획이며 현재 코드가 이미 제공하는 기능과 구분한다.

## 1. 모듈 경계와 릴리스 제외

- **Decision**: `:core:simulator`는 순수 Kotlin/JVM으로 만들고 `core:domain`만 참조한다. 앱 연결·서버·UI는 `app/src/debug`, 웹은 debug assets에 둔다. 앱에서 simulator와 서버를 debugImplementation으로만 참조한다. engine 통합 테스트는 `feature:tracking` testImplementation으로 simulator를 사용한다.
- **Rationale**: 시나리오를 브라우저·Android 없이 재사용하면서 006 엔진을 복제하지 않는다. 현재 settings에 app·wear·core(domain/data/designsystem/fixtures)·feature(foundation/onboarding/assessment/fatigue/interval/prerun/stage/tracking/report/feedback)·benchmark가 있다. 별도 feature 모듈 없이 기존 debug 진입점에 붙일 수 있다. app의 fixtures도 이미 debugImplementation이다.
- **Alternatives considered**: fixtures에 모두 넣으면 기존 샘플 주입과 시간·이벤트 런타임이 얽힌다. 별도 `feature:simulator`는 지금 규모에서는 조립 계층만 늘어난다. BuildConfig 분기만으로 숨기면 클래스·데이터가 릴리스에 남을 수 있어 제외했다.

app에는 api 차원의 fake/server가 있으며 fakeRelease·fakeBenchmark는 비활성이다. SC-008은 serverRelease의 runtime 의존성, DEX, manifest, assets까지 확인한다. 새 라이브러리는 catalog와 모듈별 lockfile을 함께 갱신한다.

## 2. 센서 교체와 Hilt

- **Decision**: debug 소스셋에 실제/가상 소스를 감싸는 전환형 입력 묶음을 바인딩한다. 준비 단계에서 실행 모드를 잠그고 종료까지 바꾸지 않는다. 기존 main 바인딩은 소유 모듈에서 소스셋별로 분리한다. release와 benchmark에는 실제 구현만 연결한다. 실행 중 가상 소스가 실패하면 실행을 실패 처리하며 실제 센서로 fallback하지 않는다.
- **Rationale**: `TrackingDataModule`의 LocationUpdates 바인딩과 `TrackingModule`의 MonotonicClock 공급이 이미 있다. WatchLiveData와 FatigueSignals의 `@BindsOptionalOf`는 선택적 존재를 뜻할 뿐 교체 기능이 아니다. `RunEngineFactory`는 StepCounterSource·BarometerSource와 stepCounter.available을 직접 받으므로 걸음/기압 포트와 availability를 추출해야 한다. 구독 취소 완료 후 새 실행을 시작하고 세대 식별자로 늦게 도착한 이전 콜백을 버린다.
- **Alternatives considered**: debug 전용 Hilt 모듈 전체 교체는 항상 가상 모드가 되어 기존 실제 GPS debug 검증이 불편하다. Hilt 테스트용 모듈 교체를 일반 debug 앱 런타임 선택으로 사용하지 않는다. app에서 같은 타입을 재바인딩하면 중복 바인딩이므로 채택하지 않는다.

가상 실행에서는 위치·걸음·기압·워치·배터리·날씨·외부 보충까지 같은 입력 묶음을 쓴다. GPS 수신 공백은 fixes만 중단한다. 현재 LocationAvailability.OFF는 위치 서비스 OFF 의미이므로 끊김 이벤트에 쓰지 않는다. 워치 준비 조건에는 기존 WatchStatusProvider도 공급한다. 008 FatigueSignals는 실제 피로 계산 결과를 관찰하며 생성기가 판정을 만들어 넣지 않는다.

## 3. 가상 시간과 결정적 순서

- **Decision**: 시나리오의 wall start·timezone·monotonic origin·bootCount를 함께 고정한다. 가상 시계와 대기/timeout 포트를 분리해 주입하되 같은 시간 진행기를 참조한다. runner의 tick·wake·종료 저장 재시도, 음성 큐의 gather delay·timeout을 모두 가상 시간에 연결한다. release 구현은 기존 delay/timeout과 SystemClock을 사용한다.
- **Rationale**: RunEngine은 MonotonicClock 기준이지만 RunEngineRunner는 실제 delay를 사용한다. VoiceGuidanceQueue도 elapsedMs와 delay/withTimeoutOrNull을 함께 사용한다. RunRecovery는 같은 boot에서 monotonic 차이, 다른 boot에서 wall 차이와 Clock.now 기반 만료 검사를 한다. 시계만 배속하면 대기와 복구가 어긋난다. 이 변경은 006의 규칙 변경이 아니라 시간 공급 경계 추가다.
- **Alternatives considered**: 샘플만 빠르게 보내거나 모든 delay를 배속으로 나누면 정지·배속 전환 때 남은 대기와 이벤트 순서가 깨진다. Android 시스템 시간을 바꾸는 방식은 다른 기능과 OS에 영향을 주므로 제외한다.

JVM은 한 TestCoroutineScheduler·dispatcher를 공유한다. 같은 시각에는 저장된 이벤트/명령 순서 → 입력 채널 순서(위치, 걸음, 기압, 워치, 배터리, 날씨) → 엔진 tick/wake → 파생 처리·저장 순으로 drain한다. 코루틴을 같은 scheduler에 넣는 것만으로 이 순서가 보장되지는 않으므로 harness가 각 단계 완료를 기다린다. 중복 tick/wake는 기존 엔진 규칙대로 처리한다. 테스트 음성 출력은 시나리오의 고정 완료 지연으로 응답하며 실제 TTS 지연은 비교하지 않는다.

앱은 실제 경과 시간에 배속을 곱해 진행 목표를 정하되 그 사이 모든 가상 deadline을 순서대로 처리한다. 처리 지연을 따라잡기 위해 입력을 버리지 않는다. 일시정지는 진행기 자체를 멈추고 대기 잔량을 유지한다. 웹 응답·인증 만료·화면 갱신은 실제 시간이다. 앱 입력은 같은 이력에서 동일하고 계산 결과는 관찰·비교만 한다.

## 4. 러너·코스·오차 모델

- **Decision**: 체력 preset은 편집 가능한 입력 기본값이다. 피로 곡선은 시작 시 자동 값을 기준으로 끝값까지 선형 보간한 뒤 유지한다. 직접 지정은 항목별 우선이며 해제하면 현재 시각의 자동 값으로 돌아간다. RUN은 자동/지정 페이스·케이던스, WALK는 지정 걷기 값, STOP은 이동·걸음 0을 사용한다. 심박 곡선은 계속 진행한다.
- **Rationale**: 생리학 예측 없이 008의 입력 경계를 재현한다. 코스 이동은 가상 경과 시간과 속도를 적분하고 잔여 걸음 소수부를 보존한다. GPS 끊김에도 실제 코스 위치는 진행한다. 오차 위치와 실제 위치는 분리한다. seed·채널·샘플 index를 SHA-256 counter 입력으로 쓰는 simulator-1 규약으로 오차를 생성해 웹 연결이나 누락 여부가 다음 난수에 영향을 주지 않게 한다.
- **Alternatives considered**: 플랫폼 기본 Random 구현에만 기대거나 수신할 때 난수를 소비하면 버전·배속·연결 여부에 따라 달라질 수 있다. GPS 위치를 엔진 결과로 되먹이는 방식은 판정과 생성기를 결합하므로 제외한다.

거리 기준 구간은 반열림 구간이며 고도 경계는 연속이어야 한다. 바람은 현재 코스 구간의 날씨 입력으로 전달한다. 현재 HeadwindDetector는 context.weather를 생성 때 고정하므로 날씨 공급 seam이 추가로 필요하다. 맞바람 계산식·100m 집계·안내 규칙은 바꾸지 않는다. 코스 반복이 끝나면 STOP으로 바꾸고 달리기 종료는 저장된 별도 종료 명령에 맡긴다.

## 5. 장애·워치·복구

- **Decision**: 끊김은 식별자 있는 구간 집합으로 관리하며 겹친 구간이 모두 끝나야 복구한다. 워치 연결 끊김은 측정·버퍼링 지속, 방전은 측정 중단이다. 재연결은 013 수신·중복 제거·보충 경계로 미전달 값을 넘긴다. 휴대폰 케이던스로 워치 공백을 메우지 않는다.
- **Rationale**: 013의 WATCH_RETRY·출처·보충 규칙을 우회하지 않아야 한다. WatchLiveData만으로 종료 기록 보충까지 구현됐다고 볼 수 없다. 현재 실제 WatchLiveDataSource가 확인되지 않아 통합 완성은 013에 의존한다. RunTrackingService의 실제 배터리 브로드캐스트도 가상 실행에서는 차단해야 한다.
- **Alternatives considered**: 연결 끊김과 방전을 같은 빈 Flow로 처리하면 재전송 검증이 불가능하다. 015가 RunRecord에 심박을 직접 채우면 013 검증이 아니므로 제외한다.

강제 종료는 개발자가 adb로 한다. 시뮬레이터 실행 상태는 복원하지 않는다. 앱 재실행 시 저장된 시나리오를 선택하고 recovery.resumeAtMs에서 시간원을 준비하되 006 복구 선택 완료 전에는 입력을 내보내지 않는다. 새 simulationId가 기존 앱 runId에 연결되며 기록·checkpoint는 006이 만든 것만 읽는다. 시나리오의 origin/bootCount와 재개 시각이 checkpoint보다 앞서면 거절한다. 실제 재실행 지연은 입력 생성에 반영하지 않는다. 일반 신규 실행 초기화와 복구용 DB 열기를 별도 경로로 둔다.

## 6. 로컬 서버와 접근 제한

- **Decision**: NanoHTTPD + nanohttpd-websocket(NanoWSD) 2.3.1을 debug에 고정한다. `127.0.0.1:18765`에만 열고 USB ADB forward로 연결한다. 서버를 켤 때 128비트 이상 난수 토큰을 앱 화면에 표시하고, 브라우저가 이 토큰으로 세션 하나를 연다. 새 세션이 열리면 이전 세션을 닫고, 끄면 소켓·토큰을 폐기한다. 앱의 승인 다이얼로그·1회용 ticket·명령 requestId 중복 방지·revision 동시 수정 검사는 두지 않는다(사용자·브라우저 하나뿐인 debug 도구라 비용 대비 효과가 낮다, analyze S1·S2).
- **Rationale**: 작은 정적 페이지와 양방향 이벤트에 맞고 공식 저장소에 Android 임베딩 사용이 명시돼 있다. 인증·Origin/Host·프레임/연결 제한은 adapter가 책임진다. loopback과 ADB 자체는 브라우저 신원 인증이 아니다.
- **Alternatives considered**: Ktor CIO는 코루틴·라우팅에 유리하지만 이 범위에서는 의존성과 설정이 크다. 공식 Android Native 지원표를 Android/JVM 임베딩 보장으로 해석하지 않는다. 직접 HTTP/WebSocket 구현은 파서·프레임·종료 처리를 유지해야 하므로 제외한다.

공식 근거: [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd), [Ktor 서버 플랫폼](https://ktor.io/docs/server-platforms.html), [Ktor 엔진](https://ktor.io/docs/server-engines.html), [ADB](https://developer.android.com/tools/adb). 구현 초기에 API 28과 대상 실기기에서 HTTP·WebSocket·종료 smoke 검증을 통과시킨다. 토큰은 query/log에 넣지 않고 브라우저 메모리에만 둔다. 무선 디버깅을 끄고 PC 포워딩 listener도 loopback인지 확인한다.

## 7. 대시보드와 GPX

- **Decision**: 정적 진입 페이지 하나와 로컬 JS/CSS/vendor를 debug assets에 둔다. Leaflet 1.9.4와 uPlot 1.6.32을 동봉하고 파일 해시·라이선스를 기록한다. uPlot 버전은 공식 package.json에서 확인한 1.6.32로 고정하며 런타임 CDN은 사용하지 않는다. OSM 타일만 HTTPS로 받는다. GPX는 브라우저 DOMParser로 읽고 경로 하나를 선택해 정규화된 코스 JSON을 보낸다. 앱이 다시 검증해 원자적으로 저장한다.
- **Rationale**: 웹 빌드 서버 없이 USB 접속만으로 쓸 수 있다. 타일 실패 시에도 경로·차트·로그는 남는다. 공급/계산 계열, 실제 코스/오차 위치/기록 경로를 분리하고 null은 공백으로 그린다. 브라우저는 원본 GPX 미리보기와 경로 선택을 담당하고 앱/JVM은 JSON 계약 하나를 쓴다.
- **Alternatives considered**: React 앱과 별도 개발 서버는 설치·배포 단계가 늘어난다. 직접 차트 구현은 줌·누락값 처리가 늘어난다. 앱 XML 파싱은 파일 전송과 파서 의존성을 추가한다. GPX의 여러 trkseg를 자동으로 잇거나 원래 timestamp로 속도를 정하는 것은 spec과 다르다.

[Leaflet 배포](https://leafletjs.com/download.html), [uPlot](https://github.com/leeoniya/uPlot), [OSM 타일 정책](https://operations.osmfoundation.org/policies/tiles/), [GPX 1.1](https://www.topografix.com/GPX/1/1/)을 따른다. OSM 출처를 표시하고 대량 사전 다운로드/동봉은 하지 않는다. 정상 Referer·브라우저 캐시를 유지한다. XML 문자열을 DOM에 삽입하지 않고 숫자 필드만 추출한다.

## 8. 저장 격리와 결과 비교

- **Decision**: 실행마다 초기 데이터의 불변 사본과 해시, 앱/규칙/생성기 버전을 묶는다. app debug 조립부에서 실행별 테스트 DB·설정·outbox namespace를 선택하고 네트워크 동기화를 차단한다. 결과를 보관한 뒤 새 공간에 초기 데이터를 복원한다. fake flavor만으로 격리됐다고 간주하지 않는다.
- **Rationale**: DataModule의 UserDatabaseProvider·Clock·SyncScheduler와 기존 Room 경로는 fakeDebug에서도 사용된다. 이전 기록·피로 상태·예약 이벤트가 새 실행에 들어가면 SC-002·FR-024를 만족하지 못한다. 기존 001 타입을 사용하되 운영 계정 공간은 열지 않는다.
- **Alternatives considered**: 실제 DB에 샘플 표시만 추가하면 실제 목록·동기화로 샐 수 있다. 실행 전 운영 DB 삭제는 안전하지 않고 이전 결과도 잃으므로 제외한다.

비교는 정규화한 값과 순서를 대상으로 한다. 실행 ID·실제 실행 시각은 제외하고 runId 등은 논리 ID 대응표로 바꾼다. 같은 실행의 복구·재전달에서는 ID 유지·중복 여부를 직접 검사한다. 값 정밀도는 시나리오 comparison 규약으로 고정한다. 첫 차이의 가상 시각·경로·기대/실제 값을 보고한다. 기대값은 고정 fixture이며 실행 결과로 자동 덮어쓰지 않는다.

T015에서 시뮬레이터 테스트 공간(core/data의 StorageSpace, debug app의 SimulatorStorage)은 계정 DB 파일(`learnrun-sim-<namespace>-<userId>.db`)만 분리하며, 그 안의 기록·계정별 설정·outbox도 함께 격리한다. 기기 설정인 음성 안내 DataStore(VoiceGuidanceSettings)·재동의 표시(ReconsentMarks)·권한 SharedPreferences는 분리하지 않고 시뮬레이터가 변경하지 않는 것을 전제로 하며, 이를 바꾸는 시나리오는 별도 작업으로 다룬다. 테스트 공간에서는 동기화 예약·전송과 모든 OkHttp 요청을 차단한다.

## 9. 단계와 검증 범위

- **Decision**: Foundational에서 시간/입력/저장 경계와 계약을 만든 뒤 US1→US2→US3으로 진행한다. 기본 6종은 정상·페이스 이탈/복귀·인터벌·후반 피로·GPS 공백/복구·휴대폰+워치 연결 공백/재연결이다. JVM 모델 테스트는 core, 실제 엔진 통합은 feature/tracking에서 실행한다.
- **Rationale**: 순수 JVM 모듈이 Android feature를 참조하지 않아야 한다. coroutine scheduler 외에 명시적 drain이 있어야 동시에 도착한 입력 순서도 재현된다. 007·008·013 미완성은 001 FR-021 샘플로 웹 관찰·명령·비교만 검증하며 SC-009 통합 완료와 분리한다.
- **Alternatives considered**: 브라우저 E2E만으로는 계산의 10회 동일성과 첫 불일치 진단이 어렵다. 015가 미완성 판정 기능을 구현하면 원본 규칙이 갈라진다.

Phase 0 미정 사항은 위 결정으로 닫았다. 라이브러리 Android 호환성·실기기 성능·미완성 의존 기능은 설계 미정이 아니라 후속 검증 위험으로 추적한다.
공식 버전 확인: [uPlot package.json](https://raw.githubusercontent.com/leeoniya/uPlot/master/package.json).
