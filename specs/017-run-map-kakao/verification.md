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
