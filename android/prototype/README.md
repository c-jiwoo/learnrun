# 화면 프로토타입

- `android/prototype`(Gradle `:prototype`)은 spec 구현과 앱 내비게이션에 연결하기 전에 화면을 만들어 보는 debug 전용 모듈이다. Jira는 S15P31E104-200이다.
- app은 `debugImplementation(project(":prototype"))`로만 의존한다. debug 런처의 "LearnRun 화면 프로토타입"을 열면 갤러리가 나온다(`app/src/debug`의 `PrototypeGalleryActivity`).
- 갤러리에서 spec별 화면과 상태를 고른다. 화면 안 조작은 `PreRunPrototypeFlow.kt`의 `reduce`가 가짜 흐름으로 처리한다.
- 첫 묶음은 005 시작 화면(Figma `218:2`, `219:2`)과 카운트다운(`220:2`)이다.
- 갤러리 뒤쪽에는 app debug가 `PrototypeGallery(extraGroups = ...)`로 넘긴 실제 feature 화면 묶음(001·002 첫 실행, 003 측정, 004 홈, 006·007 달리기, 설정)이 붙는다. 목록은 `app/src/debug`의 `RealScreenCatalog.kt`에서 고친다.

## 작성 규칙

- 화면은 ViewModel 없이 `XxxScreen(state: XxxUiState, onAction)` 형태의 상태 없는 composable로 만든다. 상태별 샘플(`PreRunSamples.kt`)과 `@Preview`를 같이 둔다.
- `:prototype`은 `core:domain`·`core:designsystem`만 의존한다. feature 모듈은 참조하지 않는다.
- 공용 UI는 `core/designsystem` 컴포넌트를 쓴다. 색·글자·간격·반경·그림자는 [DESIGN.md](../../DESIGN.md)의 `LearnRunTheme` 토큰을 따른다.
- 이번에 designsystem에 `LearnRunCard`, `LearnRunKeycapButton`, `LearnRunSegmented`, `LearnRunTag`, `LearnRunTopBar`/`LearnRunRoundIconButton`과 lucide 아이콘 6개를 추가했다.

## 새 화면 추가

- 화면 파일에 `UiState`와 `onAction`을 받는 composable을 만든다.
- 상태별 샘플과 `@Preview`를 추가한다.
- `PrototypeCatalog.kt`에 화면과 상태 항목을 등록한다.
- 화면 문구는 `src/main/res/values/strings.xml`에 추가한다.

## feature 모듈에 도입

- 해당 spec phase 작업에서 화면 파일을 feature 모듈로 `git mv`한다.
- ViewModel이 `UiState`를 만들어 화면에 넘기도록 연결한다.
- spec FR과 다시 대조한다. 다르면 spec을 우선한다.
- `:prototype`의 화면·샘플·`PrototypeCatalog.kt` 항목을 삭제한다. 같은 화면을 두 곳에 남기지 않는다.
