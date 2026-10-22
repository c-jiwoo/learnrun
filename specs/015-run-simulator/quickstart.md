# 015 검증 실행 가이드

아래는 구현 후 실행할 절차다. 현재 Phase 0·1에서는 simulator 모듈·화면·테스트가 아직 없으므로 명령 성공이나 SC 통과를 주장하지 않는다. 구현 코드는 이 문서에 넣지 않는다.

## 준비

- 기존 Android 빌드 환경과 JDK·SDK, USB 디버깅을 준비한다. OS 권한·FGS 준비는 개발자가 마친다. 실제 GPS 이동·워치는 필요 없다.
- debug 앱의 테스트 계정과 별도 simulator DB namespace를 사용한다. 운영 계정 DB를 열지 않고 SyncScheduler/네트워크 전송이 차단되는지 먼저 확인한다.
- 기본 6종 시나리오와 고정 초기 데이터·앱/규칙/생성기 버전·expected를 준비한다. baseline 불일치를 무시하지 않는다.
- 007·008·013 등 의존 기능이 없으면 001 FR-021 샘플 경로로 웹 관찰·명령·결과 비교만 확인한다. 결과에 SAMPLE을 표시하고 SC-009 통합 완료는 미통과로 남긴다.

## 1. 빌드와 JVM 테스트

저장소 루트에서 android로 이동한 뒤 실행한다. simulator 태스크는 구현 뒤 추가될 계획이다.

```powershell
Set-Location android
.\gradlew.bat :core:simulator:test :feature:tracking:testDebugUnitTest
.\gradlew.bat :app:assembleFakeDebug
```

기존 006 테스트도 함께 통과해야 한다. 엔진 계산·판정 임계값을 고쳐 simulator expected에 맞추면 실패다. 새 의존성 도입 시 담당 구현 단계에서 해당 configuration의 lockfile을 갱신하고, 잠금 상태의 클린 빌드로 재확인한다.

| 검증 | 절차·기대 결과 | 근거 |
| --- | --- | --- |
| 기본 6종 | 같은 seed/초기값/버전으로 각각 10회. 입력·기록·판정·코칭 결정 정규화 결과 100% 일치 | SC-002·009 |
| 첫 불일치 | fixture 하나를 테스트 입력에서 의도적으로 바꿔 최초 가상 시각·필드 경로·기대/실제 값 확인 | FR-009 |
| 시간 경계 | 같은 시각 이벤트·입력·tick/wake·음성 만료·중간 저장·재시도 순서 검사 | FR-006·008 |
| pause | 가상 진행기를 멈춰 모든 입력·예약·판정 대기 잔량 불변, 재개 결과 동일 | FR-007 |
| 입력 분리 | 실제 소스에 감시용 값을 흘려도 가상 실행에 0건, 종료 후 실제 모드 정상 | FR-005 |
| 장애 중첩 | GPS/워치 끊김 중첩과 조기 복구, 마지막 구간 끝에서만 복구 | Edge Cases |
| 워치 | 연결만 끊으면 버퍼 지속·재전송, 방전이면 새 측정 0건, phone 케이던스 대체 0건 | FR-017 |
| 명령 원자성 | 잘못된 복수 필드·revision 충돌·중복 requestId·과거 예약 모두 부분 적용 0건 | FR-023 |
| 이력 | pause 중 여러 변경→재개→내보내기→재실행, 적용 시각/순서 일치·거절 재실행 0건 | FR-019 |
| 새 실행 | 이전 DB/피로/예약/버퍼가 섞이지 않고 이전 결과는 보관 | FR-024 |

## 2. 앱과 USB 웹 연결

APK는 Gradle의 출력 위치에서 fakeDebug 산출물을 선택해 설치한다. 패키지명은 설치 APK의 manifest에서 확인해 아래 APP_ID에 넣는다. SampleRunActivity는 실제 GPS 경로이므로 새 simulator 입력 모드를 선택했는지 확인한다.

```powershell
adb devices -l
adb -d forward tcp:18765 tcp:18765
adb -d forward --list
Get-NetTCPConnection -LocalPort 18765 -State Listen
```

기기 하나를 USB로 연결하고 무선 디버깅은 끈다. PC listener 주소가 loopback인지 확인한다. 앱에서 시뮬레이터를 켜고 브라우저의 `http://127.0.0.1:18765`에서 토큰을 입력한 뒤 앱에서 접속을 승인한다. 개발자 PC가 아닌 다른 호스트에 포트를 공개하지 않는다.

앱에서 시나리오·초기 러너를 선택하고 기존 시작 화면/debug 시작 도구로 달리기를 시작한다. 웹에 시작/종료나 스테이지/인터벌 선택 버튼이 없어야 한다. UI 구현 전에 DESIGN 토큰과 Figma 대응을 확인하고, 015 전용 대응이 없으면 해당 설계 작업을 먼저 마친다.

## 3. US1 — 재생·관찰·재현성

1. 30분 시나리오를 1x·10x·60x로 각각 재생한다. 같은 가상 시각의 입력 값/순서/digest가 같아야 한다. 각 배속에서 10회 비교한다. 앱 기록·판정·코칭은 로그 차이를 보여 주되 동일성 보장 대상으로 판정하지 않는다(SC-002).
2. 60x는 시작부터 결과 저장·확인까지 실제 1분 이내여야 한다. 중간 입력을 생략해서 맞추지 않는다(SC-001).
3. 배속별 실제 10초 pause를 10회 반복한다. 가상 시각·입력·예약·판정 대기 진행 0, Pause(MANUAL) 추가 0, 재개 후 입력은 무정지 실행과 같다(SC-005).
4. 지도에 코스/실제 위치/오차 위치/기록 경로, 차트에 공급/계산값, 상태에 재생과 달리기 상태를 따로 확인한다. GPS 공백은 끊고 null은 0으로 그리지 않는다. 미사용 기능은 미사용으로 보인다.
5. 각 배속에서 화면 갱신 최대 간격이 실제 1초 이내이고 마지막 공급 가상 시각이 보이는지 측정한다. 최종 sequence와 서버 로그를 비교해 누락 0건을 확인한다(SC-003).
6. 연결을 끊고 새로고침한다. 앱 재생은 계속되고 현재 snapshot과 실행 시작부터 누적 로그가 복원돼야 한다. OSM 타일 요청 실패 상태에서도 경로·차트·로그는 동작한다.

## 4. US2 — 조작·장애·복구

- 명령 종류별 20회 전송한다. 즉시 적용 가능한 명령은 실제 1초 이내 다음 입력과 응답에 반영되고, 거절도 같은 시간 안에 항목별 이유가 보인다. 계산값은 기존 평활화·판정 대기 규칙을 따른다(SC-004).
- 페이스/심박/케이던스 각각 지정·해제, 곡선 도중 심박만 고정·해제, WALK/STOP/RUN을 검증한다. STOP 동안 심박·가상 시각은 계속 가고 위치·걸음만 멈춘다.
- GPS 수신 공백은 location OFF 종료로 처리하지 않는다. 실제 코스 이동 지속, fix 누락, 복구 후 기존 006 처리 확인. 워치 연결 끊김과 방전의 측정 차이, 재전달 출처·중복 처리, 휴대폰/워치 배터리 부족 반응을 확인한다(SC-006).
- 정지 중 명령을 여러 개 보내 QUEUED와 접수 순서를 확인한다. 재개 직후 적용 시각/순서를 보존한 시나리오를 내보내 JVM에서 재생한다. 거절/미적용 명령은 재생되지 않아야 한다.
- 접수 직후 연결을 끊어 결과가 불명확한 명령을 만든다. 재접속 후 requestId 조회로 결과를 확인하고 자동 재실행하지 않는다.

강제 종료는 개발자가 수행한다. 아래 APP_ID는 실제 설치 패키지명으로 바꾼다.

```powershell
adb -d shell am force-stop APP_ID
```

앱을 직접 다시 연다. 새 simulator 실행에서 같은 테스트 DB와 시나리오 recovery.resumeAtMs를 선택한다. 복구 화면 선택 전 공급 0건, 이어 가기 성공 후 해당 시점부터 공급, FINISH 선택 시 공급 0건을 확인한다. simulationId는 새 값이고 앱 runId는 기존 복구 흐름대로 유지돼야 한다. 종료 전 simulator 상태나 누락 checkpoint를 대신 복원하지 않는다. 재실행에 걸린 실제 시간을 달리 바꿔도 입력은 같아야 한다. 복구 공백 계산의 정확성은 기존 006 자동 테스트로 검증한다.

## 5. US3 — 코스 저장·GPX

400m 트랙·5km 평지·언덕을 각각 준비해 경로·거리·고도·반복을 확인한다. GPX 단일 경로, 여러 trkseg, 고도 누락, 잘못된 좌표, 빈/손상 XML, 과대 파일을 가져온다. 다중 경로는 선택한 하나만 사용하고 시간 정보는 속도에 쓰지 않는다. 고도 누락은 0m 경고를 확인한다.

고도·바람·GPS 오차·끊김 구간을 넣어 저장/재로드하고 경로·구간·반복이 100% 같아야 한다. 지정 거리 구간에서 해당 입력이 공급되는지 확인한다. 실패 시 기존 draft/실행 코스의 일부도 바뀌지 않아야 한다. 실행 중 준비한 새 코스가 현재 실행에 반영되지 않는지도 확인한다(SC-007).

## 6. 릴리스·접근 차단

fakeRelease는 현재 비활성이므로 serverRelease를 검사한다.

```powershell
.\gradlew.bat :app:dependencies --configuration serverReleaseRuntimeClasspath
.\gradlew.bat :app:assembleServerRelease
```

- runtime dependency에 core:simulator·fixtures·NanoHTTPD/WebSocket이 없는지 검사한다.
- Android SDK apkanalyzer로 실제 release APK의 `dex packages`, `files list`, `manifest print`를 확인한다. simulator 패키지·debug Activity·서버 진입점·scenarios·simulator assets/vendor가 모두 없어야 한다. 난독화만으로 클래스가 안 보이는 것을 통과로 보지 않고 dependency 결과와 함께 확인한다.
- 릴리스 설치 후 simulator 진입·18765 접속이 불가능해야 한다. debug에서 켜지 않은 상태, 끈 뒤 기존 연결·토큰, 잘못된 토큰, 미승인 브라우저/다른 PC, 외부 Origin의 조회·조작 성공이 모두 0건이어야 한다(SC-008).
- 테스트 공간에서 생성한 기록이 운영 목록·outbox 전송·운영 서버 요청에 0건인지 확인한다.

종료 후 앱에서 시뮬레이터를 끄고 포워딩을 제거한다.

```powershell
adb -d forward --remove tcp:18765
```

## 결과 기록

각 실행에 시나리오 revision/hash·seed·앱/규칙/생성기 버전·기기/API·배속·실제 소요 시간·입력 digest·최종 sequence·첫 불일치·SAMPLE/통합 구분을 남긴다. SC-001~009 각각 PASS/FAIL/미검증을 기록한다. 6종의 기대 항목이 모두 비교되고 의존 기능이 실제 연결된 뒤에만 SC-009를 PASS로 바꾼다.