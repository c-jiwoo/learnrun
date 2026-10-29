# Implementation Plan: 달리는 중 실제 경로 지도

**Branch**: `017-run-map-kakao/spec` | **Date**: 2026-10-28 | **Spec**: [spec.md](spec.md)

**Input**: 017 spec FR-001~019, SC-001~007, 2026-10-28 Clarifications.

## Summary

작은 지도와 펼친 지도에 006이 저장한 실제 경로를 표시한다. RunSessionReader는 유지하고 `core/domain/tracking/LiveRouteReader`를 따로 만든다. ActiveRunSessionHolder만 이를 구현하며 RunEngine이 점 저장·1km 완료·신호 끊김 시작과 종료·복원 때 발행한다. 매초 비교·복사하는 snapshot에는 긴 목록을 넣지 않는다.

009의 초기화·사용 조건·BuildConfig·SDK 의존성·생명주기 연결은 새 Android library `:core:map`으로 옮긴다. tracking의 LiveRouteMap은 카카오맵 또는 배경 없는 실제 경로 그림을 고른다. 카카오 경로는 RouteLine, 점·말풍선·1km 표시는 Compose overlay로 그린다. 끝난 조각과 청크는 고정하고 마지막 청크만 갱신한다. 대체 화면은 RunMapScenery.BLANK와 실제 좌표를 로컬 미터로 바꾼 track을 쓴다. 출발 전·카운트다운·측정 무효 화면용 meters-only 가상 강변 모드는 남긴다.

006 mapDotOf의 signalLost→WEAK를 LOST로 바꾸고 마지막 저장 점의 정확도가 나쁜 경우만 WEAK로 표시한다. 이는 006 화면 동작 변경이며 FR-004의 회색 끊김 표시를 맞추기 위한 것이다. 009 결과 화면은 공용 모듈 연결만 옮기고 기존 표시와 오류 처리 결과를 회귀 테스트로 지킨다.

## Technical Context

| 항목 | 내용 |
| --- | --- |
| Language/Version | 001 스택 유지. Kotlin 2.2.20, JVM target 17, domain JVM toolchain 21, AGP 9.4.1. android/gradle/libs.versions.toml과 각 모듈 build.gradle.kts에서 확인. |
| Primary Dependencies | Compose BOM 2026.09.00, Hilt 2.60.1, coroutines 1.10.2, lifecycle 2.10.0, Kakao Map SDK com.kakao.maps.open:android:2.15.2. 버전 변경 없음. |
| Storage | 기존 006 로컬 중간 저장으로 복원. LiveRoute는 in-process StateFlow 전용. 서버 DTO·API 추가 없음. 과거 표시 메타데이터 보존은 data-model 5절 참조. |
| Testing | JUnit5·coroutines test, Robolectric/JUnit4·Compose UI test, ARM 실기기 수동 확인. 성능은 실기기 Compose 계측으로 측정. |
| Target Platform | Android 휴대폰만. minSdk 28, compileSdk 37, app targetSdk 37. iOS·워치 지도는 범위 밖. SDK 사용은 009와 같은 ARM ABI 조건. |
| Project Type | Android 멀티 모듈. domain port → tracking 조립 → designsystem 표시 모델 → tracking renderer. |
| Performance Goals | 새 위치 반영 1초 이내(SC-001), 2시간 경로에서 1초 이상 멎음·1초 초과 조작 지연 0건(SC-002), 오류 후 fallback 1초 이내(SC-003). 화면 꺼짐 60분 지도 그리기 0회·지도 때문에 추가 배터리 사용 없음(SC-005). spec 초안 기준 유지. |
| Constraints | 좌표 로그·서버 전송 금지(SC-004), 001 결정 전 release 플래그 false·키 빈 값 고정. SDK 오류 후 같은 run은 fallback 유지. 타일 미수신과 SDK 오류 구분. 원본 기록 변경 금지. |
| Scale/Scope | 3개 User Story, 작은 지도와 펼친 지도. 1Hz 2시간 약 7,200점 및 이후 입력. 실제 도로 정합·끊김 미연결(SC-006), 정상·대체 화면의 GPS 상태 일치(SC-007). |

## Constitution Check

헌법 1.0.0 기준이다. PASS는 이번 문서 작업에 대한 판정이며 구현·배포 승인과 구분한다.

| 원칙 | Phase 0 전 | Phase 1 후 | 근거·주의 |
| --- | --- | --- | --- |
| I. 세션 시작 시 컨텍스트 확인 | PASS | PASS | AGENTS.md, CLAUDE.md, docs/conventions/jira.md, 헌법, DESIGN·screens, 017 spec, 009 산출물과 관련 코드 확인. 지정된 Cushion 라이브러리는 없다. spec-kit 산출물은 레포에 둔다. |
| II. 스펙과 Jira가 먼저다 | PASS | PASS / 주의 | 기존 017 plan 단계. 코드·Jira·tasks 수정 없음. 구현 전 tasks와 phase Jira 키를 맞춘다. Jira 쓰기는 사용자 확인을 따른다. |
| III. 브랜치·통합 규칙 | PASS | PASS | 현재 017-run-map-kakao/spec, core.hooksPath=.githooks 확인. 커밋·push·MR 없음. 이후 통합 전 최신 상위 브랜치를 merge한다. |
| IV. 이름 규칙과 커밋 단위 | PASS | PASS | 이번에는 브랜치·커밋·MR 생성이나 체크박스 완료 처리 없음. 구현 때 git-naming과 phase 단위를 따른다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 식별자는 원래 이름 유지. 미확인 SDK 기능을 확정된 API처럼 적지 않는다. |

전후 재검토에서 위반은 없다. .specify/extensions.yml이 없어 전후 hook도 없다. 기존 템플릿을 채우고 지정된 다섯 파일만 작성한다.

## Project Structure

### Documentation (this feature)

```text
specs/017-run-map-kakao/
├── spec.md                       # 기존 요구사항, 변경 없음
├── plan.md
├── research.md                   # Phase 0
├── data-model.md                 # Phase 1
├── contracts/live-route-map.md   # Phase 1
└── quickstart.md                 # Phase 1
```

tasks.md는 다음 단계에서 만든다.

### Source Code (repository root)

다음은 구현 때 변경할 위치다. 이번에는 코드를 수정하지 않는다.

```text
android/core/map/                                    # 신규 Android library
├── build.gradle.kts                                 # SDK·키·플래그·release 고정
├── consumer-rules.pro                               # report에서 이동
└── src/
    ├── main/kotlin/com/learnrun/core/map/             # initializer·availability·생명주기 helper
    └── test/kotlin/com/learnrun/core/map/             # BuildConfig·initializer 테스트 이동
android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/
├── LiveRoute.kt                                     # 신규 점·gap·km·현재 상태
└── LiveRouteReader.kt                               # 신규 port
android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/
├── component/RunMap.kt                              # BLANK·실제 track·점/태그 공용화
├── component/RunMapJumpTrack.kt                     # 미터 좌표 투영 재사용
└── route/LiveRouteMapData.kt                         # 신규 SDK 없는 표시 모델
android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/
├── engine/RunEngine.kt                              # 발행·복원
├── engine/ActiveRunSessionHolder.kt                  # LiveRouteReader·clear
├── ui/map/                                         # 신규 LiveRouteMap·KakaoRunMap·변환기
├── ui/RunScreen.kt                                  # 경로 구독·dot-state
└── ui/RunCards.kt                                   # ExpandedMap 실측 km 연결
android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/
├── KakaoMapInitializer.kt                           # core/map으로 이동
├── RouteMapSelector.kt                              # 조건을 core/map에 위임
└── KakaoRouteMap.kt                                 # 공용 생명주기 helper 사용
android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt
android/settings.gradle.kts                         # :core:map 등록
android/app/build.gradle.kts                         # core:map 의존
android/feature/tracking/build.gradle.kts             # core:map 의존
android/feature/report/build.gradle.kts               # 설정·SDK 소유권 이동
```

**Structure Decision**: SDK를 designsystem에 넣지 않아 모든 소비 모듈·Preview·Robolectric으로 네이티브 의존성이 번지는 것을 막는다. tracking은 report를 참조하지 않는다. 공용 UI는 designsystem에 두고 상태별 Preview를 추가한다. 색·글자·간격·반경·그림자는 LearnRunTheme 토큰만 쓰며, 부족한 토큰은 구현 때 DESIGN.md에 먼저 추가한다.

Figma 기준은 달리는 중 248:2, 펼침 227:2, 찾는 중 249:2다. 구현 전 Figma MCP의 get_design_context·get_screenshot으로 확인한다. 가상 동네가 실제 지도 또는 배경 없는 실제 경로로 바뀌는 차이와 GPS 표시 변경은 구현 때 docs/design/screens.md에 적는다. 이번에는 수정하지 않는다.

## Phase 0 / Phase 1 산출물

- Phase 0: [research.md](research.md) — 경로 채널·공용 SDK·렌더링·개인정보 결정.
- Phase 1: [data-model.md](data-model.md) — 원본·표시 모델·불변식·복원 경계.
- Phase 1: [contracts/live-route-map.md](contracts/live-route-map.md) — port·Composable·공용 API 계약.
- Phase 1: [quickstart.md](quickstart.md) — 설정·명령·검증과 측정 절차.

## 남은 확인

- **확인 필요(001 담당 결정)**: 타일에 보이는 영역과 실시간 추종 위치 범위가 카카오로 전달되는 것, 처리 방침·동의 범위. 승인 전 release 사용자는 모두 fallback이다.
- **확인 필요(구현 때 2.15.2 문서로 확인)**: 작은 지도 제스처 끄기, 로고·저작권 위치, 좌표→화면 변환·카메라 이동 listener, 비대칭 padding/중심 offset, RouteLine 부분 갱신·제거·점선 기능.
- SDK 약관·쿼터·초과 비용·타일 외 통계 전송·키 해시 등록·R8/targetSdk 37 호환성은 009 미결 사항을 승계한다.
- 이어 달리기 복원은 새 저장 없이 한다. 1km 지점은 저장 점을 다시 돌려 구하고, 복원 전 구간은 기본 경로색이다([data-model.md](data-model.md) 5절).

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
| --- | --- | --- |
