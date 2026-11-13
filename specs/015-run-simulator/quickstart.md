# 015 검증 실행 가이드

아래는 구현 후 실행할 절차다. 현재 Phase 0·1에서는 simulator 모듈·화면·테스트가 아직 없으므로 명령 성공이나 SC 통과를 주장하지 않는다. 구현 코드는 이 문서에 넣지 않는다.

## 준비

- 기존 Android 빌드 환경과 JDK·SDK, USB 디버깅을 준비한다. OS 권한·FGS 준비는 개발자가 마친다. 실제 GPS 이동·워치는 필요 없다.
- debug 앱의 테스트 계정과 별도 simulator DB namespace를 사용한다. 운영 계정 DB를 열지 않고 SyncScheduler/네트워크 전송이 차단되는지 먼저 확인한다.
- 기본 5종 시나리오와 고정 초기 데이터·앱/규칙/생성기 버전·expected를 준비한다. baseline 불일치를 무시하지 않는다.
- 008·013 등 의존 기능이 없으면 001 FR-021 샘플 경로로 웹 관찰·명령·결과 비교만 확인한다. 결과에 SAMPLE을 표시하고 SC-009 통합 완료는 실패로 남긴다.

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
| 기본 5종 | 같은 seed/초기값/버전으로 각각 10회. 입력·기록·판정·코칭 결정 정규화 결과 100% 일치 | SC-002·009 |
| 첫 불일치 | fixture 하나를 테스트 입력에서 의도적으로 바꿔 최초 가상 시각·필드 경로·기대/실제 값 확인 | FR-009 |
| 시간 경계 | 같은 시각 이벤트·입력·tick/wake·음성 만료·중간 저장·재시도 순서 검사 | FR-006·008 |
| pause | 가상 진행기를 멈춰 모든 입력·예약·판정 대기 잔량 불변, 재개 결과 동일 | FR-007 |
| 입력 분리 | 실제 소스에 감시용 값을 흘려도 가상 실행에 0건, 종료 후 실제 모드 정상 | FR-005 |
| 장애 중첩 | GPS/워치 끊김 중첩과 조기 복구, 마지막 구간 끝에서만 복구 | Edge Cases |
| 워치 | 연결만 끊으면 버퍼 지속·재전송, 방전이면 새 측정 0건, phone 케이던스 대체 0건 | FR-017 |
| 명령 원자성 | 잘못된 복수 필드·상태 불일치·과거 예약 모두 부분 적용 0건 | FR-023 |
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

기기 하나를 USB로 연결하고 무선 디버깅은 끈다. PC listener 주소가 loopback인지 확인한다. 앱에서 시뮬레이터를 켜고 브라우저의 `http://127.0.0.1:18765`에서 앱 화면의 토큰을 입력한다. 개발자 PC가 아닌 다른 호스트에 포트를 공개하지 않는다.

앱에서 시나리오·초기 러너를 선택하고 기존 시작 화면/debug 시작 도구로 러닝을 시작한다. 웹에 스테이지 선택 버튼이 없어야 한다. 웹의 시뮬레이터 실행 시작·중단은 7절에서 따로 확인한다. UI 구현 전에 DESIGN 토큰과 Figma 대응을 확인하고, 015 전용 대응이 없으면 해당 설계 작업을 먼저 마친다.

## 3. US1 — 재생·관찰·재현성

1. 30분 시나리오를 1x·10x·60x로 각각 재생한다. 같은 가상 시각의 입력 값/순서/digest가 같아야 한다. 각 배속에서 10회 비교한다. 앱 기록·판정·코칭은 로그 차이를 보여 주되 동일성 보장 대상으로 판정하지 않는다(SC-002).
2. 60x는 시작부터 결과 저장·확인까지 실제 1분 이내여야 한다. 중간 입력을 생략해서 맞추지 않는다(SC-001).
3. 배속별 실제 10초 pause를 10회 반복한다. 가상 시각·입력·예약·판정 대기 진행 0, Pause(MANUAL) 추가 0, 재개 후 입력은 무정지 실행과 같다(SC-005).
4. 지도에 코스/실제 위치/오차 위치/기록 경로, 차트에 공급/계산값, 상태에 재생과 러닝 상태를 따로 확인한다. GPS 공백은 끊고 null은 0으로 그리지 않는다. 미사용 기능은 미사용으로 보인다.
5. 각 배속에서 화면 갱신 최대 간격이 실제 1초 이내이고 마지막 공급 가상 시각이 보이는지 측정한다. 최종 sequence와 서버 로그를 비교해 누락 0건을 확인한다(SC-003).
6. 연결을 끊고 새로고침한다. 앱 재생은 계속되고 현재 snapshot과 실행 시작부터 누적 로그가 복원돼야 한다. OSM 타일 요청 실패 상태에서도 경로·차트·로그는 동작한다.

## 4. US2 — 조작·장애·복구

- 명령 종류별 20회 전송한다. 즉시 적용 가능한 명령은 실제 1초 이내 다음 입력과 응답에 반영되고, 거절도 같은 시간 안에 항목별 이유가 보인다. 계산값은 기존 평활화·판정 대기 규칙을 따른다(SC-004).
- 페이스/심박/케이던스 각각 지정·해제, 곡선 도중 심박만 고정·해제, WALK/STOP/RUN을 검증한다. STOP 동안 심박·가상 시각은 계속 가고 위치·걸음만 멈춘다.
- GPS 수신 공백은 location OFF 종료로 처리하지 않는다. 실제 코스 이동 지속, fix 누락, 복구 후 기존 006 처리 확인. 워치 연결 끊김과 방전의 측정 차이, 재전달 출처·중복 처리, 휴대폰/워치 배터리 부족 반응을 확인한다(SC-006).
- 정지 중 명령을 여러 개 보내 QUEUED와 접수 순서를 확인한다. 재개 직후 적용 시각/순서를 보존한 시나리오를 내보내 JVM에서 재생한다. 거절/미적용 명령은 재생되지 않아야 한다.
- 접수 직후 연결을 끊어 결과가 불명확한 명령을 만든다. 재접속 후 누적 로그의 command.result로 결과를 확인하고, 웹이 자동으로 다시 보내지 않는지 확인한다.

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
- 릴리스 설치 후 simulator 진입·18765 접속이 불가능해야 한다. debug에서 켜지 않은 상태, 끈 뒤 기존 연결·토큰, 잘못된 토큰, 다른 PC, 외부 Origin의 조회·조작 성공이 모두 0건이어야 한다(SC-008).
- 테스트 공간에서 생성한 기록이 운영 목록·outbox 전송·운영 서버 요청에 0건인지 확인한다.

종료 후 앱에서 시뮬레이터를 끄고 포워딩을 제거한다.

```powershell
adb -d forward --remove tcp:18765
```

## 7. US4 — 결과 판정·연결 명령·웹 실행

S15P31E104-340(MR !310)이 들어간 debug 빌드에서 확인한다. 메시지 형식은 [web-protocol.md](contracts/web-protocol.md) 8절, 판정 모델은 [data-model.md](data-model.md) 7절을 따른다.

연결 명령(SC-011). 앱에서 시뮬레이터 서버를 켠 뒤 PC에서 실행한다.

```powershell
python scripts/simulator_connect.py            # 기기 하나, 패키지 자동
python scripts/simulator_connect.py --package com.learnrun.fake
```

- 30초 안에 브라우저가 열리고 토큰 입력 없이 연결됨이 보여야 한다. 주소창에 `#token=`이 남지 않아야 한다.
- 스크립트 출력·앱 서버 요청 기록에 토큰이 없어야 한다. 서버를 끈 상태, 기기 0대·2대 연결이면 이유를 보이고 멈춰야 한다.

결과 판정(SC-010).

1. 기본 5종을 앱에서 시나리오 값 그대로 끝까지 재생한다. 끝나고 5초 안에 앱과 대시보드에 같은 판정이 나와야 한다.
2. 같은 실행의 `files/simulator/executions/<id>/events.jsonl`과 결과 기록을 JVM `AssertionEvaluator`로 따로 판정해 항목별 결과가 100% 같은지 비교한다.
3. 러너 값을 바꾼 실행·준비 코스를 쓴 실행은 NOT_COMPARED와 바뀐 항목이 보여야 한다.
4. 실행을 중간에 중단하면 그 시각 뒤 항목이 NOT_EVALUABLE로 보이고 FAILED로 세지 않아야 한다.

웹 실행 시작·중단.

- 대시보드에서 시나리오·배속을 골라 시작하고 중단한다. 앱 버튼으로 한 것과 상태·로그·판정이 같아야 하고, 실행이 바뀔 때 대시보드가 새로고침 없이 새 실행을 보여야 한다.
- 로그인 전 NOT_SIGNED_IN, 본 앱 러닝 중 APP_RUN_ACTIVE, 실행 중 INVALID_STATE로 거절되는지 본다.
- 웹에서 시작한 실행은 저장 공간이 TEST로 표시되고 운영 기록이 바뀌지 않아야 한다.
- 6절 접근 차단 항목(외부 Origin·잘못된 토큰 등)을 execution.start·stop에도 똑같이 확인한다.

## 8. US5 — 본 앱 반영 모드

운영 계정 데이터를 바꾸는 검증이다. 기기 하나에 테스트용 계정으로 로그인해 진행한다. fakeDebug는 S15P31E104-342 반영 전이면 이 절 동안 앱을 강제 종료하거나 재설치하지 않는다(가짜 서버 상태가 사라진다). 모델은 [data-model.md](data-model.md) 8·9절, 시각 이동은 [scenario-format.md](contracts/scenario-format.md)를 따른다.

1. 저장 공간을 고르지 않고 실행해 TEST로 표시되고 운영 기록이 그대로인지 확인한다(SC-013 뒷부분).
2. 앱 데이터를 지우고 가입·온보딩만 마친 측정 전 계정에서 first-assessment를 "본 앱에 반영 + 지금 계정 상태"로 실행한다. 본 앱에서 첫 측정 결과와 시작 스테이지 선택 화면으로 이어져야 한다(SC-014).
3. 이어서 normal-run을 반영 모드로 10x 실행한다. 본 앱의 기록·결과·스테이지·연속 기록에 오늘 날짜, 실행을 시작한 시각에 끝난 러닝으로 보여야 한다(SC-012). 같은 반영을 한 번 더 해 기록이 따로 쌓이고 앞 기록이 바뀌지 않는지도 본다.
4. "시나리오 초기 상태"로 normal-run을 반영해 판정이 TEST 실행과 같은 항목 결과를 내는지 본다.
5. 되돌리기를 고른다. 확인 문구에 백업 시각과 이후 변경이 사라진다는 안내가 보여야 한다. 되돌린 뒤 계정 DB 파일을 백업 사본과 비교해 같고 본 앱 화면이 반영 전 상태여야 한다(SC-013).
6. 거절 확인: 본 앱 러닝 중 반영 시작, 시뮬레이터 실행 중 되돌리기, 저장 공간 부족(백업 실패), 부팅 후 경과 시간이 시나리오 길이보다 짧을 때, 이전 백업이 있을 때 덮어쓰기 확인이 각각 나와야 한다.
7. serverDebug: 반영 모드 시작 때 서버 전송·되돌리기 범위 확인이 한 번 더 나오는지, 확인하면 기록이 서버로 전송되는지, 되돌리기 확인 문구에 서버 기록이 남는다는 안내가 있는지 본다. 개발 서버의 테스트 계정으로만 한다.
8. 반영 실행 중 앱을 강제 종료하고 다시 열어 006 복구가 실제 시계 기준으로 공백을 계산하는지, 백업과 되돌리기가 남아 있는지 확인한다.
9. 스테이지가 있는 계정에서 normal-run을 "본 앱에 반영 + 지금 계정 상태 + 기록 도전 + 목표 페이스에 맞춤"으로 60x 실행한다. 실행 중 재생 카드에 "기록 도전 · 러너 평소 페이스 …(목표 페이스 가운데)"가 보이고, 실행 로그 첫 run.event가 StartChoice여야 한다. 본 앱 결과는 기록 도전 통과이고 현재 스테이지가 한 단계 올라야 한다. 기록의 GAP 출처는 DEVICE(코스 고도)여야 한다(SC-015, FR-038).

## 결과 기록

각 실행에 시나리오 revision/hash·seed·앱/규칙/생성기 버전·기기/API·배속·실제 소요 시간·입력 digest·최종 sequence·첫 불일치·SAMPLE/통합 구분을 남긴다. 반영 모드 실행은 저장 공간·시작 상태·Δ도 남긴다. SC-001~014 각각 PASS/FAIL/미검증을 기록한다. 6종의 기대 항목이 모두 비교되고 의존 기능이 실제 연결된 뒤에만 SC-009를 PASS로 바꾼다.
### 2026-10-29~30 US4·US5(T112)

환경: 에뮬레이터 learnrun31(API 31, Pixel, x86_64), fakeDebug 0.1.0, 시나리오 revision 1·seed 1·생성기 simulator-1·규칙 tracking-1, 60x. 실기기는 쓰지 않았다(실기기 미검증). 실제 소요 시간은 "실행 시작" 탭부터 화면에 재생 완료가 보일 때까지다.

| 실행 | 저장 공간·시작 상태 | 실제 소요 | 최종 sequence | 판정 | 첫 불일치·비고 |
| --- | --- | --- | --- | --- | --- |
| normal-run | TEST | 31.3초 | 2077 | PASSED 8/8 | 없음 |
| pace-excursion | TEST | 31.2초 | 2089 | PASSED | 없음 |
| interval-run (제거 전 검증 이력) | TEST | 31.1초 | 2214 | PASSED 13/13 | 없음 |
| late-fatigue | TEST | 34.6초 | 2394 | PASSED 6/6 | 없음 |
| gps-outage | TEST | 30.9초 | 2073 | PASSED 8/8 | 없음 |
| watch-reconnect | TEST | 31.0초 | 2078 | FAILED | 26:00 live-heart-rate-gap 기대 1499·실제 0. 연결된 워치가 없어 013 워치 시작 확인이 휴대폰 방식으로 바꿔 시작했다(기록 mode=PHONE). 가상 워치 입력 1,561건은 공급됐다. JVM 하네스는 통과 |
| first-assessment | REFLECT·CURRENT_ACCOUNT | 21.4초 | 1237 | NOT_COMPARED(CURRENT_ACCOUNT) | Δ=9일 18:02:21, 기록 2026-10-30 |
| normal-run ×2 | REFLECT·CURRENT_ACCOUNT | 36.5초·36.7초 | 2164·2157 | NOT_COMPARED(CURRENT_ACCOUNT) | Δ=9일 17:53:47·17:54:47, 기록 2026-10-30 |

판정은 모든 실행에서 재생 완료가 보인 뒤 약 2.3초(화면 읽기 포함) 안에 앱에 보였다. 웹 판정·API(`/executions/{id}/judgement`)가 앱과 같은 것은 2026-10-29 normal-run에서 확인했다. 입력 digest는 앱 실행 로그에 남지 않아 이 표에는 없다(앱 재생 digest 비교는 T076).

- SC-010: 당시 기본 6종 중 5종 PASS(앱 판정 = JVM 기대). watch-reconnect는 FAIL. 원인은 시뮬레이터가 013 워치 시작 확인을 가상으로 대신하지 않아 연결된 워치가 없으면 휴대폰 방식으로 시작하는 것이다(후속 과제). 손 대조는 `JudgementParityTest`(JVM 경로 = 앱 경로 판정)로 대신했다.
- SC-011: PASS. `scripts/simulator_connect.py` 한 번으로 브라우저가 열리고 토큰 입력 없이 접속됐다. 주소창에 `#token=`이 남지 않았고 스크립트 출력에 토큰이 없다(2026-10-29, 브라우저는 개발자가 확인).
- SC-012: PASS. 반영한 유지 러닝 2건이 본 앱 기록·결과(통과, +10 XP)·스테이지·연속 기록 화면에 보이고 날짜는 실행한 날(2026-10-30)이다. 두 번째 반영 뒤에도 첫 기록은 바뀌지 않았다. 알려진 한계: 15분 첫 측정 직후 26분 normal-run을 반영하면 normal-run 시작 시각(23:53Z)이 첫 측정(00:02Z)보다 앞선다(research §14).
- SC-013: PASS. 되돌린 뒤 계정 DB 61개 테이블 중 기록·측정·스테이지·사다리·outbox·프로필 등 58개가 백업과 같고, 나머지 3개는 DB를 다시 열 때 앱이 다시 계산한 파생 값(권한 관찰 시각, 알림 설정 수정 시각, 연속 기록 재계산 best_streak 0→1)이다. 가짜 서버 상태 파일 3개는 백업과 해시가 같다. TEST 실행 앞뒤 운영 DB 기록·측정·스테이지·outbox·프로필 개수와 값이 같다.
- SC-014: PASS. 측정 전 계정에서 first-assessment 반영 → 본 앱 첫 측정 결과(15:00, 2.07km, 7'15") → 체감 강도 → "도시 1단계에서 출발해요" → 스테이지 홈(현재 1단계).
- 8절 4번: 스테이지 없는 계정에서 normal-run을 시나리오 초기 상태로 반영하면 판정은 TEST와 같은 항목 결과(8/8 PASS)지만, 시나리오 스테이지가 서버 규칙을 거치지 않아 가짜 서버가 사다리를 STAGE_RULE_VIOLATION으로 거절하고 뒤 기록이 대기한다. 되돌리기로 모두 정리된다(2026-10-29, research §14).
- 8절 6번 거절: 이전 백업 덮어쓰기 확인 창, 반영 실행 중 되돌리기·저장 공간 변경이 막히는 것을 기기에서 확인했다. 본 앱 러닝 중 시작·백업 실패·부팅 경과 부족은 단위 테스트(`ReflectModeSessionTest`·`OperationalBackupTest`·`ScenarioClockShiftTest`)로만 확인했다(기기 미검증).
- 8절 7번 serverDebug 반영 모드: 미검증(개발 서버 테스트 계정 필요). 전송 확인·스테이지 시나리오 거절은 단위 테스트로 확인했다.
- 8절 8번 반영 실행 강제 종료 뒤 복구: 기본 시나리오에 `recovery.resumeAtMs`가 없어 기기에서는 미검증. `ReflectModeSessionTest`(반영 복구)로 운영 DB에서 복구 대기·옮긴 시계·백업 유지를 확인했다.
- 릴리스 누출: `:app:verifySimulatorExcludedFromRelease` 통과(APK 1개, runtime 구성요소 247개). release lint(lintVital)는 `com.kakao.maps.open:android:2.15.2` 의존성 잠금 문제로 실패해 빼고 돌렸다(시뮬레이터와 무관한 기존 문제).

### 2026-10-30 Phase 6 재검증(T074·T075·T077)

환경: 에뮬레이터 learnrun31(API 31, x86_64), fakeDebug 0.1.0, 시나리오 revision 1·seed 1·생성기 simulator-1·규칙 tracking-1. **실기기가 없어 에뮬레이터에서 측정했다. 실기기 결과는 미검증이다.** 웹 측정은 대시보드와 같은 순서(`POST /session` → `/ws` auth → 새 실행 때 다시 접속)로 붙는 측정용 클라이언트(Node 24 WebSocket, 레포 밖)로 PC에서 쟀다. 시간은 PC가 메시지를 받은 시각 기준이다.

#### 성능(T074)

- SC-001: late-fatigue(30분)를 60x로 실행하면 시작부터 재생 완료까지 34.6초, 판정 표시까지 약 2.3초 더 걸렸다(2026-10-30 Phase 9 T112 실행에서 측정). 1분 이내.
- SC-003: late-fatigue를 웹에서 1x로 시작해 20초, 10x로 20초, 60x로 25초 받았다.

  | 배속 | 받은 메시지 | 최대 간격 |
  | --- | --- | --- |
  | 1x | 41 | 1,076ms |
  | 10x | 400 | 148ms |
  | 60x | 2,071 | 98ms |

  sequence 누락은 0건이다(`command.result` 포함). 1x는 입력 주기가 1초라 전달 지연만큼 1초를 넘는다(76ms 초과).
- SC-004: late-fatigue 10x 실행 중 명령 9종을 20회씩 보냈다(앞 명령의 결과를 받은 뒤 다음 명령). 모두 APPLIED였고, 보낸 뒤 `command.result`까지 최대 55ms, 그다음 input.batch까지 최대 126ms였다(일시정지는 입력이 멈추므로 제외).

  | 명령 | 결과 최대 | 다음 입력 최대 |
  | --- | --- | --- |
  | runner.override | 55ms | 117ms |
  | runner.movement | 53ms | 108ms |
  | runner.fatigue | 56ms | 114ms |
  | source.battery | 51ms | 126ms |
  | source.outage | 52ms | 118ms |
  | source.restore | 51ms | 106ms |
  | playback.speed | 49ms | 105ms |
  | playback.pause | 53ms | - |
  | playback.resume | 55ms | 106ms |

  잘못된 runner.fatigue payload(curve 없이 보냄) 20회는 57ms 안에 필드별 이유와 함께 REJECTED였다.
- SC-005(참고): 배속마다 실제 10초 일시정지를 10회 했다. 멈춘 동안 받은 input.batch 0건, 가상 시각 진행 0ms(1x·10x·60x 모두).

#### 접근 차단(T075)

PC에서 `adb forward tcp:18765 tcp:18765`로 붙어 curl로 확인했다.

| 시도 | 결과 |
| --- | --- |
| 잘못된 토큰으로 `POST /session` | 401 |
| 외부 Origin(`http://evil.example`)으로 `POST /session` | 403 |
| 다른 Host(`192.168.0.10:18765`)로 `GET /` | 403 |
| 세션 키 없이 `GET /scenarios` | 401 |
| 올바른 세션 키 + 외부 Origin으로 `GET /scenarios` | 403 |
| 서버를 끈 뒤 `GET /` | 연결 실패, 토큰 파일 삭제됨 |
| 서버를 다시 켠 뒤 이전 세션 키로 `GET /scenarios` | 401 |
| 기기 listener | `127.0.0.1:18765`(`::ffff:127.0.0.1`)에서만 LISTEN, 기기 다른 주소에는 열지 않음 |

조회·조작 성공 0건이다. 다른 PC에서의 접속은 기기 listener가 loopback이라 시도하지 않았다. 테스트 저장 공간 실행 앞뒤 운영 DB 기록·측정·스테이지·outbox 개수와 값이 같았고, 릴리스 누출 검사(`:app:verifySimulatorExcludedFromRelease`)도 통과했다(Phase 9 T111·T112).

#### SC-001~009(T077)

1절 JVM 테스트: `:core:simulator:test`(115개), `:feature:tracking:testDebugUnitTest`(191개), `:app:testFakeDebugUnitTest --tests "com.learnrun.app.simulator.*"`(106개) 모두 통과(2026-10-30). 표의 검증 항목은 `ScenarioDeterminismTest`(10회 반복), `SimulatorPauseTest`, `RunnerControlTest`·`CommandProcessorTest`(명령 원자성), `ScenarioExporterTest`(이력), `SimulatorStorageTest`(새 실행), `InputGeneratorTest`·`EventScheduleTest`(장애 중첩), `BuiltInScenarioTest`(6종 기대 결과)가 맡는다. 3~6절은 에뮬레이터에서 일부만 했다.

| SC | 결과 | 근거 |
| --- | --- | --- |
| SC-001 | PASS(에뮬레이터) | 30분 late-fatigue 60x 34.6초 + 판정 약 2.3초 |
| SC-002 | 부분 PASS | 자동 테스트 10회 반복 PASS(`ScenarioDeterminismTest`). 앱은 normal-run 처음 가상 60초의 공급 입력이 1x·10x·60x에서 같음(`AppReplayInputDigestTest`, 에뮬레이터 1회). 앱 30분 전체·10회 반복은 하지 않음 |
| SC-003 | FAIL(에뮬레이터) | 10x 148ms·60x 98ms·누락 0건은 기준 안. 1x 최대 1,076ms로 1초를 76ms 넘음(입력 주기 1초) |
| SC-004 | PASS(에뮬레이터) | 명령 9종×20회 모두 적용, 결과 ≤55ms·다음 입력 ≤126ms, 거절도 57ms 안에 이유 표시 |
| SC-005 | PASS | 에뮬레이터 배속별 10초×10회 정지 동안 입력 0·가상 시각 0. 재개 후 동일성은 `SimulatorPauseTest` |
| SC-006 | FAIL | GPS 끊김: gps-outage 앱 판정 PASS, source.outage/restore 20회 적용. 워치: watch-reconnect 앱 재생에서 연결된 워치가 없으면 013 워치 시작 확인이 휴대폰 방식으로 바꿔 시작해 워치 입력이 쓰이지 않음(FAIL, JVM은 PASS). 배터리 부족: 명령 적용만 확인, 앱 반응 미검증. 강제 종료 복구: 기본 시나리오에 recovery가 없어 기기 미검증(`SimulatorSessionTest` 복구 PASS) |
| SC-007 | 미검증(기기) | `CourseStoreTest`·`CourseValidatorTest`·`CourseResourcesTest`·`CourseTrackTest` PASS. 웹 GPX 가져오기·코스 저장 재로드는 기기에서 하지 않음 |
| SC-008 | PASS(에뮬레이터) | 릴리스 누출 검사 통과, 접근 차단 8건 모두 거절(T075) |
| SC-009 | 실패 | 6종 모두 JVM에서 끝까지 실행·기대 결과 비교 PASS. 앱에서는 5종 PASS, watch-reconnect는 워치 시작 확인 때문에 FAIL이고 watch 기능은 SAMPLE이라 통합 완료로 보지 않음 |

후속 과제: (1) 시뮬레이터 실행 동안 013 워치 시작 확인을 가상으로 대신해 watch-reconnect를 앱에서 재생(SC-006·009), (2) 1x 웹 갱신 간격 기준을 입력 주기와 맞출지 spec에서 정하기(SC-003), (3) 실기기 측정.

### 2026-10-30 watch-reconnect 앱 재생(T115~T117)

환경은 Phase 6 재검증과 같다(에뮬레이터 learnrun31, fakeDebug, 60x, 실기기 미검증). 실제 소요는 "실행 시작" 탭부터 실행 로그에 판정이 남을 때까지이고, 2초 간격으로 확인해 최대 2초 늦게 잡힌다. 판정 표시 시간(약 2.3초)이 들어 있어 위 T112 표의 "재생 완료까지" 시간과 바로 비교할 수 없다.

바꾼 것:

- T116: 시뮬레이터가 가상 입력을 설치한 동안만 013 워치 시작 확인을 가상 확인으로 대신한다. 기록 mode가 PHONE_WATCH로 남는다.
- 앱 재생 진행기: T116만으로는 live-heart-rate-gap이 실제 511건(기대 1,499)이었다. 앱 엔진은 다른 스레드에서 돌아 진행기가 tick·입력 처리를 기다리지 않았기 때문이다. 원인과 처리는 아래와 같다.
  - 엔진 runner가 준비 중에 실제 시간으로 1초를 쉬는 동안 60x에서 가상 54초가 지나 처음 tick이 빠졌다 → 엔진이 첫 가상 대기를 걸 때까지 시간을 흘리지 않는다.
  - 깨운 tick이 다음 1초 대기를 걸기 전에 가상 시간이 여러 초 앞서 갔다 → 깨운 코루틴이 다음 대기를 걸 때까지 다음 deadline을 미룬다(상한 실제 1초).
  - 같은 초의 워치 값이 tick보다 늦게 엔진에 들어갔다 → 넘긴 입력을 엔진이 다 처리할 때까지 기다린다(상한 같음).
  - 26:00 종료 명령보다 26:00 tick이 먼저 돌아 표본이 1건 많았다 → 명령을 엔진 스레드에 넘기기 전까지 바로 실행한다.

| 실행 | 저장 공간 | 판정까지 | 최종 sequence | 판정 |
| --- | --- | --- | --- | --- |
| normal-run | TEST | 30.3초 | 1904 | PASSED |
| pace-excursion | TEST | 48.9초 | 1836 | PASSED |
| interval-run (제거 전 검증 이력) | TEST | 32.3초 | 2059 | PASSED |
| late-fatigue | TEST | 36.8초 | 2192 | PASSED |
| gps-outage | TEST | 32.6초 | 1920 | PASSED |
| watch-reconnect | TEST | 32.4초 | 1905 | PASSED(live-heart-rate-gap 1,499건) |

watch-reconnect는 10x에서도 바꾸기 전 1,491건이었다. 음성 안내가 나오는 순간에는 음성 큐 코루틴이 TTS를 기다려 진행기가 상한(1초)까지 기다린다. 그래서 안내가 많은 pace-excursion은 판정까지 48.9초로 늘었다(30분 시나리오 1분 이내 기준은 유지).

| SC | 결과 | 근거 |
| --- | --- | --- |
| SC-006 | 부분 PASS(에뮬레이터) | GPS 끊김: gps-outage 앱 판정 PASS. 워치 끊김: watch-reconnect 앱 판정 PASS(10:00~10:59 공백, 재연결 뒤 이어 받음). 배터리 부족 앱 반응과 강제 종료 복구는 기기 미검증(앞 표와 같음) |
| SC-009 | PASS(에뮬레이터) | 당시 기본 6종 모두 실제 러닝·실제 워치 없이 앱에서 끝까지 재생, 기대 결과 항목 비교 PASS(JVM 6종도 PASS). watch-reconnect의 watch 기능은 시나리오 정의상 SAMPLE이라 013 수신·중복 제거·보충 경계는 판정 범위 밖이다. 실기기 미검증 |

### 2026-10-30 SC-003 재판정(T118·T120)

환경은 Phase 6 재검증과 같다(에뮬레이터 learnrun31, fakeDebug, 실기기 미검증). SC-003 기준은 spec 갱신(!335)에 따라 10x·60x는 1초 이내, 1x는 입력 주기(1초)+0.2초 = 1.2초 이내다. late-fatigue를 웹에서 1x로 시작해 1x 60초, 10x 20초, 60x 25초 받았다. 측정 방법은 Phase 6 재검증과 같고, 간격 분포(p95, 1초·1.2초 초과 수)를 더 남겼다.

T117 직후 첫 측정에서 60x 최대 간격이 1,049ms(1초 초과 4번)로 늘었다. 음성 안내 때 진행기가 음성 큐 코루틴을 상한(1초)까지 기다리는 동안 웹 갱신이 멈췄기 때문이다. T120에서 깨운 코루틴 상한을 0.2초로 줄이고 입력 처리 상한(1초)과 나눈 뒤 다시 쟀다.

| 배속 | 받은 메시지 | 최대 간격 | p95 | 1초 초과 | 1.2초 초과 | 기준 | T120 전 최대 간격 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1x | 120 | 1,079ms | 1,073ms | 27 | 0 | 1.2초 | 1,075ms |
| 10x | 400 | 150ms | 106ms | 0 | 0 | 1초 | 149ms |
| 60x | 1,868 | 239ms | 53ms | 0 | 0 | 1초 | 1,049ms |

sequence 누락은 0건이다. 1x의 1초 초과 27번은 입력 주기 1초에 전달 지연이 더해진 것이고 모두 1.2초 안이다.

> 과거 검증 이력(제거 전): T120 뒤 당시 기본 6종 앱 재생(60x, TEST)도 모두 PASSED였다: normal-run 32.3초, pace-excursion 30.1초(T117 뒤 48.9초), interval-run 32.1초, late-fatigue 34.4초, gps-outage 32.2초, watch-reconnect 30.0초(판정이 로그에 남을 때까지, 2초 간격 확인).

진행기가 세션 스레드에서 기다리게 되면서 명령 반영 시간도 다시 쟀다(SC-004, late-fatigue 10x, 명령 9종×20회). 모두 APPLIED였다. 결과까지 최대 256ms(runner.override), 다음 입력까지 최대 932ms(runner.override)로 기준(1초) 안이지만 Phase 6 재검증(결과 ≤55ms, 다음 입력 ≤126ms)보다 늘었다.

| SC | 결과 | 근거 |
| --- | --- | --- |
| SC-003 | PASS(에뮬레이터) | 1x 최대 1,079ms ≤ 1.2초, 10x 150ms·60x 239ms ≤ 1초, 누락 0건 |
| SC-004 | PASS(에뮬레이터) | 명령 9종×20회 모두 적용, 결과 ≤256ms·다음 입력 ≤932ms. 다음 입력 시간이 기준에 가까워졌다 |

### 2026-11-02 실기기 측정(T119)

환경: Galaxy S24+(SM-S926N, Android 17·API 37, arm64-v8a), USB 연결·충전 중, fakeDebug 0.1.0(dev `f6fcd900`, T120 포함), 시나리오 revision 1·seed 1·생성기 simulator-1·규칙 tracking-1. 측정 방법은 Phase 6 재검증과 같다. PC에서 `adb forward tcp:18765 tcp:18765`로 붙고, 웹 측정은 대시보드와 같은 순서로 붙는 측정용 클라이언트(Node 24 WebSocket, 레포 밖)로 쟀다. 웹에서 시작한 실행은 모두 TEST 저장 공간이다. 시간은 PC가 메시지를 받은 시각 기준이다.

#### 성능

- SC-001: late-fatigue(30분)를 웹에서 60x로 3회 시작했다. `execution.start` 전송부터 `execution.finished`까지 31.7~31.9초, `execution.judged`까지 31.9~32.1초였고 판정은 모두 PASSED였다. 에뮬레이터(34.6초 + 판정 약 2.3초)보다 짧다.
- SC-003: late-fatigue를 웹에서 1x로 시작해 1x 60초, 10x 20초, 60x 25초 받았다.

  | 배속 | 받은 메시지 | 최대 간격 | p95 | 1초 초과 | 1.2초 초과 | 기준 | 에뮬레이터 최대 간격(T118) |
  | --- | --- | --- | --- | --- | --- | --- | --- |
  | 1x | 120 | 1,074ms | 1,061ms | 26 | 0 | 1.2초 | 1,079ms |
  | 10x | 399 | 153ms | 112ms | 0 | 0 | 1초 | 150ms |
  | 60x | 1,736 | 254ms | 56ms | 0 | 0 | 1초 | 239ms |

  sequence 누락은 0건이다(마지막 sequence 2260). 같은 측정을 한 번 더 했을 때도 최대 간격은 1x 1,071ms·10x 156ms·60x 275ms였다. 그 회차에서 누락 2건이 나온 것은 측정 클라이언트가 실행 시작 직후 다시 받는 누적 로그를 구독 전에 놓친 것이라, 시작 전부터 구독하도록 고쳐 다시 쟀다.
- SC-004: late-fatigue 10x 실행 중 명령 9종을 20회씩 보냈다(앞 명령의 결과를 받은 뒤 다음 명령). 모두 APPLIED였다.

  | 명령 | 결과 최대 | 다음 입력 최대 |
  | --- | --- | --- |
  | runner.override | 251ms | 259ms |
  | runner.movement | 75ms | 160ms |
  | runner.fatigue | 75ms | 161ms |
  | source.battery | 259ms | 264ms |
  | source.outage | 74ms | 154ms |
  | source.restore | 53ms | 157ms |
  | playback.speed | 80ms | 172ms |
  | playback.pause | 77ms | - |
  | playback.resume | 56ms | 159ms |

  잘못된 runner.fatigue payload(curve 없이 보냄) 20회는 90ms 안에 `$.payload.curve` 이유와 함께 REJECTED였다. 에뮬레이터 T120 뒤 측정(다음 입력 최대 932ms)보다 여유가 있다.

#### 접근 차단

| 시도 | 결과 |
| --- | --- |
| 잘못된 토큰으로 `POST /session` | 401 |
| 외부 Origin(`http://evil.example`)으로 `POST /session` | 403 |
| 다른 Host(`192.168.0.10:18765`)로 `GET /` | 403 |
| 세션 키 없이 `GET /scenarios` | 401 |
| 올바른 세션 키 + 외부 Origin으로 `GET /scenarios` | 403 |
| 같은 Wi-Fi의 PC에서 기기 주소(`192.168.30.44:18765`)로 `GET /` | 연결 실패 |
| 서버를 끈 뒤 `GET /` | 연결 실패, 토큰 파일 삭제됨 |
| 서버를 다시 켠 뒤 이전 세션 키로 `GET /scenarios` | 401(새 토큰으로는 세션을 연다) |
| 기기 listener | `[::ffff:127.0.0.1]:18765`에서만 LISTEN |

조회·조작 성공은 0건이다. TEST 실행(late-fatigue 60x) 앞뒤로 운영 DB의 기록·측정·스테이지·outbox·프로필·경로·XP 행과 가짜 서버 상태 파일(foundation·onboarding) 해시가 같았다. 실행은 `learnrun-sim-…` DB에만 남았다.

| SC | 결과 | 근거 |
| --- | --- | --- |
| SC-001 | PASS(실기기) | 30분 late-fatigue 60x 3회, 판정까지 31.9~32.1초 |
| SC-003 | PASS(실기기) | 1x 최대 1,074ms ≤ 1.2초, 10x 153ms·60x 254ms ≤ 1초, 누락 0건 |
| SC-004 | PASS(실기기) | 명령 9종×20회 모두 적용, 결과 ≤259ms·다음 입력 ≤264ms, 거절도 90ms 안에 이유 표시 |
| SC-008 | PASS(실기기) | 접근 차단 9건 모두 실패, TEST 실행이 운영 DB·가짜 서버 상태를 바꾸지 않음. 릴리스 누출 검사는 Phase 9 T111 결과를 따른다 |

### 2026-11-02 serverDebug 반영·기록 도전(T124)

환경: 2026-11-02 오전 serverDebug 확인은 에뮬레이터 Pixel_8(API 37, Play 서비스 26.41)과 실기기 Galaxy S24+(SM-S926N, Android 17·API 37), 기록 도전 확인은 실기기에서 했다. 실제 서버(`learn-run.run`)에 기록이 남는 검증이다.

8절 7번(serverDebug 반영, 2026-11-02 에뮬레이터 Pixel_8, 개발자 계정):

- 반영 모드 시작 때 "서버 계정까지 전송한다" 확인 창과 "되돌리기는 이 기기 데이터만 되돌리고 서버 기록은 지우지 않는다"는 안내가 나왔다. 부팅 경과가 시나리오 길이보다 짧을 때는 시작이 거절됐다(8절 6번 일부).
- first-assessment·normal-run을 "지금 계정 상태"로 반영하자 두 기록 모두 `SYNCED`, outbox 0건이었다. 본 앱은 첫 측정 결과 → 체감 강도 → 시작 스테이지 → 스테이지 홈으로 이어졌다.
- 앱 데이터를 지우고(`pm clear`) 다시 로그인하자 기록 3건·측정 2건·스테이지·XP·경로 점 2,476개가 서버에서 그대로 복원됐다. 서버 저장을 확인한 것이다.
- 연속 반영한 두 기록은 시각이 겹친 채 서버에 저장됐다(research §14의 알려진 한계).

8절 9번(기록 도전·목표 페이스 맞춤, 실기기, 스테이지 1·시간 축·목표 페이스 899~929초/km 계정):

| 회차 | 빌드 | 기록 | GAP 출처 | 목표보다 느려지지 않은 시간 | 판정 | 스테이지 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | T121~T123 | CHALLENGE(스테이지 2·5분), 평균 914초/km | DEM | 0% | FAILED | 1 |
| 2 | T126(DEM 대체, 확정 대기만) | 같음 | DEM | 0% | FAILED | 1 |
| 3 | T126 fix(확정 직접 시작) | 같음 | DEVICE | 100% | PASSED | 1 → 2 |

- 세 회차 모두 실행 로그 첫 run.event가 `StartChoice`(CHALLENGE, 러너 평소 페이스 914초/km = 목표 범위 가운데)였다. 실행 중 재생 카드의 "기록 도전 · 러너 평소 페이스 15'14"(목표 페이스 가운데)" 줄은 2회차 화면에서 확인했다.
- 1회차: 009 판정은 경사 보정 페이스로 센다. server 빌드는 가상 경로 좌표(han-river-east, 위도 37.5·경도 127.0~127.05)의 실제 지형 고도를 서버 DEM으로 받아 GAP 1km가 699초/km(실제 913초/km)로 나왔다 → FR-038 추가.
- 2회차: 결과 확정은 결과 화면·앱 시작 때만 돌아 시뮬레이터 실행 중에는 시작되지 않았다. 확정 대기가 상한(3초)까지 간 뒤 가상 입력을 걷었고, 나중에 본 앱을 열 때 DEM으로 확정됐다 → 시뮬레이터가 실행 종료 직후 결과 확정을 직접 시작하도록 고침.
- 3회차: GAP 1km 913초/km(실제와 같음), 범위 안 시간 100%로 통과하고 본 앱 현재 스테이지가 2가 됐다. 기록·스테이지는 서버로 전송됐다.
- 남은 문제(이번 범위 밖): 이 계정의 주간 러닝 안내 동기화 3건이 서버에서 `STAGE_RULE_VIOLATION`으로 거절돼 outbox에 CONFLICT로 남았다. 1회차 기록 도전(판정 전)부터 생겼다. 서버는 주간 안내에 넣은 기록의 판정이 서버에 있어야 받는다(`StageRuleValidator` GUIDE_RUN_REFERENCE). 판정이 서버에 올라가기 전에 주간 안내가 먼저 전송된 순서 문제로 보이며, 사유 세부값은 기기에 남지 않아 확정하지 못했다.

| SC | 결과 | 근거 |
| --- | --- | --- |
| SC-012 | PASS(serverDebug) | 반영 기록이 본 앱 기록·결과·스테이지에 보이고 서버까지 전송·복원됨 |
| SC-015 | PASS(실기기 serverDebug) | 기록 도전 + 목표 페이스에 맞춤으로 통과, 현재 스테이지 1 → 2 |

