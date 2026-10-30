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

공식 근거: [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd), [Ktor 서버 플랫폼](https://ktor.io/docs/server-platforms.html), [Ktor 엔진](https://ktor.io/docs/server-engines.html), [ADB](https://developer.android.com/tools/adb). 구현 초기에 API 28과 대상 실기기에서 HTTP·WebSocket·종료 smoke 검증을 통과시킨다. 토큰은 query/log에 넣지 않고 브라우저 메모리에만 둔다. 2026-10-29 연결 명령(§11)은 토큰을 URL fragment로 넘기며, 방문 기록에 남을 수 있는 한계는 §11에 적었다. 무선 디버깅을 끄고 PC 포워딩 listener도 loopback인지 확인한다.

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

---

아래 10~15절은 2026-10-29 spec에 더한 US4·US5(FR-024 수정, FR-025~035, SC-010~014)의 결정이다. 1~9절의 결정은 바꾸지 않는다. 같은 날 D2 현장 테스트에서 고친 S15P31E104-340(MR !310: 시뮬레이터 화면 세션 복원, 본 앱 달리기 중 시작 차단, 러너 값 변경 표시, 새 실행 때 대시보드 재접속과 WS ping, 종료 때 닫힌 로그 쓰기)을 전제로 한다.

## 10. 결과 판정(US4, FR-025·026)

- **Decision**: 실행이 끝나거나 중단되면 앱이 그 실행의 결과 JSON을 만들고 기존 `AssertionEvaluator`로 시나리오 `expected.assertions`를 판정한다. 결과 JSON 생성기는 지금 `app/src/testDebug`의 `SimulationResultJson`을 `app/src/debug`로 옮겨 JVM 테스트와 앱이 같은 코드를 쓴다. record는 테스트 저장 공간(반영 모드면 운영 공간)의 종료 확정 기록, coaching·transition은 실행 로그의 coaching.decision·run.event, fatigue는 008 평가 기록에서 읽는다. 판정은 실행 로그에 `execution.judged`로 남기고 앱 화면과 대시보드가 같은 값을 보인다. 테스트 저장 공간은 실행을 정리할 때 닫히므로(`release`) 종료 기록은 정리 직전에 읽고, 실행 로그도 정리 때 닫히므로 판정은 그 전에 끝내 `execution.judged`를 남긴다. coaching은 음성 큐가 받은 요청(`VoiceGuidanceQueue.requests`, 관찰만 하는 seam), fatigue는 달리는 동안의 `@FatigueSignals`를 실행 로그에 남겨 JVM harness와 같은 기준으로 센다. 종료 기록의 fatigueSignals는 008이 종료 뒤 보충해 판정 시점에는 비어 있을 수 있다.
- **Rationale**: 기본 6종의 assertion target은 record·coaching·transition·fatigue 네 가지이고, 모두 앱에 이미 있는 데이터다. 판정 규칙을 새로 만들지 않고 JVM과 같은 evaluator·결과 형식을 쓰면 SC-010의 "로그를 손으로 대조한 결과와 100% 같음"을 같은 코드로 보장한다. 판정은 표시일 뿐 FR-008의 앱 재생 동일성 범위를 넓히지 않는다.
- **Alternatives considered**: 웹에서 로그를 받아 JS로 판정하면 JVM evaluator와 규칙이 두 벌이 된다. 판정을 PC 스크립트로만 제공하면 현장에서 앱 화면만 보는 경우에 쓸 수 없다.

coaching.decision 관찰 payload에 지금은 문구·ticket만 있으므로 phraseKey를 더한다(웹 계약 1.1.0). 실행 시작 때 러너 값·준비 코스·시작 상태가 시나리오와 다르면 `comparison.disabled`와 바뀐 항목을 실행에 기록하고 판정하지 않는다. 중단·실패한 실행은 마지막 가상 시각보다 늦은 atMs의 assertion과 값을 찾을 수 없는 path를 NOT_EVALUABLE로 둔다. 실패 판정이 아니다. 판정 결과는 실행이 끝나고 실제 5초 안에 나와야 하며(SC-010) 판정 때문에 실행 종료나 저장 공간 복귀를 늦추지 않는다.

## 11. 연결 명령(US4, FR-027)

- **Decision**: 레포 `scripts/simulator_connect.py`(Python 3, 표준 라이브러리만)를 둔다. ① `adb devices`로 기기가 정확히 하나인지 확인 ② `adb forward tcp:18765 tcp:18765` ③ 앱이 서버를 켠 동안 앱 전용 저장소 `files/simulator/session-token`에 쓴 토큰을 `adb exec-out run-as <package> cat`으로 읽기 ④ 기본 브라우저로 `http://127.0.0.1:18765/#token=<토큰>` 열기. 대시보드는 fragment의 토큰으로 `POST /session`을 보낸 뒤 `history.replaceState`로 주소에서 지운다. package는 기본으로 `com.learnrun.fake`·`com.learnrun` 중 토큰 파일이 있는 쪽이며 `--package`로 고를 수 있다.
- **Rationale**: 토큰을 손으로 옮기는 단계가 0개가 된다(SC-011). fragment는 HTTP 요청에 실리지 않으므로 서버 요청 기록·query에 남지 않는다. `run-as`는 debuggable 앱과 USB adb 승인이 있어야 하므로 `adb forward`와 같은 신뢰 범위이고 FR-002를 넓히지 않는다. 토큰 파일은 서버를 끄면 지운다.
- **Alternatives considered**: 클립보드 복사 후 붙여 넣기는 손 단계가 남는다. 토큰을 query로 넘기면 서버 로그·Referer에 남을 수 있다. logcat에 토큰을 찍으면 같은 기기의 로그를 읽는 모든 도구에 노출된다. 스크립트가 직접 세션을 열고 세션 키를 넘기는 방식은 노출 범위가 같고 세션이 하나뿐이라 이점이 없다.

브라우저 방문 기록에 fragment가 남을 수 있다는 점은 알려진 한계다. 토큰은 서버를 끄거나 새로 켜면 폐기되고 같은 PC의 loopback에서만 쓸 수 있으므로 debug 도구 범위에서 받아들인다. 스크립트는 토큰을 표준 출력에 찍지 않는다.

## 12. 웹 실행 시작·중단(US4, FR-028)

- **Decision**: 웹 계약에 `GET /scenarios`(이름·scenarioId·revision·initialSpeed·capabilities)와 WS 명령 `execution.start {scenario, speed}`·`execution.stop {}`을 더한다. 서버 스레드에서 받아 앱 버튼과 같은 `SimulatorSession.start/stop`을 세션 스레드에서 부른다. 웹에서 시작한 실행은 늘 테스트 저장 공간과 시나리오 러너 값을 쓴다. 러너 편집·저장 공간 선택·되돌리기 명령은 웹에 없다.
- **Rationale**: 앱과 같은 진입점을 쓰면 로그인 확인·본 앱 달리기 차단·시작 조건 검사가 그대로 적용된다(S15P31E104-340의 A1·A2). 실행이 시작되면 -340의 `follow`가 열린 소켓을 새 실행에 다시 붙인다. 운영 데이터를 바꾸는 반영 모드를 웹에서 열지 않아 원격 실수의 영향을 테스트 공간으로 한정한다.
- **Alternatives considered**: 웹에서 반영 모드까지 열면 PC에서 운영 계정을 바꿀 수 있어 확인 다이얼로그를 웹에도 두 벌 만들어야 한다. 웹 시작을 별도 세션 객체로 만들면 앱 화면과 상태가 갈라진다.

거절 코드: 실행 중 `INVALID_STATE`, 로그인 전 `NOT_SIGNED_IN`, 본 앱 달리기 진행 중 `APP_RUN_ACTIVE`, 준비 실패는 기존처럼 FAILED 상태와 message. `execution.*`의 command.result는 실행 로그가 아니라 보낸 소켓에만 보낸다(course.save와 같다).

## 13. 반영 모드 저장 공간과 백업(US5, FR-024·029~031)

- **Decision**: 반영 모드는 `SimulatorStorage.enter`를 하지 않고 운영 계정 DB를 그대로 쓴다. 시작 직전 `UserDatabaseProvider.lock()`으로 계정 DB를 닫고 `learnrun-<userId>.db`와 `-wal`·`-shm`을 `files/simulator/backups/<userId>/`에 복사한 뒤 다시 연다. 메타데이터 `backup.json`에 계정·백업 시각·만든 실행·앱 버전·Room 스키마 버전을 적는다. 되돌리기는 계정 DB를 닫고 파일을 지운 뒤 백업을 복사해 다시 연다. 계정마다 백업은 하나이며 새 반영 실행 전에 덮어쓸지 묻는다.
- **Rationale**: 계정 DB 한 파일에 기록·계정 설정·outbox가 모두 있으므로(8절) 파일 단위 백업이 가장 단순하고 빠지는 데이터가 없다. Room은 계정 전환 때 `current`를 다시 내보내므로 되돌린 뒤 화면이 새 DB를 다시 읽는다. minSdk 28의 SQLite는 `VACUUM INTO`를 쓸 수 없어 닫고 복사한다.
- **Alternatives considered**: 기록별로 지우는 롤백은 스테이지·연속 기록·XP처럼 파생된 값을 모두 되돌려야 해 틀리기 쉽다. 반영 실행을 별도 namespace에서 돌리고 끝난 뒤 운영 DB로 병합하면 결과는 같지만 병합 규칙이 새로 생긴다.

기기 설정(음성 안내 DataStore·권한 SharedPreferences 등)은 백업 대상이 아니다. 되돌릴 때 Room 스키마 버전이 백업과 다르면 거절한다. 본 앱 달리기가 진행 중이거나 시뮬레이터 실행 중이면 백업·되돌리기를 하지 않는다. 백업 이후 운영 DB가 바뀌었는지는 파일 수정 시각으로 알 수 있으므로 되돌리기 확인 문구에 백업 시각과 함께 보인다.

fake flavor는 S15P31E104-342에서 가짜 서버 상태를 파일로 저장하게 바뀌는 것을 전제로, 그 상태 파일도 같은 백업에 넣고 함께 되돌린다. 넣지 않으면 되돌린 뒤 동기화가 가짜 서버의 반영 기록을 다시 내려받는다. -342 전에는 반영 모드를 fake flavor에서도 허용하되 앱 재시작 없이 쓰라고 안내한다.

강제 종료 뒤 복구도 같은 저장 공간을 써야 하므로 복구 marker에 storageMode를 넣는다(data-model 8절). REFLECT 복구는 테스트 저장 공간에 들어가지 않는다.

## 14. 가상 시작 시각 이동과 시작 상태(US5, FR-032·033·035)

- **Decision**: 반영 모드는 실행을 시작한 실제 시각 T에서 `startedAt' = T − endAtMs`로 가상 시계를 옮긴다. monotonic 원점은 `elapsedRealtime(T) − endAtMs`, bootCount는 기기의 실제 값이다. "시나리오 초기 상태"로 시작하면 initialData의 모든 시각을 같은 Δ = startedAt' − 원래 startedAt만큼 옮기고 localDate·belongingWeek처럼 날짜에서 나온 값은 옮긴 시각과 시나리오 zoneId로 다시 계산한다. 그 뒤 시작 조건 비교·판정은 지금과 같다. "지금 계정 상태 그대로"는 seeder를 건너뛰고 시나리오 kind에 맞는 앱의 기존 시작 준비 경로로 시작 요청을 만든다. ASSESSMENT는 003 측정 계획, MAINTENANCE·CHALLENGE·INTERVAL은 004/005의 오늘 계획과 체크인이다. 체크인은 시나리오 initialData.checkIn, 없으면 "통증 없음·피로 3"을 쓴다. 이 모드는 시작 조건 검사와 판정을 하지 않는다.
- **Rationale**: 배속 ≥ 1이므로 가상 시각은 늘 실제 시각보다 앞서지 않는다. 끝난 기록은 실행을 시작한 시각에 끝난 과거 기록이 되고, 실행 중 배속을 바꿔도 미래 기록이 생기지 않는다(SC-012). 10x~60x에서는 실제로 마친 시각과 몇 분 차이다. 원점을 실제 monotonic에 맞추면 반영 실행 중 강제 종료해도 006 복구가 실제 시계와 같은 기준으로 공백을 계산한다. 같은 Δ를 initialData에 적용하면 측정·스테이지 도달과 달리기 사이의 상대 간격이 유지된다.
- **Alternatives considered**: 시나리오 날짜 그대로 반영하면 본 앱에 과거 날짜 기록이 생기고 주간 횟수·연속 기록이 맞지 않는다. 주 단위로 반올림해 옮기면 요일 정렬은 유지되지만 기록 날짜가 오늘이 아닐 수 있어 SC-012와 다르다.

Δ가 주 경계와 맞지 않으므로 주 단위로 집계하는 004 값(주간 완료 횟수 등)은 원래 시나리오와 다를 수 있다. 기본 6종의 assertion은 record·coaching·transition·fatigue뿐이라 영향이 없다. 주 단위 값을 비교하는 assertion이 생기면 반영 모드에서는 NOT_EVALUABLE로 둔다. 기기 부팅 후 경과 시간이 endAtMs보다 짧아 monotonic 원점이 음수가 되면 반영 모드 시작을 거절하고 이유를 보인다.

"시나리오 초기 상태"의 덮어쓰기 범위는 seeder가 쓰는 profile·foundation·ladders다. 기존 달리기 기록과 거기서 나온 연속 기록·XP는 지우지 않는다. initialData 안의 기록·측정·사다리·예약 ID는 실행마다 새 ID로 바꾸고, 서로 참조하는 ID(측정 ↔ 스테이지 assessmentId 등)는 같은 대응표로 함께 바꾼다. 같은 시나리오를 여러 번 반영해도 앞선 기록과 충돌하거나 덮어쓰지 않으며(spec Edge Cases), 판정은 기존처럼 논리 ID 대응(comparison.recordIdentity=logical-mapping)으로 비교한다. 같은 ID를 덮어쓰는 방식은 반영을 쌓아 가며 본 앱 흐름(첫 측정 → 달리기 1회 → 2회)을 보는 목적과 맞지 않아 쓰지 않는다.

스테이지가 있는 계정은 프로필 주간 횟수를 예약으로만 바꾼다(001 RESERVATION_REQUIRED). 그래서 운영 계정에 스테이지가 있고 주간 횟수가 시나리오와 다르면 "시나리오 초기 상태"를 만들 수 없다. 이 확인은 백업 전에 하고, 막히면 백업·계정 변경 없이 계정 값·시나리오 값과 "지금 계정 상태"로 시작하라는 안내를 보이고 멈춘다(2026-10-29 실기 확인 뒤 추가). 첫 측정 뒤 이어 달리기를 반영할 때는 "지금 계정 상태"를 쓴다.

시나리오 initialData의 스테이지(측정·사다리·스테이지 상태)는 엔진 재생용으로 손으로 정한 값이라 004 서버 규칙을 거친 기록이 아니다. 예를 들어 첫 측정 사다리가 가리키는 사다리 예약이 없어, 반영 모드로 복원하면 서버가 사다리를 STAGE_RULE_VIOLATION으로 거절하고 그 사다리를 참조하는 기반 상태·달리기 기록도 동기화되지 못한다(2026-10-29 fake 빌드 실기 확인. ID를 새로 매긴 것과는 관계없다). 그래서 스테이지가 든 시나리오를 "시나리오 초기 상태"로 반영하면 본 앱 화면 확인용으로만 쓰고 확인 뒤 되돌린다. 화면은 이 조합을 고르면 경고를 보이고, server 빌드는 실제 서버에 거절된 기록이 남으므로 이 조합을 시작하지 않는다. 되돌리기는 계정 DB와 가짜 서버 상태를 함께 되돌려 막힌 outbox까지 정리한다. 서버 규칙에 맞는 스테이지를 만드는 복원(예약 생성·사다리 재계산·단계 진행 기록)은 이번 범위 밖이다.

알려진 한계(2026-10-29 실기 확인): 기록 시각은 실행마다 "그 실행을 시작한 실제 시각 − endAtMs"로 정한다. 그래서 앞 반영이 끝난 직후 그보다 긴 시나리오를 반영하면 뒤 기록의 시작 시각이 앞 기록보다 이르고 두 기록의 시간이 겹친다. 예: 15분 첫 측정 뒤 26분 normal-run을 반영하면 기록 목록에서 normal-run이 첫 측정 아래에 온다. 두 기록 모두 오늘 날짜로 남고 판정·스테이지 반영은 정상이다. 직전 기록 뒤로 미루면 시작 시각이 실제 시각보다 늦어져 미래 기록이 생길 수 있어 이번 범위에서는 바꾸지 않는다. 순서가 중요하면 앞 실행이 끝나고 다음 시나리오 길이만큼 기다린 뒤 반영한다.

첫 측정 시나리오 `first-assessment.json`은 kind=ASSESSMENT, profile만 있고 stage는 null이다. 편한 페이스로 측정 최소 시간을 넘겨 달린 뒤 종료하며, expected는 003 규칙(최소 측정 시간 충족, 유효 측정)을 그대로 따른다. 측정 결과·출발 단계 선택 화면은 앱의 기존 흐름이 보이며 015가 대신 만들지 않는다.

## 15. 실제 서버 빌드의 반영 모드(US5, FR-034)

- **Decision**: `BuildConfig.FLAVOR`가 server인 debug 빌드에서 반영 모드로 시작하면 "서버 계정까지 전송되고 되돌리기로 서버 기록은 지워지지 않는다"는 확인을 한 번 더 받는다. 확인하면 전송 차단 없이 평소 동기화를 쓴다. fake flavor는 추가 확인이 없다. 되돌리기 확인 문구에도 server 빌드면 "되돌려도 서버의 기록은 남고, 다음 동기화 때 다시 내려올 수 있다"를 덧붙인다.
- **Rationale**: 사용자 결정(2026-10-29 Clarifications)이다. 서버 연동 화면까지 실제처럼 확인하는 대신, 되돌리기 범위가 기기 안이라는 점을 두 번 알린다.
- **Alternatives considered**: server 빌드에서 막는 안과 되돌리기 전까지 전송을 막는 안은 clarify에서 고르지 않았다. 전송을 막으면 되돌리지 않고 둔 outbox 처리가 별도 규칙으로 필요하다.
