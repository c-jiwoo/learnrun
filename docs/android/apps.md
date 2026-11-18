# Android 앱 설치와 사용

## 설치하면 보이는 앱

휴대폰용 debug APK를 설치하면 LearnRun과 LR 도구 4개가 런처에 나타난다. LR 도구는 별도 APK가 아니라 같은 앱 패키지의 Activity다. 따라서 메인 앱과 함께 설치·삭제된다. [debug 매니페스트](../../android/app/src/debug/AndroidManifest.xml)에만 등록되어 있어 release에는 나타나지 않는다.

| 런처 이름 | 빌드·설치 대상 | 언제 쓰나 | 사용 안내 |
| --- | --- | --- | --- |
| LearnRun | 휴대폰 `fakeDebug`, `serverDebug`, `serverRelease` | 가입부터 러닝·결과·기록까지 앱 흐름 확인 | [LearnRun](#learnrun) |
| LR 샘플 주입 | 휴대폰 debug | 샘플 데이터를 생성하고 검증 결과 확인 | [샘플 주입](#lr-샘플-주입) |
| LR 샘플 러닝 | 휴대폰 debug | 준비 화면을 건너뛰고 샘플 목표로 러닝 시작 | [샘플 러닝](#lr-샘플-러닝) |
| LR 화면 프로토타입 | 휴대폰 debug | 화면을 원하는 상태로 바로 열어 UI 확인 | [프로토타입 갤러리](prototype-gallery.md) |
| LR 시뮬레이터 | 휴대폰 debug | 가상 입력으로 러닝을 재생하고 장애 상황 확인 | [시뮬레이터](simulator.md) |
| LearnRun | Wear 기기의 `fakeDebug`, `serverDebug`, `serverRelease` | 휴대폰+워치 러닝에서 심박·케이던스 측정과 페이스 진동 | [Wear 앱](#wear-앱) |

`fakeRelease`는 휴대폰과 Wear 모두 빌드 설정에서 비활성화되어 있다. 일반 개발용 debug 설치를 아래에 설명한다.

## 공통 설치 준비

1. Android SDK와 Platform-Tools를 설치하고 SDK 위치를 확인한다. 휴대폰은 Android API 28 이상, Wear는 API 30 이상이 필요하다. 두 모듈의 `compileSdk`는 37이다.
2. `ANDROID_HOME`을 SDK 디렉터리로 지정하고 `platform-tools`를 PATH에 추가한다. 또는 Gradle이 SDK를 찾도록 `android/local.properties`에 `sdk.dir`을 적는다. 둘 다 설정한다면 같은 SDK를 가리키게 한다.
3. 실제 기기는 개발자 옵션에서 USB 디버깅을 켜고 PC 연결을 허용한다. 에뮬레이터를 쓴다면 먼저 실행한다.
4. 저장소 루트에서 `android`로 이동한 뒤 명령을 실행한다.

Windows PowerShell 설정 예시다. SDK 경로는 자기 PC에 맞게 바꾼다.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA/Android/Sdk"
$env:Path = "$env:ANDROID_HOME/platform-tools;$env:Path"
adb devices -l
Set-Location android
```

`android/local.properties`의 Windows 경로 예시다. 이 파일은 개인 환경 설정이므로 공유 문서의 경로를 그대로 쓰지 않는다.

```properties
sdk.dir=C:/Users/YOUR_USER/AppData/Local/Android/Sdk
```

`adb devices -l`에서 대상 기기가 `device`로 표시되는지 확인한다. `unauthorized`이면 기기에서 디버깅 허용 창을 확인한다. 아래 Gradle 설치 명령은 대상 기기만 연결한 상태를 기준으로 한다. 기기가 여러 대면 APK를 빌드한 뒤 `adb -s SERIAL install -r APK_PATH`로 설치 대상을 지정한다. `SERIAL`은 기기 목록의 값, `APK_PATH`는 빌드된 APK 경로로 바꾼다.

Gradle Wrapper는 [android/gradlew](../../android/gradlew)와 [android/gradlew.bat](../../android/gradlew.bat)을 쓴다. 아래 `./gradlew` 명령은 macOS·Linux용이며, PowerShell에서는 같은 인자를 `.\gradlew.bat` 뒤에 넣는다. Java 실행 경로는 Wrapper가 `JAVA_HOME` 또는 PATH에서 찾는다.

### 카카오맵 키

러닝 전 화면·달리는 중 화면·결과 화면의 지도는 카카오맵 SDK로 그린다. debug 빌드에서 실제 지도 타일을 보려면 `~/.gradle/gradle.properties`(Windows는 `C:\Users\YOUR_USER\.gradle\gradle.properties`)에 아래 두 줄을 넣는다. 키는 인프라 담당에게 받고, 저장소 파일에는 쓰지 않는다.

```properties
learnrun.kakaoMapEnabled=true
learnrun.kakaoNativeAppKey=받은_네이티브_앱_키
```

이 파일은 모든 worktree에 적용되므로 `android/local.properties`보다 여기에 넣는다. 둘 중 하나라도 없으면 지도 대신 배경색 위에 경로만 그린다. release 빌드는 이 설정과 상관없이 카카오 지도를 쓰지 않는다. Jenkins는 dev push 때 만드는 APK에만 `kakao-native-app-key` credential로 키를 넣는다.

## LearnRun

실제 앱 흐름을 확인할 때 연다. 진입점은 [MainActivity.kt](../../android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt), 화면 연결은 [LearnRunNavHost.kt](../../android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)에 있다.

### flavor 선택과 설치

| 구분 | `fake` | `server` |
| --- | --- | --- |
| applicationId | `com.learnrun.fake` | `com.learnrun` |
| 데이터 | Room 저장소와 fake API | Room 저장소와 Retrofit API |
| Google 로그인 | 실제 계정 선택 없이 가짜 토큰 사용 | 실제 Google 인증 어댑터 사용 |
| 실제 워치 어댑터 | 꺼짐 | 켜짐 |
| 용도 | 백엔드 없이 앱 흐름 확인 | 서버·실제 워치 연동 확인 |

두 flavor는 패키지명이 달라 함께 설치할 수 있지만 런처 이름은 모두 LearnRun이다. fake도 러닝 입력까지 자동 생성하는 빌드는 아니다. 가상 GPS·심박 등을 넣으려면 [시뮬레이터](simulator.md)를 쓴다.

`android` 디렉터리에서 실행한다. `assemble`은 APK 생성, `install`은 연결된 기기에 설치하는 태스크다.

```sh
./gradlew :app:assembleFakeDebug
./gradlew :app:installFakeDebug

./gradlew :app:assembleServerDebug
./gradlew :app:installServerDebug
```

APK 경로는 각각 `android/app/build/outputs/apk/fake/debug/app-fake-debug.apk`, `android/app/build/outputs/apk/server/debug/app-server-debug.apk`다. 예를 들어 `android`에서 특정 기기에 fake APK를 설치하려면 다음과 같이 실행한다.

```sh
adb -s SERIAL install -r app/build/outputs/apk/fake/debug/app-fake-debug.apk
```

server API 기본 주소는 빌드 설정상 `https://learn-run.run/api/v1/`이다. 에뮬레이터에서 PC의 로컬 서버를 쓰는 설정은 다음과 같다. 서버가 해당 주소에서 실행 중이어야 한다.

```sh
./gradlew :app:installServerDebug -Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/
```

Google 인증용 OAuth 웹 클라이언트 ID는 `-Plearnrun.googleServerClientId=YOUR_WEB_CLIENT_ID`로 전달한다. 기본값은 빈 문자열이며, 실제 값은 이 저장소 안내에 포함하지 않는다. flavor·연결 주소·프로퍼티의 근거는 [app 빌드 설정](../../android/app/build.gradle.kts)과 [core:data 빌드 설정](../../android/core/data/build.gradle.kts)이다.

### 실행과 사용

1. 런처에서 **LearnRun**을 연다. 세션이 없으면 가입·로그인 화면으로 이동한다. fake에서는 Google 계정 선택을 fake 어댑터가 대신한다.
2. 가입과 온보딩을 진행하고 권한 안내를 확인한다. 온보딩을 마치지 않았다면 홈·러닝 진입 시 온보딩으로 돌아간다.
3. **홈**에서 측정과 스테이지별 러닝을 시작한다. 첫 유효 측정 전에는 스테이지가 잠겨 있고 측정 시작 안내가 나온다. 시작 화면에서 준비를 마치면 러닝 화면으로 이동한다.
4. 러닝을 마치면 결과를 확인한다. **기록**에서는 저장된 기록과 상세 화면을 열고, **설정**에서는 프로필·목표·음성 안내·알림·워치 연결·권한 등을 확인한다.

## LR 샘플 주입

샘플 생성기의 시나리오별 데이터와 검증 결과를 확인하는 도구다. 위의 휴대폰 debug APK를 설치한 뒤 런처에서 **LR 샘플 주입**을 연다.

1. `seed`를 입력한다. 기본값은 `42`다.
2. 목록에서 시나리오를 고른다.
3. **생성해서 요약 보기**를 누른다.
4. 러닝 수·진행 중인 기록 수·총거리·측정 수·스테이지·동의 기록 수와 검증 결과를 확인한다.

현재는 이름과 달리 **DB에 데이터를 넣지 않는다**. [SampleInjectorScreen.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/SampleInjectorScreen.kt)는 샘플을 생성해 요약만 표시하며 저장소 주입과 동기화 호출은 TODO다. 따라서 이 화면을 눌러도 메인 앱의 기록 목록을 채울 수는 없다. 진입점은 [SampleInjectorActivity.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/SampleInjectorActivity.kt)다.

## LR 샘플 러닝

준비 화면 없이 러닝 엔진·서비스·화면을 확인할 때 쓴다. 휴대폰 debug APK에 포함된다.

1. 먼저 **LearnRun**에서 로그인·온보딩과 위치 권한 허용을 마친다.
2. 런처에서 **LR 샘플 러닝**을 연다.
3. **기록 유지 25분**, **거리 축 5km**, **첫 측정(003 정책 필요)** 중 하나를 누른다.
4. 시작에 성공하면 메인 앱의 러닝 화면이 열린다. 실패하면 같은 화면에 시작 실패 이유가 표시된다.

목표 페이스는 7:00~7:30/km이며, 첫 측정은 측정 정책이 등록되어 있어야 시작된다. 이 도구는 샘플 **목표**를 전달한다. 자동으로 코스를 달리는 도구가 아니므로 실제 이동 없이 입력을 재생하려면 [LR 시뮬레이터](simulator.md)를 쓴다.

근거: [SampleRunActivity.kt](../../android/app/src/debug/kotlin/com/learnrun/app/debug/SampleRunActivity.kt), [SampleRunStarter.kt](../../android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/SampleRunStarter.kt).

## Wear 앱

워치 런처에도 **LearnRun**으로 표시된다. 휴대폰+워치로 달릴 때 심박·케이던스를 재서 휴대폰으로 보내고, 휴대폰이 보낸 측정값을 보여 주며, 휴대폰이 빠름·느림·범위 안을 안내할 때 진동으로 함께 알린다(013 FR-037). 워치만으로 달리는 방식은 2026-11-16에 없앴다(S15P31E104-622). 진입점은 [WearMainActivity.kt](../../android/wear/src/main/kotlin/com/learnrun/wear/WearMainActivity.kt)다.

실제 연동을 확인하려면 휴대폰과 워치 모두 `server` flavor를 설치한다. [wear 빌드 설정](../../android/wear/build.gradle.kts)은 휴대폰과 같은 applicationId를 사용한다. server는 `com.learnrun`, fake는 `com.learnrun.fake`이며, fake는 플랫폼 워치 어댑터를 끄도록 설정되어 있다.

`adb devices -l`로 Wear 기기를 확인하고 대상 워치만 연결한 상태에서 `android` 디렉터리의 다음 명령을 실행한다.

```sh
./gradlew :wear:assembleServerDebug
./gradlew :wear:installServerDebug
```

fake 빌드 자체를 확인할 때는 `:wear:assembleFakeDebug`, `:wear:installFakeDebug`를 쓸 수 있다. 휴대폰용 `:app`과 워치용 `:wear`의 설치 대상을 구분한다.

워치에서 LearnRun을 열고 요청된 운동 권한을 허용한다. 휴대폰 러닝 준비 화면에서 **휴대폰+워치**를 골라 시작하면 워치 측정이 함께 시작된다. 시작·일시정지·종료는 휴대폰에서 하고, 워치는 거리·시간·페이스 같은 측정값과 연결 상태를 보여 준다. 워치 측정 시작에 실패하면 휴대폰은 휴대폰만으로 이어 가고 워치에는 실패 이유를 보여 준다.

근거: [Wear 매니페스트](../../android/wear/src/main/AndroidManifest.xml), [WearRunScreen.kt](../../android/wear/src/main/kotlin/com/learnrun/wear/ui/WearRunScreen.kt), [WearWatchRuntime.kt](../../android/wear/src/main/kotlin/com/learnrun/wear/connection/WearWatchRuntime.kt).
