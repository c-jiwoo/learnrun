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
  - 첫 측정 달리기 화면이 실제 경로 대체 화면으로 바뀌고 파란 점·진행 방향·"지금" 말풍선이 보이는 것을 확인했다.
  - `adb emu geo fix`로 넣은 위치만으로는 측정이 3분을 못 넘기고 무효로 끝나, 긴 경로는 디버그 화면 목록에 샘플 경로를 임시로 넣어 확인했다(커밋하지 않음). 원인은 속도·걸음 입력이 없어 멈춤으로 본 것으로 추정하며 확인하지 않았다.
- 하지 않은 것: 카카오 앱 키가 없어 카카오맵 렌더러(`KakaoRunMap`)를 실제로 띄워 보지 못했다. 이 렌더러는 컴파일·대역 테스트만 거쳤다. ARM 실기기 정합(T036·SC-006), 펼친 지도 두 렌더러 확인(T053), 화면 생명주기(T029), 2시간 성능(T055·T056), 화면 꺼짐 배터리(T058), 네트워크 실측(T059)은 실기기와 키가 있어야 해서 남겼다.
