# LR 화면 프로토타입

## 언제 쓰나

로그인·측정·달리기를 직접 거치지 않고 특정 화면과 상태의 UI를 확인할 때 쓴다. 예를 들어 홈의 잠긴 단계, GPS를 찾는 시작 화면, 통과·미통과 결과를 목록에서 바로 열 수 있다.

갤러리는 두 종류의 화면을 함께 보여 준다.

- `android/prototype` 모듈의 프로토타입: 앱 흐름에 연결하기 전 화면을 가짜 상태와 조작으로 확인한다.
- app debug의 실제 feature 화면: `RealScreenCatalog.kt`와 `RealScreen*.kt`가 feature의 화면 컴포저블에 샘플 상태를 넣어 연다.

`android/prototype`은 별도 설치 앱이 아니다. debug 앱이 의존하는 모듈이며, 런처 진입점은 [PrototypeGalleryActivity.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/PrototypeGalleryActivity.kt)다. 모듈 작성 규칙과 화면 추가 방법은 기존 [android/prototype/README.md](../../android/prototype/README.md)를 참고한다.

## 설치와 사용

1. [공통 설치 안내](apps.md#공통-설치-준비)에 따라 휴대폰 debug APK를 설치한다. `android`에서 `./gradlew :app:installFakeDebug`를 실행하면 된다. PowerShell에서는 `.\gradlew.bat :app:installFakeDebug`를 쓴다.
2. 런처에서 **LR 화면 프로토타입**을 연다. release에는 이 항목이 없다.
3. 갤러리에서 기능 묶음과 화면을 찾고, 확인할 **상태 이름**을 누른다.
4. 전체 화면으로 표시된 UI를 확인한다. 시스템 뒤로 가기로 목록에 돌아와 다른 상태를 고른다.

[RealScreenCatalog.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/RealScreenCatalog.kt)에 등록된 실제 화면 묶음은 첫 실행, 측정, 홈, 달리기 시작, 달리기, 결과, 설정, 기록이다. 갤러리 목록과 뒤로 가기는 [PrototypeGallery.kt](../../android/prototype/src/main/kotlin/com/learnrun/prototype/PrototypeGallery.kt)가 처리한다.

실제 feature 컴포넌트를 쓰더라도 메인 앱 내비게이션이나 실제 계정 흐름을 실행하는 것은 아니다. 버튼은 화면별 샘플 상태를 바꾸거나 아무 동작도 하지 않을 수 있다. 단, **설정의 음성 안내는 실제 debug 앱과 같은 기기 설정을 읽고 쓴다**. 갤러리에서 바꾼 값이 앱에도 반영된다([RealScreenSettings.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/RealScreenSettings.kt)).

## 상태 이름과 Figma 노드

상태 이름 끝의 `(NNN:2)`는 상태 번호나 오류 코드가 아니라 **Figma 노드 ID**다. 예를 들어 `기록 도전 · GPS 찾는 중 (218:2)`는 노드 `218:2`에 대응한다([RealScreenPreRun.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/RealScreenPreRun.kt)).

[화면과 Figma 노드 대응표](../design/screens.md)에서 같은 ID를 찾아 시안을 연다. 대응표는 화면·관련 spec·Figma 링크를 연결하고, 갤러리는 그 화면을 코드의 샘플 상태로 보여 준다. Figma URL의 `node-id`에는 콜론을 하이픈으로 바꾼 값이 들어간다. 예를 들어 `218:2`는 `218-2`다.

시안과 구현을 비교할 때는 상태 이름까지 맞춰서 본다. 화면 요구사항과 시안이 다르면 spec을 우선하고 차이는 대응표에 기록한다는 저장소 규칙을 따른다.
