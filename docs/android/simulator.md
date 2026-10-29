# LR 시뮬레이터

## 언제 쓰나

실제로 달리지 않고 GPS·심박·케이던스 등 가상 입력을 달리기 엔진에 넣어 보고, 페이스 변화나 GPS·워치 끊김을 재현할 때 쓴다. 휴대폰 화면에서 실행을 시작하고 PC 웹 대시보드에서 상태·경로·차트·이벤트를 보거나 입력을 조작한다.

진입점은 [SimulatorActivity.kt](../../android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt)다. [core:simulator](../../android/core/simulator/build.gradle.kts)는 시나리오·코스·가상 시간·입력 생성 등을 맡고, app debug의 [SimulatorSession.kt](../../android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt)가 앱 엔진과 연결한다. debug에만 포함되며 release에는 런처 항목과 대시보드 서버가 없다.

## 설치와 첫 실행

1. [공통 설치 안내](apps.md#공통-설치-준비)에 따라 휴대폰 debug APK를 설치한다. 서버 없이 확인하려면 `android`에서 `./gradlew :app:installFakeDebug`를 실행한다. PowerShell에서는 `.\gradlew.bat :app:installFakeDebug`를 쓴다.
2. 먼저 **LearnRun**에서 로그인하고 위치 등 달리기에 필요한 권한을 허용한다. 시뮬레이터의 테스트 저장 공간을 열려면 로그인한 계정이 있어야 한다.
3. 런처에서 **LR 시뮬레이터**를 연다.
4. 시나리오와 가상 러너의 시작 값을 고른다. 체력 프리셋, 기준 페이스, 최대 심박, 기준 케이던스를 조절할 수 있다.
5. `1x`, `10x`, `60x` 중 배속을 고르고 **실행 시작**을 누른다. 시작 값을 바꾸면 시나리오 기대 결과와 비교하지 않는다는 안내가 표시된다.
6. 재생 상태·가상 경과 시간과 **앱 달리기** 상태·거리를 확인한다. **일시정지**, **재개**, **중단**으로 실행을 조작한다.

기본 시나리오는 정상 달리기(`normal-run`), 페이스 이탈(`pace-excursion`), 후반 피로(`late-fatigue`), GPS 공백(`gps-outage`), 워치 재연결(`watch-reconnect`), 인터벌(`interval-run`)이다. 원본 JSON은 [시나리오 리소스](../../android/core/simulator/src/main/resources/scenarios)에 있다.

시뮬레이터 재생 일시정지는 가상 시간 진행을 멈추는 조작이다. 앱의 달리기 일시정지 상태와 구분해서 본다. 샘플 목표로 실제 달리기를 시작하는 **LR 샘플 달리기**와도 별개의 도구다.

## PC에서 웹 대시보드 열기

1. 휴대폰 화면에서 **웹 대시보드 서버**를 켠다. 접속 토큰이 표시된다.
2. PC에서 연결된 기기를 확인하고 포트를 연결한다. `SERIAL`은 해당 휴대폰의 기기 ID로 바꾼다.

```sh
adb devices -l
adb -s SERIAL forward tcp:18765 tcp:18765
```

3. PC 브라우저에서 `http://127.0.0.1:18765`를 연다.
4. **앱 화면의 접속 토큰**을 입력하고 **연결**을 누른다.

서버는 기기의 `127.0.0.1:18765`에만 열린다. 휴대폰의 Wi-Fi IP로 접속하는 방식이 아니다. 서버를 켤 때마다 토큰을 발급하며, 웹 페이지를 새로고침하면 토큰을 다시 입력해야 한다. 포트를 이미 사용 중이면 앱에 오류가 표시된다.

근거: [SimulatorScreen.kt](../../android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorScreen.kt), [SimulatorServer.kt](../../android/app/src/debug/kotlin/com/learnrun/app/simulator/server/SimulatorServer.kt), [SimulatorAccess.kt](../../android/app/src/debug/kotlin/com/learnrun/app/simulator/server/SimulatorAccess.kt), [대시보드 HTML](../../android/app/src/debug/assets/simulator/index.html).

## 웹에서 확인하고 조작하기

- 상태 패널, 지도, 페이스·심박 차트와 이벤트 로그로 재생 중인 실행을 확인한다.
- **조작** 패널에서 페이스·심박·케이던스를 지정하거나 **자동**으로 되돌린다. 달리기·걷기·멈춤, 피로 곡선, GPS·워치 끊김과 복구, 배터리 입력도 조작할 수 있다.
- 배속 변경·일시정지·재개와 **내보내기**를 사용할 수 있다. 실행 시작·중단은 휴대폰 시뮬레이터 화면에서 한다.
- 명령 응답의 `QUEUED`는 대기, `APPLIED`는 적용, `REJECTED`는 거절이다. 거절된 명령은 표시된 이유를 확인한다. 연결이 끊겨 결과를 못 받은 명령을 웹이 자동으로 재전송하지는 않는다.

코스 패널에서는 기본 코스 3종(400m 트랙·5km 평지·언덕), 저장한 코스 또는 GPX로 다음 실행을 준비한다. 코스를 불러와 경로·거리·고도·반복을 확인하고, 필요한 구간 값을 편집한 뒤 저장한다. 휴대폰에서 **웹에서 준비한 코스 사용**을 켜고 새 실행을 시작해야 적용된다. 실행 중 저장한 새 코스가 현재 실행의 경로를 바꾸지는 않는다.

근거: [controls.js](../../android/app/src/debug/assets/simulator/controls.js), [course.js](../../android/app/src/debug/assets/simulator/course.js), [기본 코스 리소스](../../android/core/simulator/src/main/resources/courses).

## 종료와 데이터 보관

실행 중이면 휴대폰에서 **중단**을 누른다. 웹 서버 토글을 끄고 PC의 포트 포워딩도 제거한다.

```sh
adb -s SERIAL forward --remove tcp:18765
```

시뮬레이터는 실행별 namespace를 붙인 테스트 DB를 열고, 그 공간을 쓰는 동안 동기화·네트워크 전송을 막는다. 테스트 공간에서 나오면 같은 계정의 일반 DB를 다시 열며, 테스트 DB 파일은 결과 보관을 위해 남긴다. 음성 안내 같은 기기 설정은 이 DB 분리 대상이 아니다([SimulatorStorage.kt](../../android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/SimulatorStorage.kt)).

## 관련 문서

- [015 시뮬레이터 spec](../../specs/015-run-simulator/spec.md)
- [015 검증 실행 가이드](../../specs/015-run-simulator/quickstart.md)

검증 가이드에는 구현 전 계획과 검증 목표도 포함되어 있다. 이 사용 안내는 현재 코드에 있는 화면·조작을 기준으로 작성했으며, 가이드의 성능 목표나 검증 통과 여부를 보장하지 않는다.
