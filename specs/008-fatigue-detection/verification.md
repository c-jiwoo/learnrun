# 008 검증 기록

## fix: 코칭·세션 안정성 리뷰 보완 (2026-10-22 실행, 2026-10-23 정리)

- 수정 커밋: `c181a7a9`. 최신 dev(`7c80e3f2`)를 합친 `17948f95`에서 최종 검증했다.
- 일시적인 Skipped(`STALE`, `IN_CALL`, `FOCUS_DENIED`, `TTS_UNAVAILABLE`)는 신호·문구별 최소 90초 재시도 간격을 적용한다. 모든 SkipReason을 명시적으로 처리하며 `EXPIRED`의 다음 tick 재평가는 유지한다.
- 결과 미수신은 요청 만료 시간 + 1초 뒤 timeout으로 해제한다. 늦은 이전 ticket 결과는 무시하고 요청·메트로놈 예외도 일시 실패로 처리한다. 코루틴 취소는 전파한다.
- 시작·복원은 별도 job에서 실행하고 종료·재시작 때 취소한다. 세대 번호로 뒤늦은 구독 생성을 막고, snapshot이 없으면 저장된 모드를 확인해 워치 전용 기록에서 음성 세션을 만들지 않는다.
- 신호 feed는 buffer가 차면 발행을 suspend해 이벤트를 버리지 않는다. SamplesDropped는 같은 락을 기다리지 않는 플래그로 처리해, 신호 전달이 막혀도 뒤따르는 Finished를 처리할 수 있다.
- 종료 시 기존 관찰자에게 `closed=true`·빈 목록을 전달하고 snapshot 참조를 제거한다. 같은 run 재시작에서는 기존 관찰자를 유지한다.
- 중간 기록 복원 시 신호 id와 발화 상태를 유지한다. 006의 처음 1km 대체 문구를 포함한 로그로 발화 간격·횟수를 복원하며, 로그 없이 `spoken=true`만 남았으면 해당 신호의 안내를 보수적으로 막는다.
- 일시 저장 실패는 최신 신호 상태를 id별로 유지하고 다음 프레임에 재시도한다. 세션 종료까지 계속 실패하는 저장을 보장하는 것은 아니다.
- 회귀 테스트 16개 추가: 모든 SkipReason, 우선순위, 발화 로그 복원, 초기화 중 종료·재시작, snapshot 없는 휴대폰·워치 시작, 결과 timeout·늦은 결과, 요청 예외, SamplesDropped, 저장 실패, 열린 신호 복원·재시작, 느린 구독자, 종료 시 메모리 정리 등을 확인했다.

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :core:domain:ktlintCheck :feature:fatigue:ktlintCheck :core:domain:lint :feature:fatigue:lintDebug :app:assembleFakeDebug --max-workers=2 --continue --console=plain
```

- 최종 실행: 2026-10-22 17:58~18:01 KST, 소요 3분 31초. 결과: `BUILD SUCCESSFUL`.
- domain 1,301개, fixtures 334개, fatigue 34개: 총 1,669개 통과. 실패·오류·건너뜀 0개.
- domain·fatigue의 lint·ktlint와 휴대폰 FakeDebug APK 빌드 통과.
- 로컬 로그: `%TEMP%\learnrun-us2-stability-merged.log`. 선행 실행은 `learnrun-us2-stability-validation.log`, `learnrun-us2-stability-final.log`, `learnrun-us2-stability-policy.log`에 남아 있다.
- 이번 수정 뒤 전체 CI 테스트·워치 빌드·실기기 검증은 다시 실행하지 않았다. 아래 초기 US2 검사에서 발견한 이미지 테스트 2개 실패도 이번 수정 대상이 아니다.

## fix: 신호 저장과 006 중간 저장의 경합 (2026-10-22)

- MR !134 리뷰 수정. 신호 저장이 기록을 읽고 진행 수치를 다시 쓰는 동안 006 중간 저장이 끼면 최신 수치가 옛 값으로 덮이는 문제를 재현했다.
- 회귀 테스트는 신호 열림·발화·닫힘 저장 직전에 006 중간 저장을 넣는다. 수정 전 `FatigueSessionTest` 8개 중 이 테스트 1개가 실패했고, 최신 `elapsedMs=610000`이 유지되지 않았다.
- `RunRepository.appendFatigueSignals`를 추가했다. 실제 저장소의 공통 트랜잭션에서 신호만 id 기준으로 추가·갱신하고 tracking outbox를 함께 만든다. `FatigueSession`은 더 이상 진행 수치를 읽어 되쓰지 않는다.
- 실제 Room 테스트에서 진행 수치 전체 보존, 같은 id 신호의 발화 여부 갱신, outbox 저장, 종료된 기록의 쓰기 거절을 확인했다.
- 실행: 2026-10-22 17:14~17:17 KST, 소요 3분 38초. 결과: `BUILD SUCCESSFUL`.

```powershell
.\gradlew.bat :core:data:testFakeDebugUnitTest --tests '*RunTrackingSupplementTest*' :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :core:domain:ktlintCheck :core:data:ktlintCheck :core:fixtures:ktlintCheck :feature:fatigue:ktlintCheck :app:assembleFakeDebug --max-workers=2 --continue --console=plain
```

- domain 1,297개, fixtures 334개, fatigue 22개, Room 저장소 테스트 8개: 총 1,661개 통과, 실패·오류 0개.
- 수정한 4개 모듈의 ktlint와 휴대폰 FakeDebug APK 빌드(Hilt 연결 포함) 통과. 이번 수정 뒤 전체 lint·워치 빌드·전체 CI 테스트를 다시 실행하지는 않았다.
- 로컬 로그: `%TEMP%\learnrun-us2-race-red.log`, `%TEMP%\learnrun-us2-race-green.log`.
- 아래 초기 US2 검증에서 발견한 결과 화면 이미지 테스트 2개 실패는 이번 수정 대상이 아니다.

## US2 검증 (2026-10-22)

- 브랜치: `008-fatigue-detection/u2`
- 검증 커밋: `94de50a8` (당시 최신 `origin/dev` `18865710` merge 포함)
- 환경: Windows, JDK 21, Gradle Wrapper. 실행 위치는 `android/`다.
- 기준: `tasks.md` Phase 4의 Independent Test·Checkpoint, `quickstart.md`의 US2 코칭 표.
- 결론: US2 관련 테스트·앱/워치 FakeDebug 빌드·전체 lint·ktlint는 통과했다. 전체 단위 테스트 실행은 결과 화면 이미지 테스트 2개 실패로 통과하지 못했다.

### 전체 검사

```powershell
.\gradlew.bat lint ktlintCheck :core:domain:test :core:fixtures:test testFakeDebugUnitTest testDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug --console=plain
```

- 실행: 2026-10-22 16:20~16:34 KST, 소요 14분 3초.
- 결과: 실패. `:feature:report:testDebugUnitTest` 171개 중 169개 통과, 2개 실패.
- 실패한 `CardImageTest`:
  - `공유는 cacheDir 복사본을 FileProvider URI로 ACTION_SEND chooser에 넘긴다`: `FileProvider`가 Windows 임시 폴더의 공유 파일을 포함하는 root를 찾지 못했다.
  - `사진을 다시 그린 결과 PNG에는 EXIF와 좌표 문자열이 없다`: `CardPhotoDecoder.decode`가 null을 반환했다.
- 해당 이미지 구현과 테스트는 `origin/dev`와 같다. US2 변경에는 포함되지 않는다. 기준 브랜치만 따로 실행하지는 않았으므로, 실패 원인이 Windows 환경 때문인지는 확정하지 않았다.
- 로컬 로그: `%TEMP%\learnrun-us2-validation.log`.

### US2 및 빌드·정적 분석 확인

전체 실행에서 실패한 결과 화면 테스트를 제외하고 아래 명령으로 남은 검사를 완료했다. 테스트를 건너뛰어 전체 CI가 통과했다고 보지는 않는다.

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug lint ktlintCheck --max-workers=2 --continue --console=plain
```

- 실행: 2026-10-22 16:35~16:41 KST, 소요 6분 14초.
- 결과: `BUILD SUCCESSFUL`.

| 대상 | 테스트 수 | 실패·오류 | 결과 |
| --- | ---: | ---: | --- |
| `:core:domain:test` | 1,274 | 0 | 통과 |
| `:core:fixtures:test` | 334 | 0 | 통과 |
| `:feature:fatigue:testDebugUnitTest` | 21 | 0 | 통과 |
| 합계 | 1,629 | 0 | 건너뛴 테스트 0개 |
| `:app:assembleFakeDebug` | 해당 없음 | 해당 없음 | 통과, Hilt 연결 포함 |
| `:wear:assembleFakeDebug` | 해당 없음 | 해당 없음 | 통과 |
| `lint`, `ktlintCheck` | 해당 없음 | 해당 없음 | 통과 |

- US2 핵심 테스트: `CoachingPolicyTest` 10개, `FatigueSessionTest` 7개, `FatigueSpeechLatencyTest` 2개 모두 통과.
- APK: `android/app/build/outputs/apk/fake/debug/app-fake-debug.apk`, `android/wear/build/outputs/apk/fake/debug/wear-fake-debug.apk`.
- 로컬 로그: `%TEMP%\learnrun-us2-validation-focused.log`.
- AGP·Gradle 사용 중단 예정 API 경고는 있었으나 빌드 실패는 없었다.

### 최신 dev 추가 반영 뒤 재검증

- 검증 커밋: `406a786d`, 반영한 `origin/dev`: `1ad73b94`.
- 앞선 검증 중 dev에 결과 차트 코드와 공통 코드 변경이 들어와 merge한 뒤, 영향받은 공통 모듈과 APK를 다시 확인했다.
- 실행: 2026-10-22 16:42~16:48 KST, 소요 5분 41초. 결과는 `BUILD SUCCESSFUL`.

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug :core:domain:lint :core:domain:ktlintCheck --max-workers=2 --continue --console=plain
```

- domain 1,297개, fixtures 334개, fatigue 21개: 총 1,652개 통과, 실패·오류·건너뜀 0개.
- 휴대폰·워치 FakeDebug APK 재빌드와 domain lint·ktlint 모두 통과.
- 전체 모듈 lint·ktlint 통과 기록은 위의 16:35~16:41 실행 결과이며, 추가 merge 뒤에는 변경된 domain 모듈의 정적 분석을 다시 실행했다.
- 로컬 로그: `%TEMP%\learnrun-us2-validation-latest.log`.

### 검증 범위와 남은 항목

- 코칭 정책의 원인별 문구, 우선순위, 90초 간격, 같은 문구 3회 상한, 걷기 권유·멈춤 안내, 음성 비활성·만료 처리를 자동 테스트로 확인했다.
- 세션의 신호 이벤트·저장·안내 요청·메트로놈 요청과 종료 시 구독 정리를 확인했다.
- SC-002는 휴대폰 시나리오 6종에서 fake 재생 지연 0~8초일 때 신호 판정부터 발화까지 10초 이내, 같은 문구 발화 간격 90초 이상인지 확인했다. 지연 12초의 만료 처리도 통과했다.
- quickstart의 US3 심박 fixture를 포함한 SC-002 전체 검증은 아직 하지 않았다. `FatigueSpeechLatencyTest`에 명시된 대로 US3 구현 때 심박 표본을 추가해야 한다.
- 006 실제 음성 출력·실기기·013 워치 심박 연동은 이번 검증에 포함하지 않았다. fake 기반 US2 검증과 APK 빌드를 완료한 것이며 실제 음성 재생을 기기에서 확인한 것은 아니다.
- 결과 화면 이미지 테스트 2개 실패는 별도 확인이 필요하다.
- 이번 기록은 US2 범위다. US3·US4·최종 통합 검증과 라벨 평가가 남아 있어 T065 등 미완료 체크박스는 변경하지 않았다.
