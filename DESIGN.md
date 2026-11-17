# 디자인 기준

- 상태: 디오라마 확정(2026-10-21)
- 대상: Android, Kotlin + Jetpack Compose
- 원본: [Figma · 하이파이 · 디오라마](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=175-1341)
- [프로토타입 캔버스](https://claude.ai/artifact/REXzLSti2YLTajVoWKGDgT)는 비공개일 수 있다.

공중에 뜬 3D 섬, 두꺼운 아랫단(lip)이 있는 흰 toy 카드, 3D 키캡 버튼과 굵은 Noto Sans KR 제목을 쓴다. 화면 구성은 spec과 시안을 함께 따르되 다르면 spec을 우선한다. 화면 노드와 확인할 차이는 [화면 대응표](docs/design/screens.md)에 적는다.

## Wear OS 예외 (013)

- S15P31E104-489: 두 모드는 기존 WATCH 배치로 시간·거리·페이스·심박·케이던스를 함께 표시한다. 가장자리 링은 목표 진행률이며 `primaryStart`를 유지한다. 페이스·심박·일시정지로 링 색을 바꾸지 않는다. 목표 없음·휴대폰 지표 만료 때 숨긴다. PHONE_WATCH 심박 게이지(396)를 대체하고 조작 영역에는 휴대폰 조작 안내를 둔다.
- `Learn Run_watch.zip`(2026-10-30)의 원형 시안은 Wear 전용 `WearScreenTokens`로 적용한다. 배경은 #242A40 → #080B16, 기본 글자는 #FFFFFF, 보조 글자는 #B8C0DC, 비활성 글자는 #858997, 표면은 #292D3D다. 주요 버튼은 #484FFF → #704BFF, 강조 페이스는 #8097FF, 심박·빠름은 #FF609C, GPS 잡힘은 #30D99A, GPS 대기는 #FFAD45, 링 바탕은 #343A50이다. 색은 PNG 참고값이며 Figma 원본 토큰 확인 전까지 잠정값이다.
- 워치 시안 간격은 기존 4·8·12dp를 쓰고, 원형 화면의 안전 여백은 가로 24dp·세로 28dp, 링 안쪽 여백은 8dp·두께 5dp, 주요 키 너비는 콘텐츠의 80%·최소 높이 48dp, 조작 키와 터치 영역은 48dp, 아이콘은 24dp로 둔다. 제목은 14sp, 본문·보조는 최소 11sp, 큰 심박은 46sp, 러닝 시간·준비 목표·요약 거리는 32sp, 보조 수치는 16sp를 쓴다. 시안보다 읽기 쉬운 최소 글자 크기와 터치 영역을 우선하며 작은 화면은 세로 스크롤을 허용한다.

- `android/wear`는 작은 원형 화면과 Wear OS 터치 영역에 맞춰 Wear Compose Material 3의 `MaterialTheme`, `AppScaffold`, `Button`, `Text`를 사용한다. 휴대폰용 디오라마 키캡과 `LearnRunTheme`를 워치에 강제하지 않는다.
- 시안 적용 화면은 위 `WearScreenTokens`를 쓰고, 아직 시안을 적용하지 않은 화면은 Wear `MaterialTheme` 기본 토큰을 쓴다. 새 크기·간격이 필요하면 이 문서에 먼저 정의하고 공용 워치 토큰으로 모은다.
- 같은 워치 UI를 여러 화면에서 쓰면 wear 모듈 안의 공용 컴포넌트로 묶는다. 휴대폰의 005·009·011과 워치 설정 화면은 아래 공용 UI·테마 토큰 규칙을 계속 따른다.
- 러닝·일시정지 화면은 공용 프레임의 고정 조작 영역에 48dp 버튼을 두고 남은 영역의 정보만 스크롤한다. 거리·페이스는 같은 너비의 두 열, 심박·케이던스는 그 아래 한 줄에 표시한다. 케이던스는 수치와 spm을 쓰고 접근성 설명에는 지표 이름도 제공한다. 일시정지는 페이스 상태 자리를 사용하며 정지 중 빠름·범위 안·느림을 함께 표시하지 않는다. PHONE_WATCH 하단 안내는 "휴대폰에서 조작"·"휴대폰에서 재개"로 줄인다. 원형 안전 여백과 글자·조작 크기는 기존 워치 토큰을 유지한다.
- 워치 시안·실기기 확인 여부와 spec 우선으로 달라진 내용은 `docs/design/screens.md`에 남긴다.

## 공용 UI 우선

- feature 화면은 Material 컴포넌트(`Button`, `Card`, `Switch` 등)나 `Modifier`로 공용 UI 모양을 직접 만들지 않고 `core/designsystem`의 `LearnRun*` 컴포넌트를 쓴다.
- 없으면 designsystem에 먼저 추가하고 상태별 `@Preview`를 붙인 뒤 쓴다.
- 화면 전용 장식(섬·지도 등)만 feature에 둔다. 두 화면 이상에서 쓰면 designsystem으로 올린다.
- 아래의 만들 것은 제안 Composable 이름이다.
- 스낵바는 앱 Scaffold 한 곳의 Material `SnackbarHost`로 띄운다. 하단 탭이 있는 화면은 화면 아래에, 하단 탭을 숨긴 첫 실행·달리기 전 화면은 "다음"·"건너뛰기" 같은 CTA가 아래에 고정돼 있으므로 상태 표시줄 아래 위쪽에 띄워 CTA를 가리지 않는다.

| 이름(제안 Composable 이름) | 시안의 요소 | 상태 |
| --- | --- | --- |
| `LearnRunPrimaryButton` / `LearnRunSecondaryButton` / `LearnRunTextButton` | 주요·보조·텍스트 버튼 | 있음. 디오라마 키캡 스타일로 바꿔야 함 |
| `LearnRunConfirmDialog` / `LearnRunAlertDialog` | 확인·안내 다이얼로그 | 있음 |
| `SyncStatusBanner` | 동기화·오프라인 배너 | 있음 |
| `LearnRunCard` | toy 카드 | 있음 |
| `LearnRunNumberKeys` | 큰 숫자와 짧은 라벨 키 한 줄에서 하나 고르기(기록 상세 체감 강도 1~5) | 있음 |
| `LearnRunInsetTile` / `LearnRunCardSegment` | 카드 안 옅은 숫자 칸(얇은 lip), 여러 줄을 한 카드처럼 잇는 위·가운데·아래 조각 | 있음 |
| `LearnRunAiReportPanel` / `LearnRunAiReportSections` | AI가 쓴 글 자리: 옅은 보라 패널(머리 아이콘·제목·안내), 칸 이름 알약이 붙은 흰 조각 쌓기(결과 화면·기록 상세 "AI 코치 한마디"는 안내 줄 없이 쓴다 (2026-11-17 변경, S15P31E104-661)) | 있음 |
| `LearnRunKeycapButton` | 주요·보조·위험 키캡 | 있음 |
| `LearnRunControlButton` / `LearnRunControlToggle` / `LearnRunPlayButton` / `LearnRunHoldButton` / `LearnRunControlDock` | 러닝 원형 조작: 기본·음소거·메트로놈 토글·재생/일시정지·길게 눌러 종료, 흰 알약 조작 독 | 있음 |
| `LearnRunSegmented` | 세그먼트·키 선택 | 있음 |
| `LearnRunToggle` | 켜짐·꺼짐 토글 | 만들 것 |
| `LearnRunSwitch` | 켜짐·꺼짐 스위치: 주요 그라데이션 홈·회색 오목 홈, 흰 손잡이 | 있음 |
| `LearnRunTag` | 상태 태그 | 있음 |
| `LearnRunNewBadge` | 아직 열지 않은 항목의 "새" 표시(주간 리포트 목록 "새 리포트"). `LearnRunStatusPill` 주요색 작은 알약, 기존 토큰만 쓴다 | 있음 |
| `LearnRunSheet` | 하단 시트 | 있음 |
| `LearnRunToastHost` / `LearnRunToastState` | 화면 아래 가운데에 잠깐 떴다 사라지는 어두운 안내(프로필 저장 결과 등). 상태는 `rememberLearnRunToastState()`로 만든다 | 있음 |
| `LearnRunTopBar` / `LearnRunRoundIconButton` | 뒤로·제목, 원형 아이콘 키 | 있음 |
| `LearnRunStepButton` | 면·lip 없이 아이콘만 있는 넘김 키(앨범 이전 달·다음 달). 아이콘 `sizes.icon`·`textSecondary`, 막히면 `textDisabled`, 터치 영역 `touchTarget`. 뒤로 키(흰 원형 키)와 구분하려고 따로 둔다 | 있음 |
| `LearnRunNavIsland` | 하단 메뉴 아일랜드: 홈·기록·설정 | 있음 |
| `SettingsKey` | 설정 그룹 머리·권한 행의 색 아이콘 키 | 있음 |
| `LearnRunSettingsCard` / `LearnRunSettingsRow` / `LearnRunSettingsGroupHeader` | 설정 행 묶음 카드, 행, 그룹 머리 | 있음 |
| `LearnRunTextLink` | 글자만 있는 링크 버튼 | 있음 |
| `StageNode` | 스테이지 노드: 완료·깃발·현재·기록 도전·잠김 | 있음 |
| `ZoneEmblem` | 지형 엠블럼 | 있음 |
| `LearnRunPaceGauge` / `LearnRunPaceTag` | 느림·범위·빠름 게이지, 페이스 상태 태그 | 있음 |
| `RunMap` | 경로 지도·GPS 상태색을 쓰는 내 위치 마커. `scenery = CITY_GRID`는 출발 전 카드용 도심 격자(경로 없음) | 있음 |
| `Island` | 스테이지별 섬. 스테이지 번호를 시드로 사용 | 있음 |
| `StageIslands` / `ZoneSky` | 홈 디오라마: 지난·지금·다음 스테이지 섬과 하늘길, 노드·이름표·추천 알약 / 지형 하늘 바탕 | 있음 |
| `StageTile` | 홈 섬 받침대 위 아이소 바닥 타일 노드. `StageNode`와 같은 상태별 색, 번호·자물쇠는 윗면 마름모에 꽉 차게 눕혀 쓴다 | 있음 |
| `StageMascot` | 홈 가운데 섬 위 마스코트. 오늘 추천 스테이지보다 낮으면 걷기, 같으면 달리기, 높으면 하드 런 스프라이트를 제자리에서 `mascotFps`로 넘긴다 | 있음 |
| `WeekFlags` | 이번 주 깃발 칸 | 있음 |
| `LearnRunStepProgress` | 첫 실행 진행 막대와 단계 수 알약 | 있음 |
| `LearnRunChoiceCard` / `LearnRunChoiceRow` / `LearnRunRadioMark` / `LearnRunCheckBox` / `LearnRunChoiceChip` | 하나만 고르는 선택 카드·줄, 라디오·체크 표시, 작은 선택 칩 | 있음 |
| `LearnRunTextField` | 한 줄 입력 칸: 쉴 때 오목, 초점이면 테두리·lip·바깥 링 | 있음 |
| `LearnRunWheelPicker` / `LearnRunNumberWheel` / `LearnRunNumberWheelSheet` / `LearnRunNumberWheelModalSheet` | 위아래로 굴려 고르는 휠(한 열), 정수·소수 두 열 휠과 단위를 담은 하단 시트(키·몸무게·체중 기록). 화면 맨 위 레이어를 둘 수 없는 곳(스크롤 화면, 대화 창 위)은 창 위에 띄우는 Modal 시트를 쓴다 | 있음 |
| `LearnRunDateWheel` / `LearnRunDateWheelModalSheet` | 연·월·일 세 열 휠과 창 위 시트(011 체중 기록 날짜). 범위 밖 날짜는 열에 나오지 않고, 미래를 막을 때는 끝을 오늘로 준다 | 있음 |
| `LearnRunPickerField` | 직접 치지 않고 눌러서 휠·선택기 시트를 여는 칸. 쉬고 있는 `LearnRunTextField`와 같은 면·테두리, 값이 없으면 placeholder를 `textDisabled`로 | 있음 |
| `LearnRunTimeWheel` / `LearnRunTimeInputPanel` / `LearnRunTimeInputSheet` / `LearnRunTimeInputModalSheet` | 오전/오후·시·분 세 열 휠, 선택된 시·분 숫자를 누르면 같은 자리에서 직접 입력하는 시간 시트. 직접 입력 필터는 쓰는 쪽이 `InputFilters.hour12`·`minute`를 넘긴다 | 있음 |
| `JourneyGoalPicker` | 여정 목표 고르기(003 측정 결과, 004 다음 목표 정하기, 002 설정 목표). 제목·설명·경고 한 줄(있을 때만), `LearnRunChoiceRow` 후보 줄(늘리기·줄이기는 하나, 버티기는 이정표 여러 개), 아래 `LearnRunTextField` 직접 입력 칸(기록·시간 분, 거리 0.1km)과 범위 안내 `caption` | 있음 |
| `LearnRunSquareKey` | 아이콘만 있는 네모 키캡(주간 빈도 −/+) | 있음 |
| `LearnRunIconTile` | 그라데이션 아이콘 타일(권한·배터리 안내) | 있음 |
| `LearnRunCoachRow` / `LearnRunCheckRow` | 코치 카드 한 줄(옅은 아이콘 타일·색 있는 작은 이름·본문, 톤 WARM·BLUE·VIOLET), 앞에 작은 원이 붙은 판정·비교 줄(잘됨 체크·아님 빼기·판정 전 시계, 아이콘만 바꿀 수 있음). 결과 화면 코치 카드·판정 카드와 주간 리포트 상세에서 쓴다. `LearnRunCard`는 `onClick`을 주면 카드 전체가 버튼이다(주간 리포트 짚어보기) | 있음 |
| `FirstRunScaffold` / `FirstRunHeading` / `FirstRunSceneArt` / `MiniIslandTile` | 첫 실행 화면 틀(하늘·디오라마·진행 막대·CTA), 큰 제목, 화면별 도시 섬 소품, 지형 미니 섬 타일 | 있음 |
| `CrowdLoginScaffold` / `RunnerCrowd` | 로그인 첫 화면 틀(가운데 러너 무리·왼쪽 위 로고·아래 내용), 러너 한 명 뒤로 무리와 코치들이 화면을 가로지르는 투명 애니메이션. 재생할 때마다 좌우를 바꾼다 | 있음 |

## 커스텀 테마(LearnRunTheme)

- 앱을 `LearnRunTheme { }`로 감싼다. 화면에서는 `LearnRunTheme` 토큰을 직접 읽는다.
- 색·글자·간격·반경·크기·그림자·모션은 테마 한 곳에 모은다. 화면 코드에 hex 색이나 크기 숫자를 직접 쓰지 않는다.
- 없는 값은 문서 → 코드(`LearnRun*.kt`) 순서로 추가한다. `LearnRunTokensTest` 대비 테스트를 통과해야 한다.
- 크기·간격·반경은 dp, 글자 크기는 sp로 쓴다.
- `MaterialTheme`에도 같은 색과 글꼴을 연결해 두었다. 공용 컴포넌트 내부에서 Material을 쓸 때도 같은 테마를 따른다.
- Android Studio에서 `LearnRunThemeCatalog.kt`의 색·지형·글자 프리뷰를 확인한다.
- 다크 모드는 디자인 전이다. 출시 버전은 기기 다크 모드와 관계없이 라이트로 고정한다(2026-11-13, S15P31E104-578). `LearnRunTheme`의 `darkTheme` 기본값은 `false`이고, 상태바·내비게이션 바 아이콘도 어둡게 둔다. 홈이 우주 지형처럼 어두운 하늘을 보일 때만 상태바 아이콘을 밝게 바꾼다(`간격`의 시스템 바 절). 임시 다크 팔레트(Material 색만 바뀌고 커스텀 토큰은 디오라마 값 유지)는 `darkTheme = true`로 프리뷰할 때만 쓴다.

```kotlin
LearnRunTheme {
    val textColor = LearnRunTheme.colors.textPrimary
    val numberStyle = LearnRunTheme.typography.numberHero
    val horizontal = LearnRunTheme.spacing.screenHorizontal
    val cardShape = LearnRunTheme.shapes.card
    val keycap = LearnRunTheme.elevation.key
    val iconSize = LearnRunTheme.sizes.icon
    val enterSpec = LearnRunTheme.motion.enter.tween<Float>()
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
| `line` | #141A2E, 알파 8% |
| `keyDisabled` | #DDE2EE |
| `keyDisabledLip` | #C5CCDC |
| `scrim` | #141A2E, 알파 42% |
| `scrimSpotlight` | #141A2E, 알파 48% |
| `glass` | #FFFFFF, 알파 82% |
| `glassLip` | #CDD6EC, 알파 95% |
| `thumbLip` | #141A2E, 알파 16% |

`scrim`은 시트 뒤 어둠막, `scrimSpotlight`는 섬 둘레만 밝히는 어둠막의 가장자리 색이다(홈은 잠긴 스테이지도 스테이지 시트로 보여 지금 이 색을 쓰는 화면은 없다), `glass`·`glassLip`은 하단 메뉴 아일랜드의 반투명 면과 lip, `thumbLip`은 스위치 손잡이 아래 lip이다.

### 선택·입력

| 토큰 | 값 |
| --- | --- |
| `selectedSurface` | #F5F3FF |
| `selectedLip` | #4B3FD0 |
| `controlBorder` | #C9D0EA |
| `focusLip` | #C9C2FF |
| `focusRing` | #6C5CFF, 알파 10% |
| `progressDone` | #9DB0FF |
| `progressDoneLip` | #7686E0 |

고른 선택 카드는 `selectedSurface` 면에 `primary.mid` 테두리와 `selectedLip`을 쓴다. 고르지 않은 라디오·체크 칸 테두리는 `controlBorder`다. 입력 칸에 초점이 가면 `primary.mid` 테두리, `focusLip`, 바깥 `focusRing`을 두른다. 진행 막대의 지난 칸은 `progressDone`·`progressDoneLip`, 지금 칸은 `primary`·`primaryLip`, 남은 칸은 `glass`·`glassLip`이다.

### 아이콘 타일

| 토큰 | start → end | lip |
| --- | --- | --- |
| `tileBlue` | #6C8BFF → #3D5AFE | #2F33B8 |
| `tileGreen` | #4CC38A → #2F9E5B | #1F7A44 |
| `tileViolet` | #A07CFF → #7C4DFF | #5B2FD6 |
| `tileAmber` | #FFC65C → #E09A2B | #A9701A |

권한·배터리 안내의 아이콘 타일이다. 흰 아이콘(`onAccent`)을 올린다.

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
| `infoText` | #2E3A7A |
| `accentText` | #5B2FD6 |

### 위험·주의

| 토큰 | 값 |
| --- | --- |
| `danger.start` → `danger.end` | #FF7A68 → #E5483A |
| `dangerLip` | #A8281D |
| `destructive.start` → `destructive.end` | #E8693C → #C8461C |
| `destructiveLip` | #8F2F12 |
| `cautionText` | #B8461A |
| `cautionBackground` | #FFE3DB |
| `cautionLip` | #F2C4B8 |
| `cautionSurface` | #FFF3EC |
| `cautionFill` | #FF6B4A, 알파 0.18 |

### 상태

| 토큰 | 값 |
| --- | --- |
| `success` | #1DB97A |
| `successText` | #17714A |
| `successBackground` | #EAF7EF |
| `successLip` | #C9EAD6 |
| `warning` | #E0A21E |
| `warningText` | #8A4E0E |
| `warningBackground` | #FFF4E0 |
| `warningLip` | #F3DDB4 |
| `noticeBackground` | #FFF8EA (러닝 노란 안내 카드 면) |
| `noticeLip` | #F0D59D (러닝 노란 안내 카드 lip) |
| `paused` | #A3ACC2 |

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

### GPS 마커

| 토큰 | 값 |
| --- | --- |
| `gpsGood` | #3D5AFE |
| `gpsWeak` | #E0A21E |
| `gpsLost` | #8A92A6 |

`primary.brush()`·`danger.brush()`·`destructive.brush()`는 왼쪽 위에서 오른쪽 아래로 잇는다. 그라데이션을 못 쓰는 곳은 두 끝색의 RGB 평균인 `mid`를 쓴다. 밝은 바탕의 강조 글자는 `primaryText`·`accentText`를 쓴다. 설정 안내(`LearnRunSettingsNote`)처럼 옅은 파랑 면 위 긴 안내 글자는 `infoText`를 쓴다.

`paceSlow`는 느림, `paceInRange`는 범위 안, `paceFast`는 빠름이다. 선·글자·배경을 구분하고 색과 라벨을 함께 쓴다. GPS 마커는 잡힘(`gpsGood`) 파랑, 약함(`gpsWeak`) 주황, 끊김(`gpsLost`) 회색이다. GPS 마커의 회색은 끊김에만 쓴다.

`caution*`은 러닝 종료·위치 끊김처럼 되돌리기 어려운 동작의 연한 면(`cautionBackground`), 흰 키의 lip(`cautionLip`), 길게 누르는 동안 차오르는 채움(`cautionFill`)이다. `cautionSurface`는 알림 권한 꺼짐 띠·탈퇴 확인 줄처럼 주의 글자를 얹는 아주 옅은 면이다. `destructive*`는 탈퇴 최종 확인 키(`LearnRunKeycapStyle.DESTRUCTIVE`)의 면과 lip이고, 퍼지는 그림자는 `cautionFill`이다. `paused`는 멈춘 동안의 진행 막대와 신호 대기 중 흐린 숫자다.

### 글자 대비

- 본문은 실제 배경과 대비 4.5:1 이상을 확보한다. 밝은 장식색을 본문 글자색으로 쓰지 않는다.
- `textDisabled`는 비활성 상태에만 쓴다. 상태 설명은 읽을 수 있는 글자색으로 따로 제공한다.
- 페이스 글자는 각 상태의 `text`와 `background`를 짝지어 쓴다.
- `onAccent`가 그라데이션 전체에서 읽힌다고 가정하지 않는다. 현재 테스트는 `primary.end`·`primaryLip`·`dangerLip` 위 흰 글자의 대비를 확인한다. 실제 글자가 놓이는 배경도 확인한다.

## 지형 10종

`LearnRunTheme.zones.all` 순서다. `forStage(n)`은 지형마다 스테이지 3씩 배정하고 범위를 벗어나면 첫 지형 또는 마지막 지형으로 제한한다. `skyBrush()`는 `skyTop` → `skyMiddle` → `skyHorizon`의 세로 그라데이션이다.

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

- `onSky`는 하늘 위에 바탕 없이 바로 쓰는 글자색이다. 홈 위 줄(누적 XP·연속 주)의 숫자와 단위가 이 색을 쓰고, 지금 단계가 아니라 화면에 보이는 하늘의 지형을 따른다. 섬을 끌어 지형 경계를 넘으면 다음 지형 하늘이 절반 넘게 겹친 순간 그 지형 색으로 바꾼다. 홈은 이 색을 `LocalSkyContentColor`로 위 줄 slot에 넣고, 012 위 줄(`HomeEngagementBar`)은 이 값이 있으면 숫자·단위를 그 색으로 쓴다. 글자 뒤에 판을 깔지 않는다(S15P31E104-673).
- `onSky`는 그 지형 `skyTop`·`skyMiddle`·`skyHorizon` 모두에서 대비 4.5:1 이상이다. 가장 낮은 값은 하늘 `skyTop` 6.1:1, 가장 높은 값은 우주 `skyTop` 19.5:1이다(`LearnRunTokensTest`).
- 섬 이름표 중 잠긴 단계 면(반투명 흰색 78%)은 하늘이 비치므로 글자를 `textStrong`으로 쓴다. 우주 하늘 위에서 `textSecondary`는 3.8:1, `textStrong`은 5.7:1이다(`IslandLabelContrastTest`). 전체 여정 지도 단계 이름표도 같다.

## 누적 거리 장면

`LearnRunTheme.distanceScene` 아래 이름이다(`DistanceSceneColors.kt`). 내 기록 > 누적 거리 장면에서만 쓴다.

| 토큰 | 값 | 쓰는 곳 |
| --- | --- | --- |
| `spaceSkyDeep` / `spaceSkyMid` | #070A22 / #121641 | 우주 구간 하늘 그라데이션 |
| `star` / `cloud` | #FFFFFF / #FFFFFF | 별, 구름 |
| `path` | #5C76FF | 지나온 경로 |
| `pathTrailDash` | #FFFFFF | 경로 위 점선 |
| `flightTrail` | #9DB0FF | 하늘 구간 비행 자국 |
| `flightPostEmpty` | #141A2E | 아직 안 간 비행 구간 표시 |
| `bridgeRope` / `bridgePlank` | #A8988C / #D9B48F | 섬 사이 밧줄 다리 |
| `goalBarStart` / `goalBarEnd` | #5C76FF / #7C4DFF | 목표 막대 |
| `goalBarDoneStart` / `goalBarDoneEnd` | #2FA4D9 / #2F9E5B | 목표를 넘긴 막대 |
| `flameCore` / `flameMid` / `flameOuter` | #FFFBE6 / #FFD36A / #FF8A4C | 마스코트 불꽃 |
| `spark` | #FFD36A | 불꽃 튀는 점 |
| `burstGold` / `burstBlue` / `burstRed` / `burstGreen` | #FFC65C / #5C76FF / #FF7A68 / #5CC9A0 | 도착 축하 조각 |
| `glowInner` | #FFE07A | 도착 빛 가운데 |
| `shadow` | #141A2E | 바닥 그림자(투명도와 함께) |

`islandZones`는 떠 있는 섬 5개의 지형 색(`LearnRunDistanceIsland`)이다. 지형 10종 표와 섬 색은 같고, 하늘은 두 단계만 쓴다.

| 순서 | top / lip / soil / rock | sky / horizon |
| --- | --- | --- |
| 강변 | #BFE3AE / #8CC377 / #D9B48F / #A8988C | #9CCFF5 / #E1F1DA |
| 숲 | #A9D899 / #74B262 / #C9A07A / #97887D | #94CBEB / #DDEFD3 |
| 사막 | #F6E3B9 / #EACB91 / #E4BA84 / #CB9165 | #8FC4F0 / #F7DDAE |
| 협곡 | #F1D4BA / #E3AA86 / #D98860 / #B66141 | #9A88D8 / #F4C2A6 |
| 설원 | #F1F6FC / #DCE8F5 / #C4D6EB / #9BA9BF | #3B4A9A / #DCE8F5 |

랜드마크 아이콘 18개(`LandmarkIcons.kt`)는 `icon*` 토큰만 쓴다. 바닥 가운데가 (0,0)이고 1단위가 1dp다. 하늘 아이콘(정지궤도 위성·지구 한 바퀴·달)만 가운데가 (0,0)이다.

| 토큰 | 값 | 토큰 | 값 |
| --- | --- | --- | --- |
| `iconWhite` | #FFFFFF | `iconInk` | #3E4660 |
| `iconShade` | #000000 (투명도와 함께) | `iconRed` / `iconRedDark` | #FF7A68 / #E5483A |
| `iconBlue` / `iconBlueLip` | #3D5AFE / #2F33B8 | `iconGold` / `iconGoldDark` | #FFC65C / #E09A2B |
| `iconGreenLight` / `iconGreenDark` / `iconGreenHighlight` | #A9D899 / #74B262 / #C6E4B8 | `iconTealLight` / `iconTealDark` | #5CC9A0 / #2F9E7B |
| `iconStoneLight` / `iconStoneDark` / `iconStoneTop` | #E4E8EE / #C5CCDC / #F4F6FB | `iconWood` / `iconWoodDark` | #D9B48F / #A8988C |
| `iconRibbon` / `iconRibbonBlue` | #E8892B / #2FA4D9 | `iconPole` / `iconPoleLight` | #9BA9BF / #C4D6EB |
| `iconGlass` | #DCE8F5 | `iconWaterLight` / `iconWater` | #8CCBEE / #62B1E2 |
| `iconEiffelLight` / `iconEiffelDark` / `iconEiffelLine` | #CB9165 / #B66141 / #E3AA86 | `iconLake` | #6FC0F0 |
| `iconSnowLight` / `iconSnowDark` | #B5C8E2 / #8E9CB6 | `iconDeepSeaTop` / `iconDeepSeaBottom` / `iconSeabed` | #4F9DF2 / #1E2A78 / #141A4E |
| `iconContainerOrange` / `iconShipWindow` | #FF8A4C / #9DB0FF | `iconWallHill` / `iconWall` / `iconWallTop` | #9BBF8A / #C9B79C / #E4D6BE |
| `iconWallTower` / `iconWallDoor` / `iconWallWindow` | #B5A28A / #6E5F52 / #5E5146 | `iconSandLight` / `iconSand` | #F6E3B9 / #EACB91 |
| `iconCamel` / `iconCamelDark` | #D9A066 / #B97A45 | `iconBasaltLight` / `iconBasalt` / `iconBasaltDark` | #9A948E / #78726D / #5E5955 |
| `iconRail` / `iconTrainRoof` | #8A92A6 / #B8352A | `iconPenguin` / `iconPenguinWing` / `iconPenguinBeak` | #2B3350 / #1F2640 / #FFB24A |
| `iconEarthCrust` / `iconEarthMantle` | #D9B48F / #E8892B | `iconEarthOuterCore` / `iconEarthInnerCore` | #FFB24A / #FFE07A |
| `iconOcean` / `iconLand` | #6FC0F0 / #74B262 | `iconSolarPanel` / `iconSolarPanelLine` | #3D5AFE / #9DB0FF |
| `iconMoon` / `iconMoonDark` | #ECE8DC / #C9C2B0 | | |

## 타이포그래피

`LearnRunTheme.typography` 아래 이름이다. 줄 높이는 코드의 배수를 그대로 적었다.

글꼴은 Noto Sans KR 하나다(S15P31E104-620). 로그인 화면 로고 글자 "Learn Run"(`brand`)만 Fredoka를 쓴다. 굵기는 역할로 정한다.

- 제목(`display`~`headlineSmall`, `title`)과 라벨·버튼(`label`·`labelSmall`·`micro`)은 Bold(700)
- 본문(`body`·`bodySmall`·`caption`)은 Medium(500). Normal(400)은 작은 글자가 폰에서 너무 얇아 보여 한 단계 올렸다(2026-11-16)
- 숫자(`number*`, `countdown`)는 ExtraBold(800)

| 토큰 | 글꼴 | 굵기 | 크기(sp) | 줄 높이(sp) | 자간(em) |
| --- | --- | --- | --- | --- | --- |
| `brand` | Fredoka | Bold(700) | 46 | 46 | -0.02 |
| `countdown` | Noto Sans KR | ExtraBold(800) | 112 | 112 | -0.02 |
| `display` | Noto Sans KR | Bold(700) | 32 | 32 × 1.3 | -0.02 |
| `headlineLarge` | Noto Sans KR | Bold(700) | 27 | 27 × 1.3 | -0.02 |
| `headline` | Noto Sans KR | Bold(700) | 23 | 23 × 1.3 | -0.02 |
| `headlineSmall` | Noto Sans KR | Bold(700) | 19 | 19 × 1.3 | -0.02 |
| `title` | Noto Sans KR | Bold(700) | 16 | 16 × 1.35 | 기본값 |
| `body` | Noto Sans KR | Medium(500) | 15 | 15 × 1.45 | 기본값 |
| `label` | Noto Sans KR | Bold(700) | 14 | 14 × 1.3 | 기본값 |
| `bodySmall` | Noto Sans KR | Medium(500) | 13 | 13 × 1.45 | 기본값 |
| `labelSmall` | Noto Sans KR | Bold(700) | 12 | 12 × 1.3 | 기본값 |
| `caption` | Noto Sans KR | Medium(500) | 12 | 12 × 1.45 | 기본값 |
| `micro` | Noto Sans KR | Bold(700) | 11 | 11 × 1.3 | 기본값 |
| `numberHero` | Noto Sans KR | ExtraBold(800) | 64 | 64 | -0.05 |
| `numberBig` | Noto Sans KR | ExtraBold(800) | 48 | 48 | -0.05 |
| `numberLarge` | Noto Sans KR | ExtraBold(800) | 40 | 40 | -0.05 |
| `numberTitle` | Noto Sans KR | ExtraBold(800) | 30 | 30 | -0.04 |
| `numberCard` | Noto Sans KR | ExtraBold(800) | 24 | 24 | -0.04 |
| `numberMedium` | Noto Sans KR | ExtraBold(800) | 20 | 20 | -0.04 |
| `numberStat` | Noto Sans KR | ExtraBold(800) | 18 | 18 | -0.04 |
| `numberSmall` | Noto Sans KR | ExtraBold(800) | 14 | 14 | -0.04 |

- 크기는 역할 순서대로 한 단계씩 줄어든다. 화면에서 `copy(fontSize = …)`·`copy(fontWeight = …)`로 크기나 굵기를 바꾸지 않고, 맞는 역할의 토큰을 고른다. 시안이 14sp 본문 굵기 설명이면 `bodySmall`(13sp)로 맞춘다.
- 제목 줄 높이는 글자 크기의 1.3배다. Noto Sans KR은 한글이 위로 높아 줄 높이가 낮으면 윗부분이 잘린다.
- `number*`·`countdown`도 Noto Sans KR이라 숫자 줄에 섞인 한글(단계·분)이 숫자와 같은 굵기로 나온다. 한글만 다른 글꼴로 바꾸는 처리는 하지 않는다.
- Noto Sans KR 숫자 0~9는 폭이 모두 같다(굵기 400·500·700·800·900에서 확인, 숫자가 들어가는 커닝 없음). 그래서 시간·거리·페이스가 바뀌어도 폭이 흔들리지 않는다. 글꼴에 `tnum` 기능은 없지만 `number*`에 `fontFeatureSettings = "tnum"`은 남겨 둔다.
- `MaterialTheme.typography`도 같은 토큰을 쓴다. `display*`→`display`, `headlineLarge`·`headlineMedium`·`headlineSmall`→`headlineLarge`·`headline`·`headlineSmall`, `titleLarge`→`headlineSmall`, `titleMedium`→`title`, `titleSmall`·`labelLarge`→`label`, `bodyLarge`→`body`, `bodyMedium`→`bodySmall`, `bodySmall`→`caption`, `labelMedium`→`labelSmall`, `labelSmall`→`micro`다. `WhiteGlassTheme`도 같은 매핑을 쓴다.
- 테마를 읽을 수 없는 그리기 코드(`DrawScope`에서 `TextMeasurer`로 직접 재는 글자)는 `LearnRunFontFamily`를 쓴다.
- `brand`는 로그인 화면의 영문 서비스 이름 "Learn Run"에만 쓴다. 로고 글자처럼 둥근 Fredoka를 `skewX = -0.12`(약 7°)로 앞으로 기울이고, "Run"만 `primary.start`로 칠한다.
- 글자는 11sp 미만으로 줄이지 않는다.
- 줄바꿈은 어절(띄어쓰기) 단위다. 모든 토큰에 `WordBreak.Phrase`를 넣어 폰 너비에 따라 "달리/기"처럼 단어 가운데서 줄이 넘어가지 않게 한다(Android 13 이상, 그 아래는 기본 줄바꿈). 본문(`body`·`bodySmall`·`caption`)은 `LineBreak.Strategy.HighQuality`, 제목·라벨·숫자(`display`~`headlineSmall`, `title`, `label`·`labelSmall`·`micro`, `number*`)는 줄 길이를 고르게 나누는 `LineBreak.Heading`이다.
- 버튼(`LearnRunKeycapButton`)·알약(`LearnRunStatusPill`)·태그(`LearnRunTag`) 글자는 한 줄이다. 넘치면 줄을 바꾸지 않고 말줄임(`…`)한다. 화면에서는 이런 라벨이 들어갈 폭을 먼저 확보하고, 좁으면 옆 요소를 다음 줄로 내린다(`FlowRow`).
- 글꼴은 `android/core/designsystem/src/main/res/font/`의 `noto_sans_kr_variable.ttf`(가변, 굵기 100~900)와 로고용 `fredoka_variable.ttf`다. Noto Sans KR은 `NotoSansKrFamily`에 Normal·Medium·SemiBold·Bold·ExtraBold를 선언해 두었다. 새 굵기를 쓰려면 먼저 여기에 선언한다.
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
| `segmentInset` | 5 |

### 시스템 바와 화면 첫 줄 (S15P31E104-676)

- 앱은 edge-to-edge다. 상태 표시줄·내비게이션 바는 투명하고 각 화면 바탕(홈 하늘, 하위 화면 그라데이션, 시트)이 그 뒤까지 그려진다. 앱 `Scaffold`는 시스템 바 인셋을 넣지 않고(`contentWindowInsets = 0`), 각 화면이 바탕을 칠한 뒤 내용에만 `statusBars`·`navigationBars` 인셋을 건다.
- 화면 첫 줄은 상태 표시줄 바로 아래 `LearnRunTopBarDefaults.pageTopPadding`(= `md`, 12dp)에서 시작한다. 하위 화면의 뒤로 키·제목 줄, 탭 화면(기록·설정)의 큰 제목, 홈의 XP·연속 줄이 모두 이 값 하나를 쓴다. 상태 표시줄까지 더한 값은 `LearnRunTopBarDefaults.pageTopInsets`다. 예전 값은 하위 화면 `xxl + xl`(44dp), 탭 제목 `xxl + xl + sm` + 머리말 줄 높이, 홈 `max(상태 표시줄, 48dp) + xxs`였고, 여기에 앱 `Scaffold`가 상태 표시줄 높이를 한 번 더 더해 첫 줄이 아래로 밀려 있었다.
- 하단 시트(`LearnRunSheet`)는 화면 양옆과 아래 끝까지 붙이고 시트 바탕이 내비게이션 바 뒤까지 이어진다. 시트 안 내용만 내비게이션 바 높이만큼 올린다. 어둠막은 두 시스템 바까지 덮는다.
- 상태 표시줄 아이콘은 밝은 바탕용 어두운 아이콘이 기본이다. 어두운 바탕이 상태 표시줄 뒤에 오는 화면(홈 우주 지형 하늘)은 `StatusBarIcons(lightIcons = true)`로 흰 아이콘을 쓴다.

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
| `swatch` | RoundedCornerShape(7.dp) |
| `badge` | RoundedCornerShape(10.dp) |
| `pill` | RoundedCornerShape(percent = 50) |
| `circle` | CircleShape |
| `choice` | RoundedCornerShape(22.dp) |
| `field` | RoundedCornerShape(20.dp) |
| `squareKey` | RoundedCornerShape(20.dp) |
| `iconTile` | RoundedCornerShape(16.dp) |
| `checkbox` | RoundedCornerShape(10.dp) |
| `iconKey` | RoundedCornerShape(percent = 34), 크기에 비례 |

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
| `playIcon` | 30 |
| `holdRingStroke` | 4 |
| `runMap` | 300 |
| `gaugeHeight` | 16 |
| `gaugeMarkerWidth` | 8 |
| `gaugeMarkerHeight` | 30 |
| `gaugeMarkerBorder` | 2 |
| `icon` | 20 |
| `controlIcon` | 22 |
| `iconSmall` | 14 |
| `segmentOption` | 46 |
| `swatch` | 22 |
| `statusDot` | 8 |
| `stepDot` | 10 |
| `stepDotActive` | 28 |
| `countdownRing` | 196 |
| `mapPreview` | 240 |
| `switchWidth` | 54 |
| `switchHeight` | 34 |
| `switchThumb` | 28 |
| `navItemHeight` | 52 |
| `navItemWidth` | 80 |
| `navIslandPadding` | 7 |
| `sheetHandleWidth` | 44 |
| `sheetHandleHeight` | 5 |
| `progressBar` | 8 |
| `radio` | 26 |
| `checkbox` | 30 |
| `field` | 58 |
| `iconTile` | 46 |
| `choiceTile` | 60 |
| `squareKey` | 60 |
| `selectionBorder` | 2 |
| `fieldBorder` | 1.5 |
| `tagBorder` | 1 |
| `focusRing` | 6 |
| `iconKey` | 32 |
| `settingsRow` | 58 |
| `avatar` | 64 |
| `avatarSmall` | 44 |
| `avatarLarge` | 84 |
| `avatarBadge` | 32 |
| `settingsHeader` | 176 |
| `settingsObject` | 160 |
| `settingsObjectLarge` | 168 |
| `settingsObjectSmall` | 132 |
| `runProgressBar` | 12 |
| `voiceBadge` | 26 |
| `noticeIcon` | 30 |
| `noticeTile` | 38 |
| `stepBadge` | 30 |
| `routeMapHeight` | 200 |
| `routeLine` | 4 |
| `routeMarker` | 12 |
| `chartHeight` | 200 |
| `chartCompactHeight` | 120 |
| `chartStroke` | 2 |
| `chartMarker` | 8 |
| `recordScene` | 230 |
| `recordHero` | 300 |
| `recordBlock` | 56 |
| `wheelRow` | 44 |

하단 메뉴 아일랜드는 항목(`navItemWidth`×`navItemHeight`) 둘레에 `navIslandPadding`만큼 여백을 둬 66dp 높이가 된다. 폭은 화면을 채우지 않고 항목 수만큼만 차지해 가운데에 놓인다(탭 세 개면 262dp). 아일랜드는 화면 위에 떠 있다. 탭 첫 화면(홈·기록·설정)은 바탕을 화면 끝까지 칠하고, 아일랜드가 가리는 높이 `LocalNavIslandInset`(아래 여백·내비게이션 바 포함)만큼만 피한다. 스크롤 화면은 스크롤 안쪽 끝(`contentPadding.bottom`이나 마지막 여백)에 이 값을 더하고, 스크롤 바깥 틀에는 넣지 않는다. 홈은 섬 띠와 아래 안내만 이 값만큼 올린다. 시트가 덮어 아일랜드가 내려가도 값은 그대로라 화면이 다시 배치되지 않는다. 탭 첫 화면이 아닌 화면은 아일랜드 위에서 끝난다. `roundButton`의 보이는 크기는 44dp지만 터치 영역은 `touchTarget` 이상으로 확보한다. 순서 목록의 번호 칸은 `stepBadge` 크기에 `shapes.badge`를 쓴다.

경로 지도(`RouteCanvas`·카카오맵)는 블록 높이 `routeMapHeight`, 경로 선 두께 `routeLine`, 출발·도착 점 지름 `routeMarker`를 쓴다. 색은 새로 만들지 않고 경로 선 `gpsGood`, 끊긴 구간 `gpsLost`(점선), 출발 `success`, 도착 `primaryLip`, 바탕 `surfaceSunken`을 쓴다.

공용 차트는 기본 높이 `chartHeight`, 선·0 막대 두께 `chartStroke`, 점 지름 `chartMarker`를 쓴다. 축은 `chartStroke`의 절반 두께이며, 축 여백은 `spacing.lg`, 막대 사이 간격은 `spacing.sm`이다. 축 글자는 `typography.caption`·`colors.textSecondary`, 바탕은 `colors.surface`, 축 선은 `colors.textSecondary`를 쓴다. 계열 색은 기존 `primaryText`·`accentText`·`successText`·`cautionText`·`textSecondary`(`ChartColor.NEUTRAL`, 추세선처럼 측정값이 아닌 보조선)를 재사용한다. 점 모양(원·사각형·마름모)과 각 점의 설명으로 출처를 구분한다.

009 AI 피드백은 018 세 칸 리포트 기준(칸 이름 3개 + 칸당 90자 본문 3개)을 현재 화면 폭·글꼴 배율로 미리 측정한 높이를 대기·완료 상태에 똑같이 쓴다(018 research R3, 이전에는 010 최대 2문장·각 60자 기준, 2026-11-17 '도움이 됐어요' 버튼 삭제). 세 칸은 공용 `LearnRunAiReportPanel`·`LearnRunAiReportSections`로 그린다(S15P31E104-540): 패널은 `selectedSurface` 바탕·`shapes.inset`·안쪽 `spacing.md`이고 머리에 흰 아이콘 타일(`stepBadge`, lip `focusLip`, 아이콘 `accentText`)·"코치 한마디"(`typography.label`·`accentText`)와 그 아래 줄 "AI가 기록을 읽고 썼어요"(`typography.micro`·`accentText`)를 둔다. 안내를 제목 옆에 두면 좁은 폭·큰 글씨에서 제목 폭을 먼저 차지해 아래 줄로 내렸다. 칸은 `surface` 흰 조각(`shapes.badge`, 안쪽 `spacing.md`, 조각 사이 `spacing.xxs`)이고 조각마다 칸 이름 `LearnRunStatusPill` small(잘한 점 GREEN, 아쉬운 점 AMBER, 다음엔 BLUE) 아래 본문 `typography.body`·`textStrong`을 둔다. "다음엔" 본문만 `typography.title`·`textPrimary`로 굵게 쓴다. 대기 표시도 같은 흰 조각 안에 둔다. 010 문장형 결과는 칸 이름 없이 문장마다 흰 조각 하나로 그린다. 011 기록 상세 AI 피드백도 같은 칸을 머리 없는 패널로 그리고, 첫 측정 배치 요약 칸 이름은 GRAY다. 고정 dp 값을 임의로 추가하지 않는다. `typography.body`, `spacing.sm`, `spacing.cardPadding`, 기존 `LearnRunCard`를 쓰고 문구가 유난히 많이 줄바꿈되면 카드 안에서 스크롤한다. 이 높이는 상태 전환 동안 고정되며 화면 폭·접근성 글꼴 설정이 바뀌면 다시 측정한다(S15P31E104-277, S15P31E104-449).

009 지표 그래프(`SyncedMetricCharts`)는 같은 차트를 지표별로 위아래로 쌓고, 차트 사이 간격 `spacing.md`, 제목과 차트 사이 `spacing.xs`를 쓴다. 제목은 `typography.label`·`textPrimary`, 커서 시각의 값은 `typography.label`·`textStrong`, 커서 시각 안내는 `typography.caption`·`textSecondary`다. 세로 커서는 `textPrimary` 색에 `chartStroke` 두께다. 값이 없는 지표는 차트 대신 `surface` 바탕에 `spacing.lg` 안쪽 여백으로 "없음"을 쓴다.

배경 띠(`ChartBandColor`)는 새 색을 만들지 않고 아래 토큰을 반투명으로 칠해 띠가 겹쳐도 아래 띠가 보이게 한다. 투명도는 0.6이다.

| 띠 | 토큰 | 쓰는 곳(009) |
| --- | --- | --- |
| `NEUTRAL` | `surfaceSunken` | 처음 1km |
| `MUTED` | `cardLip` | 일시정지·멈춘 구간 |
| `TARGET` | `paceInRange.background` | 목표 페이스 범위(y 범위 띠) |
| `CAUTION` | `warningBackground` | 맞바람 안내 구간 |
| `FATIGUE` | `paceFast.background` | 피로 시작 이후 |

`avatar`는 설정 프로필 카드·프로필 화면의 이니셜 아바타다. 프로필 사진이 있으면(019) 같은 원 키캡 안을 사진으로 가운데 맞춰 채우고(Crop) 첫 글자는 그리지 않는다. 사진은 본인 화면(설정 프로필 카드·프로필)에만 보인다. `avatarSmall`은 친구 목록·요청 행처럼 목록 행 앞에 두는 작은 이니셜 아바타다. `avatarLarge`는 프로필 화면 머리의 큰 아바타(`LearnRunAvatar(large = true)`, 첫 글자 `typography.numberLarge`)이고, 그 오른쪽 아래에 사진을 바꿀 수 있다는 카메라 배지(`LearnRunAvatarCameraBadge`)를 `avatarBadge` 크기 흰(`surface`) 원 키캡으로 겹친다. 배지는 lip `keyLip`·`elevation.option`, 가운데 카메라 아이콘은 `iconSmall`·`primaryText`이고 장식이라 읽어 주지 않는다. 설정 하위 화면 머리 소품은 권한 소품까지 모두 높이 `settingsHeader` 칸 가운데에 `settingsObject` 크기로 세우고, 탈퇴 시트의 휴지통은 `settingsObjectLarge`로 그리고 그 칸 높이는 `settingsObjectSmall`에 `spacing.xxs`를 더한다.

설정 행(`LearnRunSettingsRow`)을 누르는 동안에는 물결 대신 행 뒤에 `shapes.iconTile` 둥근 면을 깔고 위 구분선을 숨긴다. 면은 글자 들여쓰기보다 `spacing.lg - spacing.xxs`만큼 양옆으로 넓혀 카드 안쪽 끝 가까이까지 닿게 한다. 색은 보통 행 `surfaceTint`, 로그아웃·기록 초기화처럼 조심해서 누를 행(`pressedTone = CAUTION`) `cautionSurface`이고, 애니메이션·축소 없이 바로 바뀌며 손을 올려 두기만 해서는 바뀌지 않는다. 꺾쇠는 `showChevron`으로 끌 수 있다.

작은 알약(`LearnRunPill`)의 흰 면 톤 `SURFACE`·`SURFACE_CAUTION`은 `surface` 바탕에 `tagBorder` 두께 테두리(`cardLip`, 주의는 `cautionLip`)를 두르고 글자는 `typography.bodySmall`·`textStrong`, 위아래 여백 `spacing.xs`다. 기록 초기화 시트에서 지울 항목을 늘어놓을 때 쓴다.

토스트(`LearnRunToastHost`)는 화면 아래 가운데에 `inverseSurface` 둥근 면(`shapes.iconTile`, 안쪽 `spacing.lg`×`spacing.md`, 화면 양옆 여백 `spacing.lg`, 그림자 `elevation.option`)으로 `typography.label`·`onAccent` 글자를 가운데 맞춰 띄운다. `motion.short`로 나타나 `toastMillis` 뒤 `motion.exit`로 사라지고, 떠 있는 중에 새 문구를 띄우면 시간을 다시 잰다. 접근성 서비스에는 polite 라이브 영역으로 알린다.

휠 피커(`LearnRunWheelPicker`)는 한 줄 높이 `wheelRow`에 보이는 줄 5개(가운데가 선택 줄)라 열 높이가 `wheelRow`의 다섯 배다. 선택 줄은 `surfaceSunken` 바탕·`shapes.inset`으로 열 뒤에 깔고, 위아래 두 줄은 `surface`에서 투명으로 가는 세로 그라데이션으로 흐리게 덮는다. 선택 줄 글자는 `typography.title`·`textPrimary`, 나머지 줄은 `typography.body`·`textSecondary`다. 열 사이 간격은 `spacing.sm`, 단위 글자는 `typography.label`·`textSecondary`로 열 오른쪽에 둔다. 손을 떼면 가장 가까운 줄에 맞춰 멈춘다(snap). 접근성 서비스에는 지금 값과 늘리기·줄이기 동작을 준다.

입력 칸 글자 수 표시: 최대 글자 수가 있는 칸(닉네임 등)은 칸 안 오른쪽 `suffix` 자리에 `지금 / 최대`(예: `2 / 12`)를 `typography.label`·`textSecondary`로 쓴다. 최대에 닿으면 숫자만 `cautionText`로 바꾸고 문구는 따로 띄우지 않는다. 단위 `suffix`가 있는 칸은 글자 수를 표시하지 않는다. 글자 수는 코드 포인트 기준이라 한글 한 글자는 1로 센다.

`recordScene`은 기록 탭 누적 거리 카드의 그림 칸 높이, `recordHero`는 기록 상세 위쪽 섬 칸 높이, `recordBlock`은 기록 탭 이번 주 카드의 달린 날 블록 크기다.

`playIcon`은 재생 키 안 아이콘, `holdRingStroke`는 길게 눌러 종료 키 둘레의 진행 링 두께다. `runMap`은 달리는 중 화면 위쪽 지도 높이다. 지도 아래 `RunMapDefaults.PadBottom` 높이는 투명에서 `screen`으로 가는 세로 그라데이션으로 덮고, 첫 카드를 `spacing.xl`만큼 이 띠에 걸친다. `gaugeHeight`·`gaugeMarker*`는 페이스 게이지 막대와 지금 위치 표시(흰 테두리 두께 포함)다.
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

## 공개 랜딩(S15P31E104-686)

`https://learn-run.run/`의 정적 랜딩(`infra/nginx/static/landing/index.html`)은 빌드 없이 HTML·CSS·JS 한 파일로 만든다. 앱 안에 들어간 것처럼 보이게 위 토큰을 같은 이름(kebab-case)의 CSS 변수로 옮겨 쓰고, 홈·기록·러닝 세 화면을 하단 메뉴 아일랜드로 바꾼다(앱의 설정 탭 자리에 러닝 체험을 둔다). 글꼴은 Google Fonts의 Noto Sans KR(500·700·800)과 로고 글자용 Fredoka(700)이고, 마스코트·로고는 designsystem `drawable-nodpi` 파일을 복사해 쓴다.

랜딩에만 있는 값은 아래뿐이다. 앱 화면에는 쓰지 않는다.

| 값 | 쓰는 곳 |
| --- | --- |
| 데스크톱(900px 이상) 휴대폰 틀: 화면 390×844 비율, 테두리 11px `inverseSurface`, 바깥 반경 56px·화면 반경 45px | 가운데 휴대폰 틀. 모바일에서는 틀과 가짜 상태 표시줄 없이 화면 전체가 앱 화면이다 |
| 데스크톱 왼쪽 큰 문구 40px·ExtraBold, 강조는 `primary` 그라데이션 글자 | 휴대폰 옆 소개 |
| 하단 메뉴 뒤 `screen` 색 세로 페이드(높이 130px) | 메뉴 아래로 지나가는 글자가 겹쳐 보이지 않게 |

## 그림자·키캡

`LearnRunTheme.elevation`의 `Keycap` 값이다. 그림자 색은 알파를 포함한 코드 표기 `0xAARRGGBB`다.

| 토큰 | lip(dp) | pressedLip(dp) | shadowColor | shadowBlur(dp) | shadowOffsetY(dp) |
| --- | --- | --- | --- | --- | --- |
| `card` | 5 | 5 | 0x21243060 | 34 | 18 |
| `key` | 4 | 1 | 0x1A243060 | 22 | 10 |
| `primary` | 5 | 2 | 0x523D5AFE | 26 | 16 |
| `option` | 3 | 1 | 0x1A243060 | 12 | 6 |
| `optionPrimary` | 3 | 1 | 0x473D5AFE | 12 | 6 |
| `tag` | 3 | 3 | 0x1F243060 | 16 | 8 |
| `switchTrack` | 2 | 2 | 0x00000000 | 0 | 0 |
| `switchThumb` | 3 | 3 | 0x1F141A2E | 8 | 4 |
| `navIsland` | 5 | 5 | 0x33141E3C | 34 | 18 |
| `sheet` | 6 | 6 | 0x38141E3C | 40 | -18 |
| `mark` | 2 | 2 | 0x00000000 | 0 | 0 |
| `choice` | 5 | 2 | 0x17243060 | 22 | 12 |
| `choiceSelected` | 2 | 2 | 0x2E3D5AFE | 14 | 6 |
| `fieldFocus` | 4 | 4 | 0x00000000 | 0 | 0 |
| `iconKey` | 3 | 3 | 0x00000000 | 0 | 0 |

스위치 홈(`switchTrack`)의 lip은 홈 안쪽에 그린다. 켜짐은 아래쪽에 `primaryLip`, 꺼짐은 위쪽에 `line`을 깔아 오목하게 보이게 한다. 손잡이는 `switchThumb`와 `thumbLip`을 쓴다. 하단 메뉴 아일랜드는 `navIsland`와 `glassLip`을 쓰고, 화면 아래에 붙는 시트(`sheet`)는 lip(`keyLip`)과 그림자를 위로 올린다. 설정 그룹 머리의 색 아이콘 키(`iconKey`)는 퍼지는 그림자 없이 lip만 둔다. 주요 색 키는 `primary`·`primaryLip`을 쓰고, 회색·주황·하늘·초록·보라 키의 면과 lip은 설정 소품과 같은 그림 색이라 `SettingsKey.kt` 안에 둔다.

면 아래에 같은 모양의 lip 색을 깔고 그 아래에 퍼지는 그림자를 둔다. 카드에는 `colors.cardLip`, 보조 키에는 `colors.keyLip`, 주요·위험·삭제 확인 키에는 `colors.primaryLip`·`colors.dangerLip`·`colors.destructiveLip`을 쓴다. 비활성 키는 `colors.keyDisabled` 면에 `colors.keyDisabledLip`을 깐다. 세그먼트에서 고른 칸은 `option`(흰 키)·`optionPrimary`(주요 키)를, 상태 태그는 `tag`와 톤별 lip(`successLip`·`warningLip`·`keyLip`)을 쓴다. 누르면 lip을 `pressedLip`으로 줄이고 면을 그 차이만큼 내린다. 카드의 lip은 누르기 전후가 같다.

## 아이콘

- lucide만 쓰고 이모지는 쓰지 않는다.
- 선 두께는 2를 기준으로 한다. 기본 크기는 `sizes.icon`(20dp), 러닝 조작 아이콘은 `sizes.controlIcon`(22dp)이다.
- 선 두께처럼 아직 코드 토큰이 없는 값은 공용 컴포넌트를 만들 때 토큰으로 추가한다. 화면에 숫자를 직접 넣지 않는다.

## 모션

`LearnRunTheme.motion`을 쓴다. 길이·이징은 `MotionToken`으로 묶여 있고 `motion.medium.tween<Float>()`처럼 애니메이션 spec으로 넘긴다. 이징은 CSS `cubic-bezier` 값이다.

| 토큰 | 길이(ms) | 이징 | 쓰는 곳 |
| --- | --- | --- | --- |
| `enter` | 350 | (0.05, 0.7, 0.1, 1) | 화면 진입, 시트 올라옴 |
| `exit` | 200 | (0.3, 0, 0.8, 0.15) | 시트 내려감, 사라지는 요소 |
| `short` | 150 | (0.2, 0, 0, 1) | 색·글자색 바뀜, 선택 표시 |
| `medium` | 250 | (0.2, 0, 0, 1) | 스위치 손잡이, 세그먼트 칸 이동, 진행 막대 채움 |
| `press` | 100 | (0.2, 0, 0, 1) | 키캡 눌림(lip, 축소) |
| `scrollToTop` | 450 | (0.2, 0, 0, 1) | 지금 탭을 다시 눌러 목록을 맨 위로 올림 |

| 토큰 | 값 | 쓰는 곳 |
| --- | --- | --- |
| `pressScale` | 0.97 | 키캡을 누를 때 축소 배율 |
| `enterOffset` | 24dp | 화면 진입 때 아래에서 올라오는 거리 |
| `staggerMillis` | 60ms | 진입 요소를 순서대로 띄울 때 하나당 지연 |
| `floatAmplitude` | 4dp | 섬이 위아래로 떠 있는 폭 |
| `floatPeriodMillis` | 3600ms | 섬이 한 번 오르내리는 시간 |
| `pulsePeriodMillis` | 1600ms | 현재 노드 링이 한 번 퍼지는 시간 |
| `pulseSpread` | 10dp | 맥동 링이 퍼지는 거리 |
| `pulseWidth` | 3dp | 맥동 링 선 두께 |
| `stageSwipeDistance` | 150dp | 홈 섬을 끌어 한 스테이지 넘기는 거리 |
| `stageFlingMillis` | 160ms | 손을 뗄 때 속도로 더 나아갈 거리를 내다보는 시간 |
| `stageFlingMax` | 3 | 한 번 튕겨 넘어갈 수 있는 최대 스테이지 수 |
| `stageEdgeResistance` | 0.3 | 스테이지 1 앞·마지막 스테이지 뒤로 끌 때 따라오는 비율 |
| `stageSnapDamping` / `stageSnapStiffness` | 0.82 / 300 | 스테이지에 맞춰 멈추는 스프링(감쇠비·강성) |
| `stageEdgeDamping` | 1 | 스테이지 1·마지막 스테이지에 멈출 때 감쇠비(넘치지 않음) |
| `labelEnterOffset` / `labelEnterScale` | 8dp / 0.9 | 섬 이름표·깃발·추천 알약이 떠오를 때 올라오는 거리와 시작 배율 |
| `mascotFps` | 24 | 홈 섬 위 마스코트 스프라이트를 넘기는 속도(초당 프레임) |
| `toastMillis` | 2400ms | 토스트가 떠 있다가 저절로 사라지기까지의 시간 |

- 화면 진입은 0.35초(`enter`) 동안 `enterOffset`만큼 아래에서 위로 올라오며 페이드한다. `Modifier.enterUp()`, 여러 요소는 `StaggeredColumn`을 쓴다. 지연 목록이나 여러 조각을 한 순서로 묶어 올리는 스크롤 칸(기록 탭 제목·카드)과 홈(XP·연속 줄·요약 카드·오프라인 배너·섬 장면·아래 안내 카드, 잠긴 홈은 제목·측정 안내)은 화면에서 `rememberStaggeredEntrance()`로 시계 하나를 만들고 항목마다 `Modifier.staggeredEnter(entrance, 순서)`를 붙인다. 화면을 열 때 한 번만 재생하고, 스크롤로 다시 보인 항목이나 하위 화면에서 돌아온 화면은 끝난 모습으로 보인다. 하단 탭으로 탭 첫 화면을 다시 열거나 앱 시작 덮개가 걷히면 `LocalTabEntranceKey`가 바뀌어 처음부터 다시 재생한다(홈은 탭을 오가도 같은 화면 기록이 남기 때문). 탭 맨 위 제목(기록·설정 제목, 홈 XP·연속 줄)도 첫 순서로 올라오고, 설정 탭은 제목을 `enterUp()`으로 올린 뒤 그룹을 `staggerMillis`만큼 늦춰 `StaggeredColumn`으로 잇는다. 하단 탭끼리 바꿀 때 NavHost 전환은 바로 바뀌므로 화면 안 등장만 재생된다. 투명도는 칸 밖 그림자·키캡 lip이 잘리지 않게 그리는 동작마다 곱한다(`CompositingStrategy.ModulateAlpha`). 홈 섬 장면처럼 겹친 그림이 서로 비치면 안 되는 요소만 한 장으로 흐린다.
- 키캡은 lip 변화와 면 이동으로 눌림을 표현하고, 주요·보조 버튼(`LearnRunKeycapButton`)은 `pressScale`(0.97배) 축소를 함께 쓴다.
- 섬처럼 떠 있는 그림은 `Modifier.floating()`, 현재 스테이지 노드는 `Modifier.pulseRing()`, 진행 값은 `animatedProgress()`를 쓴다(`component/Motion.kt`).
- 로그인 첫 화면의 러너 무리(`RunnerCrowd`)는 그림 안 움직임이라 위 토큰 대신 컴포넌트 안 상수와 그림 파일(`runner_crowd.webp`, 640×320·24fps·13초 애니메이션 WebP. 원본 띠에서 휴대폰에 보이는 가운데 절반만 남겼다)을 쓴다. 그림 높이를 내용 위 남는 높이의 46%에 맞추고 가운데를 보여 주므로 양옆은 잘리고, 그림보다 넓은 화면에서는 너비에 맞춰 키운다. 화면에 보이지 않는 동안은 재생을 멈춘다. 홀수 번째 재생은 왼쪽에서 오른쪽으로, 짝수 번째는 좌우를 뒤집어 오른쪽에서 왼쪽으로 달린다. 미리보기와 시스템 애니메이션을 끈 기기에서는 정지 그림(`runner_crowd_still.webp`)을 보여 준다.
- 홈 섬은 왼쪽·아래로 끌면 다음 스테이지, 오른쪽·위로 끌면 지난 스테이지로 옮겨 간다. 처음 움직인 축 하나만 따르고, `stageSwipeDistance`마다 한 스테이지를 넘긴다. 손을 떼면 `stageSnapDamping`·`stageSnapStiffness` 스프링으로 가까운 스테이지에 멈추고(스테이지 1·마지막 스테이지는 `stageEdgeDamping`으로 넘치지 않게), 스테이지를 넘을 때마다 짧은 진동을 준다. 멈추거나 시트를 닫으면 이름표·깃발·추천 알약이 지금 섬, 오른쪽 위 섬, 왼쪽 아래 섬 순서로 `staggerMillis`씩 늦게 `enter` 동안 떠오른다.
- 홈 아래 안내 카드를 접으면 카드가 `exit` 동안 `enterOffset`만큼 내려가며 흐려지고 칸이 줄어든다. 펼치면 `enter` 동안 칸이 늘며 올라온다. 섬은 누른 순간 도착 배치를 정하고 `enter` 동안 이전 자리에서 옮겨 가며 커지거나(접기) 작아진다(펴기). 옮기는 동안 이름표·깃발·추천 알약은 빼고, 다 옮기면 다시 떠오른다(`StageIslands`의 `morphKey`).
- 시트는 어둠막이 페이드하고 시트가 아래에서 올라온다(`LearnRunSheet`의 `visible`). 스위치·세그먼트·선택 카드·단계 진행 막대는 컴포넌트 안에서 전환 애니메이션을 한다.
- 모션 값은 화면별로 하드코딩하지 않고 위 토큰을 쓴다. 없는 값은 이 표와 `LearnRunMotion.kt`에 먼저 추가한다.
- 과한 애니메이션은 쓰지 않는다. 달리는 중 숫자와 상태를 읽는 데 방해가 되지 않게 한다.
- 시스템 '애니메이션 삭제' 설정은 Compose 기본 동작을 따른다(길이가 0이 되어 바로 끝 상태로 간다).

### 판정 그래프 (S15P31E104-434)

결과 화면·기록 상세의 "페이스 흐름" 카드(`PaceFlowChart`, 2026-11-16 변경)는 `LearnRunCard` 안에 제목 줄(`LearnRunInfoCardTitle`), 한 줄 요약(`typography.body`·`textPrimary`), 선 차트(`sizes.chartHeight`)를 `spacing.sm` 간격으로 쌓는다. 3분 평균 페이스는 `ChartColor.PRIMARY`, 5분 평균 페이스는 `ChartColor.SECONDARY` 곡선이다. 목표 페이스 범위는 `ChartBandColor.TARGET` 가로 띠, 유지 기준은 `paceSlow.line`, 후반 페이스 기준은 `cautionText` 가로 점선(두께 `sizes.chartStroke`, 점선 길이 `spacing.sm`, 간격 `spacing.xs`)이다. 세로축은 페이스라 작은 값이 위다. 범례와 판정 제외 구간 띠는 카드에 그리지 않고, 범례(`PaceFlowLegend`)는 i 버튼 설명 창 맨 위에 둔다. 선 범례는 `sizes.icon` 폭에 `sizes.chartStroke` 두께 막대(기준선은 같은 두께의 짧은 막대 세 개), 띠 범례는 `ChartBandLegendItem`을 쓴다.

카드 제목 오른쪽 i 버튼(`LearnRunInfoButton`)은 `LearnRunSmallRoundIconButton`(`ic_lucide_info`, `surfaceTint`, lip 없음)이고, 누르면 `LearnRunInfoSheet`(`LearnRunModalSheet`)가 올라와 제목(`typography.headline`), 선택 머리(범례 등), 항목(`typography.body`·`textStrong`, 앞 점은 `textSecondary`) 사이를 `spacing.md`로 쌓고 맨 아래에 `spacing.xl` 띄워 보조 키캡 "닫기"를 둔다.

(2026-11-17 변경, S15P31E104-661) 결과 화면·기록 상세의 카드 제목(`LearnRunInfoCardTitle`, 기록 카드 제목, 짧은 러닝 저장 질문 제목)은 `typography.headlineSmall`·`textPrimary`다(이전 `typography.title`). AI 패널(`LearnRunAiReportPanel`) 머리 제목은 "AI 코치 한마디"이고 아래 안내 줄(`typography.micro`)은 두지 않는다. 대기 카드도 제목 아래 줄 없이 완료 카드와 같은 크기로 그리고, 대기 문구 "코치 한마디를 쓰고 있어요"는 흰 본문 칸 안 왼쪽 가운데에 `typography.bodySmall`·`textSecondary`로 둔다. 위 009 AI 피드백 문단의 "코치 한마디"·안내 줄 설명은 이 변경 전 기준이다. 체감 강도 키는 고른 뒤에도 다섯 개를 그대로 두고, 고른 키는 눌린 주요 색 키(`primary` 바탕·`onAccent` 글자), 나머지 키는 lip 없는 흐린 평면(`surfaceSunken` 바탕·`textSecondary` 글자)으로 그리며 모두 누를 수 없다.

결과 화면·기록 상세의 피로도 카드는 워치를 찬 러닝이면 심박수(`ChartColor.CAUTION`)와 케이던스(`ChartColor.PRIMARY`) 선 차트를 `sizes.chartCompactHeight` 높이로 위아래에 둔다. 차트 위 머리 줄은 이름(`typography.label`·`textPrimary`)과 평균·최고 값(`typography.caption`·`textSecondary`)이다.

### 그래프 측정 공백·정지 표현 (S15P31E104-386)

정상 지표 선은 측정점 사이 범위를 넘지 않는 곡선으로 그린다. 측정 공백은 `ChartBandColor.CAUTION` 배경과 `colors.textSecondary` 점선을 쓰며, 점선 길이는 `spacing.sm`, 간격은 `spacing.xs`, 두께는 `sizes.chartStroke`다. 일시정지는 `ChartBandColor.MUTED` 배경과 기존 pause 아이콘을 쓰고 선은 연결하지 않는다. 구간 안내는 `typography.caption`, 아이콘은 `sizes.iconSmall`, 행 간격은 `spacing.xs`를 쓴다. 각 지표 아래에 구간 시각·지속 시간과 원인을 표시하고, 선택한 구간의 사유는 숫자 행 아래에 같은 본문 스타일로 표시한다. 점선은 실제 측정값이 아니며 한쪽 끝 측정값이 없거나 사이에 정지가 있으면 연결하지 않는다.

### 실제 기록 곡선 표시 (S15P31E104-390)

표시선은 ±15초 이웃 지표를 sigma 5초 Gaussian 시간 가중 평균으로 보정한다. 시간 표본 간격으로 가중해 불규칙한 표본 밀도의 영향을 줄이고, 공백·정지 경계에서 구간을 나눈다. 표본 시각과 점 수 상한은 유지하고 커서는 보정 전 지표를 읽는다. 안내 문구는 기존 typography.caption·colors.textSecondary·spacing 토큰을 사용한다.

### 페이스 축 확대

페이스·GAP만 시간 가중 5~95 백분위와 최소 30초/km 폭·15% 여백으로 주요 범위를 정한다. 전체 범위가 주요 폭의 2배 이상 밖으로 벗어날 때 기본 확대한다. LearnRunToggle로 전체 범위를 전환하고 typography.caption·colors.textSecondary로 범위 밖 값이 있음을 안내한다. 원본 수치와 시간축은 유지한다.

### 짧은 측정 공백과 카드 범례

측정 공백 연결선은 colors.cautionText·sizes.chartGapStroke(3dp)를 쓰고 surface 바탕선으로 배경과 분리한다. Butt cap으로 대시 간격이 메워지지 않게 하며 최대 spacing.xs, 짧은 구간은 길이/5로 줄여 3개 대시와 2개 공백이 보이게 한다. 데이터의 x 범위와 양 끝 값은 유지한다. 카드 안에는 실제 표시되는 띠 범례만 두고 목표 페이스는 가로 띠, 처음 1km는 세로 띠라고 설명한다. 측정 끊김은 점선 안내를 함께 표시하고 정지는 연결하지 않는다.

사용자 요청에 따라 009 지표 카드에서는 FIRST_KM·TARGET_RANGE 배경과 해당 범례를 숨긴다. 계산 데이터와 다른 화면의 공용 색상은 유지한다. 측정 끊김·일시정지·피로·맞바람 등 실제 상태 띠만 카드 내 범례와 함께 표시한다.

### 페이스 축 방향

페이스·GAP은 작은 초/km 값이 위에 오도록 y축 표시 방향만 반전한다. 기존 범위·여백·시간축·색·곡선·점선·공백·커서 수치는 유지한다. 확대/전체 범위 모두 같은 방향이고 케이던스·고도·심박·기타 차트는 기본 방향을 유지한다.

### 지표 시간 이동·선택형 안내 (S15P31E104-397)

사용자가 확인한 HTML에 맞춰 현재 시간 구간(typography.caption·textPrimary)과 5분·LearnRunSwitch·10분을 한 줄로 배치한다. 전체 범위 토글·상시 범례·구간 목록·도움말 줄은 제거한다. spacing.sm으로 구분하며 선택한 시간 단위만 primaryText로 강조한다. 모든 지표는 10분 기본 창을 공유하고 좌우 이동 중에도 전체 기록에서 계산한 y축을 유지한다. 보이는 구간의 표시점은 원본에서 다시 고르고 기존 Gaussian·단조 곡선을 유지한다.

탭 또는 길게 누른 뒤 이동으로 값을 탐색한다. 측정 공백·일시정지를 선택하면 해당 차트 위에만 LearnRunCard로 시각·지속 시간·원인과 닫기 키를 겹쳐 표시한다. 차트·아래 카드 위치는 바뀌지 않는다. 선택 안내는 차트 폭의 82%를 사용하고 중복된 사유를 반복하지 않는다. 타이포·색·아이콘·간격은 기존 caption·textSecondary·cautionText·iconSmall·spacing.xs를 재사용한다. 측정값 없음은 표시용 `—`이며 0으로 채우지 않는다. 맨 앞·뒤 공백은 연결할 양 끝값이 없으면 점선을 그리지 않는다.

### 선택 안내 카드 정돈 (S15P31E104-399)

지표 선택 안내는 surface 흰 면·shapes.inset(18dp)·cardLip·elevation.option을 쓰는 작은 카드로 표시한다. 최대 폭은 sizes.chartNoticeWidth(240dp), 바깥 안전 여백은 spacing.md, 안쪽 간격은 spacing.md다. 상태 아이콘은 iconSmall에 spacing.xs를 두른 swatch 타일이며 측정 끊김은 warningBackground·warningText, 일시정지는 surfaceSunken·textSecondary다. 제목은 labelSmall·textPrimary, 시간과 지속 시간은 caption·textSecondary, 짧은 설명은 caption이다. 닫기는 touchTarget을 확보하되 아이콘만 iconSmall로 보인다.

선택한 띠 옆에 붙이는 기존 방향을 유지하며 화면 경계에서 위치를 보정한다. 작은 차트의 clip에 문구가 잘리지 않도록 별도 Popup 층에 표시하고 큰 글씨에서도 내용을 줄이지 않는다. 차트·다음 카드 위치와 데이터는 바뀌지 않는다.

### 선택 안내 중앙 고정 (S15P31E104-400)

측정 끊김·정지 안내는 끊김 시점과 무관하게 선택한 그래프 영역의 정중앙에 고정한다. T103의 흰 카드·아이콘·최대 폭·닫기·큰 글씨 대응은 유지한다. 기존 띠 옆 위치 선택은 제거하고 화면 안전 여백 spacing.md만 보장한다.

### 지표 선 경계 (S15P31E104-402)

점 마커를 숨긴 지표 차트는 실선·곡선·점선을 plot 경계에 정확히 잘라 그린다. 마커 반지름만큼 넓힌 영역을 선 차트에 남기지 않는다. 축 범위·데이터·곡선 보간·선 두께는 유지한다. 마커가 있는 기존 공용 차트의 마커 여유 영역은 유지한다.

### 측정 공백 안내와 연결 상태 (S15P31E104-404)

측정 공백의 선택 안내는 렌더러와 같은 연결 가능 조건을 사용한다. 양 끝의 유효한 값이 있고 서로 다른 좌표일 때만 점선 안내를 쓴다. 점선이 없으면 원본 측정 범위를 기준으로 첫 측정 전·마지막 측정 후·연결하지 않는 중간 공백을 구분한다. 현재 표시 창의 시작·끝을 기록 시작·끝으로 해석하지 않는다. 기존 카드·중앙 배치·테마는 유지한다.

### 알림 요일의 쉬는 상태

러닝 알림을 꺼도 저장한 선택을 보여 주는 키는 `LearnRunToggleKey(muted = true)`를 쓴다. 선택 키 면은 `keyDisabled`, 미선택 면은 `surfaceSunken`, lip은 `keyDisabledLip`, 글자는 `textDisabled`를 사용한다. 선택 여부에 따른 눌림 높이는 유지한다. 첫 탭으로 알림을 다시 켜므로 클릭은 허용하고, 상태 설명은 읽을 수 있는 색으로 따로 제공한다.

알림 화면은 온오프와 관계없이 기본 배경을 유지한다. 꺼짐 설명은 스위치로 알 수 있어 생략하고, 다음 알림 문구는 전환 효과 없이 표시한다. 제목과 다음 예정 두 줄 분량의 타이포그래피 높이·간격을 최소로 확보해 예정이 나타나도 시간·요일 카드 위치를 유지한다. 긴 권한·저장 오류 안내는 자르지 않는다.

러닝 알림 스위치 카드에서 높이를 확보하는 측정 영역과 실제 글자 묶음을 분리한다. 제목·상태 안내 묶음은 측정 영역의 세로 가운데에 배치해 상하 여백을 맞추며, 스위치도 같은 행의 세로 가운데에 둔다.

시간 입력 모달의 스크롤 영역 안쪽에는 주요 키캡의 `shadowBlur + shadowOffsetY`만큼 아래 여유를 확보한다. 레이아웃 바깥에 그려지는 확인 버튼의 lip과 그림자가 스크롤 경계에서 잘리지 않게 한다.
