# 디자인 기준

- 상태: 디오라마 확정(2026-10-21)
- 대상: Android, Kotlin + Jetpack Compose
- 원본: [Figma · 하이파이 · 디오라마](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=175-1341)
- [프로토타입 캔버스](https://claude.ai/artifact/REXzLSti2YLTajVoWKGDgT)는 비공개일 수 있다.

공중에 뜬 3D 섬, 두꺼운 아랫단(lip)이 있는 흰 toy 카드, 3D 키캡 버튼과 Jua 제목을 쓴다. 화면 구성은 spec과 시안을 함께 따르되 다르면 spec을 우선한다. 화면 노드와 확인할 차이는 [화면 대응표](docs/design/screens.md)에 적는다.

## 공용 UI 우선

- feature 화면은 Material 컴포넌트(`Button`, `Card`, `Switch` 등)나 `Modifier`로 공용 UI 모양을 직접 만들지 않고 `core/designsystem`의 `LearnRun*` 컴포넌트를 쓴다.
- 없으면 designsystem에 먼저 추가하고 상태별 `@Preview`를 붙인 뒤 쓴다.
- 화면 전용 장식(섬·지도 등)만 feature에 둔다. 두 화면 이상에서 쓰면 designsystem으로 올린다.
- 아래의 만들 것은 제안 Composable 이름이다.

| 이름(제안 Composable 이름) | 시안의 요소 | 상태 |
| --- | --- | --- |
| `LearnRunPrimaryButton` / `LearnRunSecondaryButton` / `LearnRunTextButton` | 주요·보조·텍스트 버튼 | 있음. 디오라마 키캡 스타일로 바꿔야 함 |
| `LearnRunConfirmDialog` / `LearnRunAlertDialog` | 확인·안내 다이얼로그 | 있음 |
| `SyncStatusBanner` | 동기화·오프라인 배너 | 있음 |
| `LearnRunCard` | toy 카드 | 있음. 퍼지는 그림자는 아직 없음 |
| `LearnRunKeycapButton` | 주요·보조·위험 키캡 | 만들 것 |
| `LearnRunControlButton` | 달리기 원형 조작: 기본·음소거·메트로놈 토글·재생/일시정지·길게 눌러 종료 | 만들 것 |
| `LearnRunChoiceGroup` / `LearnRunChoiceButton` | 세그먼트·키 선택 | 있음. 단일 선택과 복수 선택 지원 |
| `LearnRunToggle` | 켜짐·꺼짐 토글 | 있음 |
| `LearnRunTag` | 상태 태그 | 있음. 아랫단(lip)은 아직 없음 |
| `LearnRunSheet` | 하단 시트 | 만들 것 |
| `LearnRunTopBar` | 뒤로·제목 | 있음 |
| `LearnRunTextField` | 한 줄 입력칸: 비어 있음·입력함·오류·비활성 | 있음(014 친구 코드). 시안 없음 |
| `LearnRunListRow` | 목록 한 줄: 제목·보조 문구·끝 버튼 | 있음(014 친구 목록). 시안 없음 |
| `LearnRunEmptyState` | 빈 목록 안내와 버튼 하나 | 있음(014 친구 목록). 시안 없음 |
| `LearnRunNavIsland` | 하단 메뉴 아일랜드: 홈·기록·설정 | 만들 것 |
| `StageNode` | 단계 노드: 완료·깃발·현재·기록 도전·잠김 | 만들 것 |
| `ZoneEmblem` | 지형 엠블럼 | 만들 것 |
| `PaceGauge` | 느림·범위·빠름 게이지 | 만들 것 |
| `RunMap` | 경로 지도·GPS 상태색을 쓰는 내 위치 마커 | 만들 것 |
| `Island` | 단계별 섬. 단계 번호를 시드로 사용 | 만들 것 |

## 커스텀 테마(LearnRunTheme)

- 앱을 `LearnRunTheme { }`로 감싼다. 화면에서는 `LearnRunTheme` 토큰을 직접 읽는다.
- 색·글자·간격·반경·크기·그림자는 테마 한 곳에 모은다. 화면 코드에 hex 색이나 크기 숫자를 직접 쓰지 않는다.
- 없는 값은 문서 → 코드(`LearnRun*.kt`) 순서로 추가한다. `LearnRunTokensTest` 대비 테스트를 통과해야 한다.
- 크기·간격·반경은 dp, 글자 크기는 sp로 쓴다.
- `MaterialTheme`에도 같은 색과 글꼴을 연결해 두었다. 공용 컴포넌트 내부에서 Material을 쓸 때도 같은 테마를 따른다.
- Android Studio에서 `LearnRunThemeCatalog.kt`의 색·지형·글자 프리뷰를 확인한다.
- 다크 모드는 디자인 전이다. 어두운 모드에서는 Material 색만 임시 팔레트로 바뀌고 커스텀 토큰은 디오라마 값을 유지한다.

```kotlin
LearnRunTheme {
    val textColor = LearnRunTheme.colors.textPrimary
    val numberStyle = LearnRunTheme.typography.numberHero
    val horizontal = LearnRunTheme.spacing.screenHorizontal
    val cardShape = LearnRunTheme.shapes.card
    val keycap = LearnRunTheme.elevation.key
    val iconSize = LearnRunTheme.sizes.icon
    val zone = LearnRunTheme.zones.forStage(stage)
    // 공용 UI에 필요한 토큰과 화면 상태를 전달한다.
}
```

`WhiteGlassTheme` / `LearnRunSpacing` / `LearnRunShapes`는 기존 홈 화면 호환용으로 남겨 두고 나중에 전환한다. 새 화면에서는 쓰지 않는다.

## 색

`LearnRunTheme.colors` 아래 이름이다. 6자리 hex는 코드의 불투명 색 `0xFFRRGGBB`와 같다.

### 바탕·표면

| 토큰 | 값 |
| --- | --- |
| `screen` | #F7F8FF |
| `surface` | #FFFFFF |
| `surfaceSunken` | #EEF1F8 |
| `surfaceTint` | #F1F4FF |
| `field` | #F4F6FB |
| `cardLip` | #DCE2F1 |
| `keyLip` | #D5DCEF |
| `inverseSurface` | #141A2E |

### 글자

| 토큰 | 값 |
| --- | --- |
| `textPrimary` | #141A2E |
| `textStrong` | #3E4660 |
| `textSecondary` | #56607A |
| `textDisabled` | #8A92A6 |
| `onAccent` | #FFFFFF |

### 강조

| 토큰 | 값 |
| --- | --- |
| `primary.start` → `primary.end` | #5C76FF → #7C4DFF |
| `primaryLip` | #2F33B8 |
| `primaryText` | #2E46D8 |
| `accentText` | #5B2FD6 |

### 위험·주의

| 토큰 | 값 |
| --- | --- |
| `danger.start` → `danger.end` | #FF7A68 → #E5483A |
| `dangerLip` | #A8281D |
| `cautionText` | #B8461A |

### 상태

| 토큰 | 값 |
| --- | --- |
| `success` | #1DB97A |
| `successText` | #17714A |
| `warning` | #E0A21E |
| `warningText` | #8A4E0E |
| `warningBackground` | #FFF4E0 |

### 페이스

| 토큰 | 값 |
| --- | --- |
| `paceSlow.line` | #E8892B |
| `paceSlow.text` | #9A5A12 |
| `paceSlow.background` | #FBE6D2 |
| `paceInRange.line` | #3D5AFE |
| `paceInRange.text` | #2E46D8 |
| `paceInRange.background` | #D9E0FF |
| `paceFast.line` | #E0457A |
| `paceFast.text` | #A8274F |
| `paceFast.background` | #FBDCE7 |

### 인터벌

| 토큰 | 값 |
| --- | --- |
| `intervalFast` | #7C4DFF |
| `intervalEasy` | #6F8CFF |
| `intervalWarmup` | #9AA6C4 |

### GPS 마커

| 토큰 | 값 |
| --- | --- |
| `gpsGood` | #3D5AFE |
| `gpsWeak` | #E0A21E |
| `gpsLost` | #8A92A6 |

`primary.brush()`와 `danger.brush()`는 왼쪽 위에서 오른쪽 아래로 잇는다. 그라데이션을 못 쓰는 곳은 두 끝색의 RGB 평균인 `mid`를 쓴다. 밝은 바탕의 강조 글자는 `primaryText`·`accentText`를 쓴다.

`paceSlow`는 느림, `paceInRange`는 범위 안, `paceFast`는 빠름이다. 선·글자·배경을 구분하고 색과 라벨을 함께 쓴다. GPS 마커는 잡힘(`gpsGood`) 파랑, 약함(`gpsWeak`) 주황, 끊김(`gpsLost`) 회색이다. GPS 마커의 회색은 끊김에만 쓴다.

### 글자 대비

- 본문은 실제 배경과 대비 4.5:1 이상을 확보한다. 밝은 장식색을 본문 글자색으로 쓰지 않는다.
- `textDisabled`는 비활성 상태에만 쓴다. 상태 설명은 읽을 수 있는 글자색으로 따로 제공한다.
- 페이스 글자는 각 상태의 `text`와 `background`를 짝지어 쓴다.
- `onAccent`가 그라데이션 전체에서 읽힌다고 가정하지 않는다. 현재 테스트는 `primary.end`·`primaryLip`·`dangerLip` 위 흰 글자의 대비를 확인한다. 실제 글자가 놓이는 배경도 확인한다.

## 지형 10종

`LearnRunTheme.zones.all` 순서다. `forStage(n)`은 지형마다 3단계씩 배정하고 범위를 벗어나면 첫 지형 또는 마지막 지형으로 제한한다. `skyBrush()`는 `skyTop` → `skyMiddle` → `skyHorizon`의 세로 그라데이션이다.

| name | skyTop / skyMiddle / skyHorizon | ground | accent | islandTop / islandLip / islandSoil / islandRock | onSky |
| --- | --- | --- | --- | --- | --- |
| 도시 | #A9CDF2 / #D3E3F3 / #E8ECF2 | #E4E8EE | #5C76FF | #CFE6C1 / #93C27F / #DDB892 / #AE9E91 | #141A2E |
| 강변 | #9CCFF5 / #CDE8F5 / #E1F1DA | #D3EDC6 | #2FA4D9 | #BFE3AE / #8CC377 / #D9B48F / #A8988C | #141A2E |
| 숲 | #94CBEB / #C9E6DA / #DDEFD3 | #C6E4B8 | #2F9E5B | #A9D899 / #74B262 / #C9A07A / #97887D | #141A2E |
| 바다 | #6FC0F0 / #A9DDF7 / #E6F2F2 | #8CCBEE | #1E9BD7 | #8CCBEE / #62B1E2 / #EED7A8 / #B3A18D | #141A2E |
| 사막 | #8FC4F0 / #F7DDAE / #F6E3B9 | #F6E3B9 | #E09A2B | #F6E3B9 / #EACB91 / #E4BA84 / #CB9165 | #141A2E |
| 협곡 | #B9A6E8 / #F4C2A6 / #F1D4BA | #F1D4BA | #D0643C | #F1D4BA / #E3AA86 / #D98860 / #B66141 | #141A2E |
| 설원 | #B7D2EE / #DCE8F5 / #F1F6FC | #F1F6FC | #6FA3D8 | #F1F6FC / #DCE8F5 / #C4D6EB / #9BA9BF | #141A2E |
| 설산 | #7FB2F5 / #B5D3FA / #DCE9FA | #E4ECF7 | #5A7FD6 | #E4ECF7 / #CCDAEE / #B5C8E2 / #8E9CB6 | #141A2E |
| 하늘 | #4F9DF2 / #8CC2F7 / #C4E0FB | #DDEEFF | #3D8BF2 | #FFFFFF / #E8F1FC / #EDF4FD / #D2E1F5 | #141A2E |
| 우주 | #070A22 / #121641 / #161A4A | #22266A | #7C4DFF | #3A3F8F / #8A63FF / #2D3176 / #1E2155 | #FFFFFF |

## 타이포그래피

`LearnRunTheme.typography` 아래 이름이다. 줄 높이는 코드의 배수를 그대로 적었다.

| 토큰 | 글꼴 | 굵기 | 크기(sp) | 줄 높이(sp) | 자간(em) |
| --- | --- | --- | --- | --- | --- |
| `display` | Jua | Regular(400) | 32 | 38 | -0.01 |
| `headline` | Jua | Regular(400) | 23 | 27 | -0.01 |
| `title` | Noto Sans KR | Bold(700) | 16 | 16 × 1.35 | 기본값 |
| `body` | Noto Sans KR | Normal(400) | 15 | 15 × 1.45 | 기본값 |
| `bodySmall` | Noto Sans KR | Normal(400) | 13 | 13 × 1.45 | 기본값 |
| `label` | Noto Sans KR | Bold(700) | 14 | 14 × 1.3 | 기본값 |
| `caption` | Noto Sans KR | Normal(400) | 12 | 12 × 1.45 | 기본값 |
| `micro` | Noto Sans KR | Bold(700) | 11 | 11 × 1.3 | 기본값 |
| `numberHero` | Manrope | ExtraBold(800) | 64 | 64 | -0.05 |
| `numberLarge` | Manrope | ExtraBold(800) | 40 | 40 | -0.05 |
| `numberMedium` | Manrope | ExtraBold(800) | 20 | 20 | -0.04 |
| `numberSmall` | Manrope | ExtraBold(800) | 14 | 14 | -0.04 |

- `number*`는 모두 Manrope 800과 `fontFeatureSettings = "tnum"`을 쓴다. 시간·거리·페이스가 바뀔 때 숫자 폭을 고정한다.
- 글자는 11sp 미만으로 줄이지 않는다.
- 글꼴은 `android/core/designsystem/src/main/res/font/`의 `jua_regular.ttf`, `noto_sans_kr_variable.ttf`, `manrope_variable.ttf`다.
- 라이선스는 `android/core/designsystem/src/main/assets/font_licenses/`, 출처는 같은 디렉터리의 `sources.json`에 둔다.

## 간격

`LearnRunTheme.spacing`을 쓴다. 기본 스케일과 용도별 값을 구분한다. 상단 여백은 시스템 인셋을 기준으로 한다.

| 토큰 | 값(dp) |
| --- | --- |
| `xxs` | 4 |
| `xs` | 6 |
| `sm` | 8 |
| `md` | 12 |
| `lg` | 16 |
| `xl` | 20 |
| `xxl` | 24 |
| `screenHorizontal` | 16 |
| `section` | 14 |
| `cardPadding` | 18 |

## 반경

`LearnRunTheme.shapes`를 쓴다.

| 토큰 | 값 |
| --- | --- |
| `card` | RoundedCornerShape(26.dp) |
| `sheet` | RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), 아래 모서리는 0dp |
| `key` | RoundedCornerShape(18.dp) |
| `segment` | RoundedCornerShape(20.dp) |
| `segmentOption` | RoundedCornerShape(15.dp) |
| `inset` | RoundedCornerShape(18.dp) |
| `badge` | RoundedCornerShape(10.dp) |
| `pill` | RoundedCornerShape(percent = 50) |
| `circle` | CircleShape |

## 크기

`LearnRunTheme.sizes`를 쓴다.

| 토큰 | 값(dp) |
| --- | --- |
| `touchTarget` | 48 |
| `primaryButtonHeight` | 58 |
| `secondaryButtonHeight` | 52 |
| `roundButton` | 44 |
| `controlButton` | 52 |
| `playButton` | 72 |
| `icon` | 20 |
| `controlIcon` | 22 |
| `stepBadge` | 30 |
| `routeMapHeight` | 200 |
| `routeLine` | 4 |
| `routeMarker` | 12 |
| `chartHeight` | 200 |
| `chartStroke` | 2 |
| `chartMarker` | 8 |

`roundButton`의 보이는 크기는 44dp지만 터치 영역은 `touchTarget` 이상으로 확보한다. 순서 목록의 번호 칸은 `stepBadge` 크기에 `shapes.badge`를 쓴다.

경로 지도(`RouteCanvas`·카카오맵)는 블록 높이 `routeMapHeight`, 경로 선 두께 `routeLine`, 출발·도착 점 지름 `routeMarker`를 쓴다. 색은 새로 만들지 않고 경로 선 `gpsGood`, 끊긴 구간 `gpsLost`(점선), 출발 `success`, 도착 `primaryLip`, 바탕 `surfaceSunken`을 쓴다.

공용 차트는 기본 높이 `chartHeight`, 선·0 막대 두께 `chartStroke`, 점 지름 `chartMarker`를 쓴다. 축은 `chartStroke`의 절반 두께이며, 축 여백은 `spacing.lg`, 막대 사이 간격은 `spacing.sm`이다. 축 글자는 `typography.caption`·`colors.textSecondary`, 바탕은 `colors.surface`, 축 선은 `colors.textSecondary`를 쓴다. 계열 색은 기존 `primaryText`·`accentText`·`successText`·`cautionText`를 재사용한다. 점 모양(원·사각형·마름모)과 각 점의 설명으로 출처를 구분한다.

009 AI 피드백은 010 계약의 최대 2문장·각 60자와 `LearnRunTextButton` 하나를 현재 화면 폭·글꼴 배율로 미리 측정한 높이를 대기·완료 상태에 똑같이 쓴다. 고정 dp 값을 임의로 추가하지 않는다. `typography.body`, `spacing.sm`, `spacing.cardPadding`, 기존 `LearnRunCard`·`LearnRunTextButton`을 쓰고 문구가 유난히 많이 줄바꿈되면 카드 안에서 스크롤한다. 이 높이는 상태 전환 동안 고정되며 화면 폭·접근성 글꼴 설정이 바뀌면 다시 측정한다(S15P31E104-277).

009 지표 그래프(`SyncedMetricCharts`)는 같은 차트를 지표별로 위아래로 쌓고, 차트 사이 간격 `spacing.md`, 제목과 차트 사이 `spacing.xs`를 쓴다. 제목은 `typography.label`·`textPrimary`, 커서 시각의 값은 `typography.label`·`textStrong`, 커서 시각 안내는 `typography.caption`·`textSecondary`다. 세로 커서는 `textPrimary` 색에 `chartStroke` 두께다. 값이 없는 지표는 차트 대신 `surface` 바탕에 `spacing.lg` 안쪽 여백으로 "없음"을 쓴다.

배경 띠(`ChartBandColor`)는 새 색을 만들지 않고 아래 토큰을 반투명으로 칠해 띠가 겹쳐도 아래 띠가 보이게 한다. 기본 투명도는 0.6이고, 진한 인터벌 색만 0.24다.

| 띠 | 토큰 | 쓰는 곳(009) |
| --- | --- | --- |
| `NEUTRAL` | `surfaceSunken` | 처음 1km |
| `MUTED` | `cardLip` | 일시정지·멈춘 구간 |
| `TARGET` | `paceInRange.background` | 목표 페이스 범위(y 범위 띠) |
| `CAUTION` | `warningBackground` | 맞바람 안내 구간 |
| `FATIGUE` | `paceFast.background` | 피로 시작 이후 |
| `INTERVAL_FAST` | `intervalFast` | 인터벌 빠른 구간 |
| `INTERVAL_EASY` | `intervalEasy` | 인터벌 회복 구간 |

## 웹 어드민(016)

tailnet 전용 어드민 웹(`web/app/(console)/admin`)은 Figma 시안 없이 위 토큰으로 만든다. 데스크톱 브라우저(1280px 이상)만 지원한다. 웹 토큰은 `web/app/globals.css`의 `@theme`에 같은 이름(kebab-case)으로 옮긴다.

| 토큰 | 값 | 쓰는 곳 |
| --- | --- | --- |
| `adminSidebar` | 240px | 왼쪽 메뉴 폭 |
| `adminContent` | 1200px | 본문 최대 폭 |
| `adminRow` | 48px | 표 한 줄 최소 높이. `touchTarget`과 같다 |
| `adminDialog` | 480px | 확인 다이얼로그 폭 |
| `successBackground` | #DDF5EA | 성공 배지 바탕 |
| `dangerBackground` | #FDE7E3 | 실패 배지 바탕 |
| `adminChart` | 160px | 지표 화면 선 차트 그림 영역 높이 |
| `fontMono` | `ui-monospace, SFMono-Regular, Menlo, Consolas, monospace` | 로그 화면에서 펼친 JSON 원문. 앱에는 쓰지 않는다 |

- 바탕은 `screen`, 메뉴와 카드·표는 `surface`, 표 머리줄은 `surfaceSunken`, 구분선은 `cardLip`이다. 카드·표 바깥 반경은 `inset`, 배지는 `badge`다.
- 표는 키캡 그림자 없이 `card` 그림자만 쓴다. 숫자 열은 `font-number`로 오른쪽 정렬한다.
- 배지 색: 정상·성공은 `successText` on `successBackground`, 탈퇴 대기·주의는 `warningText` on `warningBackground`, 실패는 `cautionText` on `dangerBackground`, 그 밖은 `textStrong` on `surfaceSunken`이다.
- 선 차트(웹 `LineChart`): 선 두께 2, 면 채우기 없음, 바탕은 `surface` 카드, 기준선·위쪽 선은 `cardLip`, 축 글자는 `textSecondary`의 `caption`. 계열이 둘 이상이면 범례(색 표시 + 이름 + 지금 값)를 둔다. 값·시각은 hover 툴팁으로 보인다.
  - 범주형 계열 색은 이 순서로 고정한다: `primary.start` → `warningText` → `success`. 넷째 계열은 만들지 않는다(패널을 나눈다). dataviz 팔레트 검사(밝기·채도·색약 구분)를 통과한 조합이다.
  - 로그 수준은 상태 색이다: ERROR `danger.end`, WARN `warning`, INFO `primary.start`, DEBUG·TRACE·기타 `textDisabled`. 수준 배지는 ERROR 실패, WARN 주의, 그 밖은 기본 배지다.
- 메뉴 현재 항목은 `primaryText` on `surfaceTint`다. 버튼은 웹 공용 `Button`(주요·보조·위험)을 쓴다. 위험 버튼은 `danger.start` → `danger.end` 면에 `primary`와 같은 lip 두께(5→2)로 `dangerLip`을 쓰고, 퍼지는 그림자는 넣지 않는다(웹 토큰 `shadow-danger`, `shadow-danger-pressed`).

## 그림자·키캡

`LearnRunTheme.elevation`의 `Keycap` 값이다. 그림자 색은 알파를 포함한 코드 표기 `0xAARRGGBB`다.

| 토큰 | lip(dp) | pressedLip(dp) | shadowColor | shadowBlur(dp) | shadowOffsetY(dp) |
| --- | --- | --- | --- | --- | --- |
| `card` | 5 | 5 | 0x21243060 | 34 | 18 |
| `key` | 4 | 1 | 0x1A243060 | 22 | 10 |
| `primary` | 5 | 2 | 0x523D5AFE | 26 | 16 |

면 아래에 같은 모양의 lip 색을 깔고 그 아래에 퍼지는 그림자를 둔다. 카드에는 `colors.cardLip`, 보조 키에는 `colors.keyLip`, 주요·위험 키에는 `colors.primaryLip`·`colors.dangerLip`을 쓴다. 누르면 lip을 `pressedLip`으로 줄이고 면을 그 차이만큼 내린다. 카드의 lip은 누르기 전후가 같다.

## 아이콘

- lucide만 쓰고 이모지는 쓰지 않는다.
- 선 두께는 2를 기준으로 한다. 기본 크기는 `sizes.icon`(20dp), 달리기 조작 아이콘은 `sizes.controlIcon`(22dp)이다.
- 선 두께처럼 아직 코드 토큰이 없는 값은 공용 컴포넌트를 만들 때 토큰으로 추가한다. 화면에 숫자를 직접 넣지 않는다.

## 모션

- 화면 진입은 0.35초 동안 아래에서 위로 올라오며 페이드한다.
- 키캡은 lip 변화와 면 이동으로 눌림을 표현한다. 축소 효과를 함께 쓰면 기존 기준인 0.97배를 적용한다.
- 모션 값은 현재 `LearnRunDimens`에 없다. 구현할 때 공용 토큰으로 추가하고 화면별로 하드코딩하지 않는다.
- 과한 애니메이션은 쓰지 않는다. 달리는 중 숫자와 상태를 읽는 데 방해가 되지 않게 한다.
