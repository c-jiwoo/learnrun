# 013 여정 연동 검증

- 확인일: 2026-11-07
- 브랜치: `013-galaxy-watch/u6`
- 기준: 006 머지 커밋 `ab26afd6414fb8cfb0aedf2972c8b3d5b2bb9cdf`
- 범위: T054~T061, Jira `S15P31E104-484`. 004 실제 여정 선택·009 새 판정 구현을 기다리지 않고 준비값 표본으로 검증했다.
- 환경: Windows, Gradle JVM 25. `adb devices -l`의 연결 기기 목록은 비어 있었다.

| 검증 | 결과 |
| --- | --- |
| `core:domain` 워치 테스트 | 85건 통과 |
| `core:fixtures` 워치 테스트 | 23건 통과 |
| `core:data` 워치 테스트 | 181건 통과. 준비 파일 보관 Robolectric 테스트 포함 |
| `wear` 전체 단위 테스트 | 리뷰 수정 후 195건 통과 |
| `app` 실제 여정 준비·전송 통합 테스트 | 1건 통과 |
| 합계 | 485건, 실패·오류·생략 0건. 리뷰 수정 후 wear 195건을 다시 실행했고 나머지는 아래 dev 통합 검증 결과 |
| `core:domain`·`core:data`·`wear` ktlint | 통과. `core:data`는 마지막 테스트 줄바꿈 수정 후 재검사 |
| `core:data:lintFakeDebug`·`wear:lintFakeDebug` | 오류 0건. 경고 각각 23건·11건 |
| `wear:assembleFakeDebug` | 통과. `android/wear/build/outputs/apk/fake/debug/wear-fake-debug.apk` 생성 |

검증 내용:

- 준비 전달과 파일 재로딩에서 `journeyId`·`journeyKind`·`stageRuleVersion`, 늘리기의 시간·거리, 줄이기의 거리·목표 기록을 보존한다. 필드 없는 이전 payload는 null로 읽고, 잘못된 종류나 요청·준비 완료 값의 여정 불일치는 거절한다. 매핑 추가 전에는 새 준비값 테스트 3건이 실패하는 것을 확인했다.
- 워치도 006 `ContinuousMovingTracker`·`CompletionEvaluator`에 준비 완료 snapshot의 여정을 넘긴다. 늘리기는 거리를 먼저 채워도 고정 시간을 채워야 완료하고, 줄이기는 총 거리, 거리 버티기는 최장 연속 거리로 완료한다.
- 거리 버티기의 정상 완료와 완료 시각 유지, 직접 일시정지·신호 대기 전후 구간 분리, 멈춤 지연 중 GPS 잡음 제외, 목표를 처음 넘긴 마지막 위치 직후 종료·일시정지, 속도 결측 표본 만료와 정상 속도 복귀를 재생했다. 속도 값은 기존 2초 신선도 기준을 사용하고, 속도를 확인할 수 없으면 각 보류 표본을 5초 뒤 폐기한다.
- 체크포인트에 현재·최장 연속 거리를 선택 필드로 저장한다. 새 저장소 인스턴스에서 다시 읽기, 필드 없는 이전 파일 읽기, 앱 공백 뒤 현재 구간 초기화와 최장값 보존을 확인했다. Room·서버 schema 버전은 바꾸지 않았다.
- 최장 연속 거리는 기존 001 `TrackingDto`·기록 조각 전송·`RunRepository.finish` 경로로 보존된다. 중복 전송 필드를 만들지 않았다. 늘리기 기록 수신 뒤에는 report가 비어 있고 기존 009 후처리 콜백이 호출되는 것을 확인했다. 009 T117·T126의 고정 시간 안 거리 계산·한 번만 실행·결과 UI까지 완료했다는 뜻은 아니다.
- 화면은 늘리기의 남은 시간과 남은 거리를 함께 보이고, 거리 버티기의 진행 링은 현재 구간으로 계산한다. 기존 프레임·워치 토큰을 재사용했으며 작은·큰 원형 화면의 여정 3종 Preview 6개를 추가했다. Figma MCP가 없어 사용자 승인에 따라 기존 화면·DESIGN.md·spec을 기준으로 진행했다. Preview 소스 컴파일과 표시 조건·진행률 테스트를 수행했으며 픽셀 대조는 하지 않았다.

재현 명령(작업 디렉터리 `android/`):

```powershell
.\gradlew.bat :core:domain:test --tests '*watch*' :core:fixtures:test --tests '*watch*' :core:data:testFakeDebugUnitTest --tests '*watch*' :wear:testFakeDebugUnitTest :core:domain:ktlintCheck :core:data:ktlintCheck :wear:ktlintCheck :core:data:lintFakeDebug :wear:lintFakeDebug :wear:assembleFakeDebug --continue --console=plain
.\gradlew.bat :core:data:ktlintCheck --console=plain
```

첫 실행은 테스트·lint·APK 생성이 통과했지만 마지막에 추가한 테스트의 ktlint 줄바꿈 검사에서 실패했다. 동작 변경 없이 줄바꿈을 고치고 두 번째 명령으로 해당 검사를 다시 확인했다.

남은 확인:

- T048: 갤럭시 워치 실기기 연결·지연·단절 복구·400m 트랙·배터리·전송 유실 측정. 이번에는 실행하지 않았다.
- 004가 실제 생성한 여정으로 005 준비 → WATCH 전송·달리기 → 휴대폰 수신 → 009 결과·004 승급까지 통합 확인한다. 003이 담당하는 측정 흐름은 수정하지 않았다.
- 프로세스 종료 시 마지막 성공한 저장 이후 진행분(기본 주기 10초)과 미확정 보류 거리는 복구되지 않을 수 있다. 속도 결측 중 보류는 정상 tick 기준 최근 최대 5초지만, 저장 실패·프로세스 정지 시 전체 복구 손실 범위가 더 길 수 있다. 실제 거리 오차와 배터리 기준은 실기기 확인 전까지 통과로 보지 않는다.
- 체크리스트는 `requirements.md` 16/16 통과했고 마커를 수정하지 않았다. `.specify/extensions.yml`이 없어 사전·사후 확장 hook은 없다. 기존 ignore 설정을 확인했으며 새 빌드 도구·의존성·Docker context는 추가하지 않았다.

## MR 전 최신 dev 통합 확인

- `origin/dev`의 `2ec96f560`(004 머지)을 `git merge`로 합쳤다. 겹친 `docs/design/screens.md`는 자동 병합됐고 두 spec의 기록이 함께 남았다.
- 당시 워치 관련 483건을 다시 확인하고, `app`의 `WatchPrepIntegrationTest` 1건을 더해 총 484건이 통과했다(실패·오류·생략 0건). 이 통합 테스트는 실제 004 목표 변경 여정 적용·Room 준비 → 005 WATCH 전달 → 013 codec·영구 보관·ACK를 확인한다. 무선 통신만 대역이며 실기기·009 결과와 승급까지의 전체 흐름은 검증하지 않았다.
- 관련 세 모듈 ktlint, data·wear lint, 워치 APK 빌드도 같은 병합 상태에서 통과했다.

```powershell
.\gradlew.bat :core:domain:test --tests '*watch*' :core:fixtures:test --tests '*watch*' :core:data:testFakeDebugUnitTest --tests '*watch*' :wear:testFakeDebugUnitTest :app:testFakeDebugUnitTest --tests '*WatchPrepIntegrationTest' :core:domain:ktlintCheck :core:data:ktlintCheck :wear:ktlintCheck :core:data:lintFakeDebug :wear:lintFakeDebug :wear:assembleFakeDebug --continue --console=plain
```

## MR !470 리뷰 반영

- 최초 리뷰는 필수 0건·권장 1건이었다. 일시정지·재개 내부에서 `tick()` 반환값을 버려 `goalAnnouncementPending`이 소비되는 경계를 테스트로 재현했다. 목표를 처음 넘긴 위치 직후 일시정지하고 외부 tick을 호출하면 수정 전에는 `goalReached=false`여서 실패했다.
- 시간·거리·센서 갱신을 `advance()`로 분리했다. 일시정지·재개·종료는 이 함수만 호출하며, 외부 `tick()`만 페이스 안내를 계산하고 목표 도달 플래그를 한 번 소비한다. 테스트는 일시정지 유지와 즉시 재개 양쪽에서 첫 외부 tick의 true·다음 tick의 false, 완료 기록·최초 완료 시각 보존을 확인한다.
- 수정 후 wear 전체 195건, ktlint·lint·APK 빌드가 모두 통과했다. 확인한 것은 `TickResult`의 단발 반환이며 실기기 알림 측정은 T048에 남아 있다.

```powershell
.\gradlew.bat :wear:testFakeDebugUnitTest :wear:ktlintCheck :wear:lintFakeDebug :wear:assembleFakeDebug --continue --console=plain
```
