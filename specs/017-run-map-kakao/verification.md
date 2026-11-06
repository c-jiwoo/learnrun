# 017 검증 기록

## P2 공용 모듈 이동 뒤 009 회귀 확인 — T027 (2026-10-28)

- 기준: `origin/dev` `1b249655`에서 만든 `017-run-map-kakao/p1`, 그 위의 `017-run-map-kakao/p2`. P1·P2 MR은 아직 올리지 않았다.
- 바뀐 것: 카카오맵 키·플래그 BuildConfig, release 고정, SDK 의존성, consumer 규칙, `KakaoMapInitializer`를 `feature/report`에서 `:core:map`으로 옮겼다. 결과 화면 `RouteMapSelector.choose`는 `KakaoMapAvailability.usable`에 맡기고, `KakaoRouteMap`의 생명주기 연결은 `MapViewLifecycleEffect`로 바꿨다. 결과 화면이 고르는 결과와 그리는 내용은 바꾸지 않았다.
- 명령: `:core:map:testDebugUnitTest :core:map:testReleaseUnitTest :feature:report:testDebugUnitTest :app:compileServerDebugKotlin :app:compileServerReleaseKotlin`
- 결과
  - core:map debug 16개(`KakaoMapAvailabilityTest`, `KakaoMapBuildConfigTest`, `KakaoMapInitializerTest`, `MapViewLifecycleTest`) 통과. release 2개(`KakaoMapBuildConfigTest`, release 플래그 false·빈 키) 통과.
  - feature:report 188개 중 186개 통과. `RouteMapSelectorTest`(지도 선택·지도 오류 시 RouteCanvas 전환·경로 없음·좌표 미전송)와 `RouteCanvasTest`는 모두 통과했다.
  - 실패 2개는 `CardImageTest`의 FileProvider 공유 URI·EXIF 테스트다. 같은 테스트를 `origin/dev` `1b249655`를 따로 받은 worktree에서 돌려도 똑같이 2개가 실패해, 이번 변경과 무관한 기존 실패로 본다(이 PC의 Windows 임시 경로 환경으로 추정, 원인은 확인하지 않았다).
  - app server debug·release 컴파일 성공. `LearnRunApplication`은 `com.learnrun.core.map.KakaoMapInitializer`를 부른다.
- 하지 않은 것: ARM 실기기에서 키·플래그를 켜고 결과 화면 카카오맵을 띄우는 수동 확인(009 quickstart)은 하지 않았다. 이 PC에 카카오 앱 키가 없다.

## P6 최종 회귀 — T060 (2026-10-29)

- 기준: `017-run-map-kakao/p6`(P1 → P2 → U2 → U1 → U3 → P6 순서로 쌓은 브랜치). 아직 어느 MR도 dev에 합쳐지지 않았다.
- 명령: `:core:map:testDebugUnitTest :core:map:testReleaseUnitTest :core:domain:test :core:designsystem:testDebugUnitTest :feature:tracking:testDebugUnitTest :feature:report:testDebugUnitTest :app:testFakeDebugUnitTest :app:assembleFakeDebug --continue`
- 결과
  - core:map debug 16개·release 2개, core:domain 1,636개, core:designsystem 53개, feature:tracking 190개, app fakeDebug 236개 모두 통과했다. app에는 015 기본 시나리오 6개(`BuiltInScenarioTest`)와 017 경로 시나리오 3개(`LiveRouteScenarioTest`)가 들어 있다.
  - feature:report 188개 중 186개 통과. 실패 2개는 P2에서 `origin/dev`에서도 똑같이 실패하는 것을 확인한 `CardImageTest`(FileProvider·EXIF)다. 009 경로 지도 테스트(`RouteMapSelectorTest`, `RouteCanvasTest`)는 통과했다.
  - `:app:assembleFakeDebug` 성공.
- 에뮬레이터(galaxy_s24, x86_64 + arm64 변환, 카카오 키 없음)
  - 첫 측정 러닝 화면이 실제 경로 대체 화면으로 바뀌고 파란 점·진행 방향·"지금" 말풍선이 보이는 것을 확인했다.
  - `adb emu geo fix`로 넣은 위치만으로는 측정이 3분을 못 넘기고 무효로 끝나, 긴 경로는 디버그 화면 목록에 샘플 경로를 임시로 넣어 확인했다(커밋하지 않음). 원인은 속도·걸음 입력이 없어 멈춤으로 본 것으로 추정하며 확인하지 않았다.
- 하지 않은 것: 카카오 앱 키가 없어 카카오맵 렌더러(`KakaoRunMap`)를 실제로 띄워 보지 못했다. 이 렌더러는 컴파일·대역 테스트만 거쳤다. ARM 실기기 정합(T036·SC-006), 펼친 지도 두 렌더러 확인(T053), 화면 생명주기(T029), 2시간 성능(T055·T056), 화면 꺼짐 배터리(T058), 네트워크 실측(T059)은 실기기와 키가 있어야 해서 남겼다.

## 카카오맵 에뮬레이터 확인 — 2026-10-29

- 환경: galaxy_s24 에뮬레이터(x86_64, arm64 변환 지원), fakeDebug, `local.properties`에 네이티브 앱 키와 `learnrun.kakaoMapEnabled=true`. 콘솔에는 `com.learnrun.fake`·`com.learnrun`과 팀 debug 키 해시를 등록했다(사용자 작업).
- 기본 설치(`primaryCpuAbi=x86_64`)에서는 SDK 네이티브 라이브러리(`libK3fAndroid.so`, ARM만 있음)를 못 읽어 초기화가 실패했고, 앱은 죽지 않고 실제 경로 대체 화면으로 그렸다. 초기화 실패 경로(FR-009)를 실제로 확인한 셈이다.
- `adb install --abi arm64-v8a`로 다시 설치하면 SDK가 로드되고 인증 요청이 나간다. 작은 지도는 카카오맵 위에 실제 경로 선·파란 점·진행 방향·"지금" 말풍선과 카카오 로고가 보였다.
- 처음에는 펼친 지도에서 경로·점이 보이지 않았다. 화면이 이미 RESUMED일 때 `MapView.start` 전에 `resume`을 불러 SDK가 NullPointerException을 냈기 때문이다(T063에서 수정). 수정 뒤 펼친 지도에서 전체 맞춤·경로 선·지금 위치·말풍선이 보이고 NullPointerException 로그는 0건이었다.
- 참고: SDK가 debug 로그(`K3fAApi`)에 인증 요청 헤더를 그대로 찍는다. 앱 키는 원래 앱에 들어가는 값이지만, release에서 이 로그가 나오는지는 001 결정 뒤 release를 켤 때 확인해야 한다(T059).
- 한계: 실기기가 아니라 ARM 변환 에뮬레이터이고, GPS는 `adb emu geo fix`로 넣은 가상 위치라 도로 정합(SC-006)·성능·배터리는 확인하지 않았다. 측정은 속도·걸음 입력이 없어 3분 전에 무효로 끝나 긴 경로는 보지 못했다.

## US4·US5 에뮬레이터 확인 — 2026-10-29

- 기준: `017-run-map-kakao/u5`(u4 위). fakeDebug를 galaxy_s24 에뮬레이터에 `--abi arm64-v8a`로 설치, 카카오 키·플래그 켬.
- US5 출발 전 지도 카드: 러닝 준비 화면 지도 카드가 카카오맵으로 바뀌고, GPS가 잡힌 지금 위치에 "내 위치" 말풍선이 보였다. 날씨 칩은 그대로 지도 위에 있다.
- US4 측정 무효 결과: 짧게 달리다 멈춰 "달린 시간이 3분이 안 돼요"로 끝난 측정에서, 결과 화면 지도가 카카오맵 위 실제 경로(출발·도착 표시)로 나왔다. 사유 타일·제목·조언·"다시 재기"는 그대로다.
- 테스트: feature:assessment 37개, feature:prerun 124개, feature:tracking 190개, core:designsystem 53개 통과. app fakeDebug 컴파일 성공.
- 남은 것: 실기기(Galaxy S25 Ultra) 확인은 앱 로그인 뒤 진행한다(T070).

## 실기기 확인 — Galaxy S25 Ultra(SM-S938N), 2026-10-29

- 기준: `017-run-map-kakao/u5`(T071·T072 반영) fakeDebug, 카카오 키·플래그 켬. 사용자 동의로 제자리에서 짧게만 확인했고, 테스트 러닝 기록은 "버리기"로 지웠다.
- 출발 전 지도 카드(US5): 카카오맵 위 실제 GPS 위치에 "내 위치" 핀, 카카오 로고, "GPS 잡혔어요" 태그, 날씨 칩·출처가 보였다.
- 달리는 중 작은 지도(US1): 카카오맵 위 지금 위치 점·자동 일시정지 표시·"자동으로 멈췄어요" 말풍선이 보였다(당시 기준. 자동 일시정지 표시는 2026-11-06 제거). 앱을 백그라운드로 보냈다 다시 열어도(화면 off/on과 같은 pause·resume) 지도가 돌아왔다. 앱(com.learnrun.fake) 프로세스의 NullPointerException·강제 종료 로그는 0건이었다(같은 시각 다른 삼성 시스템 프로세스의 NullPointerException 로그 4줄은 앱과 무관).
- 펼친 지도(US3)에서 두 결함을 찾아 고쳤다.
  - T071: 제자리라 경로가 한 점이면 전체 맞춤이 타일 없는 확대 수준까지 들어가 하얗게 보였다. 짧은 경로는 따라가기 확대 수준으로 가운데에 둔다.
  - T072: SDK 비대칭 여백(setPadding)이 기대한 대로 중심을 옮기지 않아 지금 위치가 아래 시트 밑에 그려졌다. 여백을 쓰지 않고, 카메라 이동이 끝난 뒤 화면 좌표로 가려지지 않는 영역 가운데로 한 번 더 옮긴다. 지금 위치는 늘 좌표→화면 변환으로 그린다. 첫 수정(이동 직후 바로 보정)은 이전 카메라 기준으로 계산돼 지도가 엉뚱한 곳으로 가서 다시 고쳤다.
  - 수정 뒤 펼친 지도에 실제 위치 타일, 지금 위치 점, "지금" 말풍선이 시트 위 영역 가운데에 보였다.
- 하지 않은 것: 실제로 걷거나 달리며 경로가 도로 위에 겹치는지(SC-006), 1km 표시, 화면을 실제로 끈 상태(잠금 PIN 때문에 백그라운드 전환으로 대신함), 2시간 성능·배터리, 실기기 측정 무효 결과 지도(에뮬레이터에서만 확인)는 확인하지 않았다.
