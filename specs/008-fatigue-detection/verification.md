> 과거 검증 이력: 아래 결과는 당시 구현 기준이다. 2026-11-05 인터벌 제거 이후의 요구사항이나 제거 완료 증거로 쓰지 않는다. 현재 기준은 각 spec.md를 따른다.

# 008 검증 기록

## docs: T063·T064 경로와 T065 라벨 평가 상태 정정 (2026-10-23)

- 리뷰: tasks.md의 T063·T064가 실제 위치(app)와 다른 `feature/fatigue` 경로를 적고 있었고, T065는 라벨 평가가 SKIPPED인데 남은 일이 표시되지 않았다.
- T063·T064 경로를 `android/app/src/test/kotlin/com/learnrun/app/fatigue/`로 고치고, feature 모듈끼리 참조할 수 없어 app에 둔다는 이유와 실행 명령 `:app:testFakeDebugUnitTest`를 적었다.
- T065에 "라벨 평가 SKIPPED, SC-001 통과 아님, T061 완료 뒤 다시 돌려 기록 갱신"을 적었다. 완료 표시는 규칙대로 되돌리지 않았다.
- 확인: `:app:testFakeDebugUnitTest --tests "com.learnrun.app.fatigue.*"` → `TrackingIntegrationTest` 3개, `FatigueSignalFeedIntegrationTest` 2개 통과.

## chore: Phase 7 MR 준비 — 최신 dev 병합 후 재검증 (2026-10-23)

- `origin/dev`가 `29bfc2fd`(013 워치 실시간 연동)로 바뀌어 Bug·Phase 7 두 브랜치에 각각 merge했다. 충돌은 없었다.
- 2026-10-23 17:13~17:17 KST, JDK 21.0.11. 아래 명령 `BUILD SUCCESSFUL`(3분 55초).
- 실제 피로 연동 5개·워치 관련 7개·Room 종료 저장 12개가 모두 통과했다. domain·app ktlint, fatigue lint, FakeDebug APK 빌드도 통과했다.

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :app:testFakeDebugUnitTest --tests '*com.learnrun.app.fatigue.*' --tests '*com.learnrun.app.watch.*' :core:data:testFakeDebugUnitTest --tests '*RunRepositoryImplTest' :core:domain:checkCoachPhrases :core:domain:ktlintCheck :app:ktlintCheck :feature:fatigue:lintDebug :app:assembleFakeDebug --continue --console=plain --max-workers=2
```

| 검사 | 전체 | 통과 | 실패 | 건너뜀 |
| --- | ---: | ---: | ---: | ---: |
| domain | 1423 | 1422 | 0 | 1 |
| fixtures | 335 | 335 | 0 | 0 |
| fatigue | 44 | 44 | 0 | 0 |
| app | 12 | 12 | 0 | 0 |
| room | 12 | 12 | 0 | 0 |
| 합계 | 1826 | 1825 | 0 | 1 |

- 건너뜀은 자료 없는 T061 정확도 평가 1개다. Phase 7 MR은 Draft로 유지하고 Bug MR은 Ready로 올린다. Jenkins 결과는 MR 생성 뒤 별도로 확인한다.
- 이전 검증 기록과 같은 범위 제한을 적용한다. 팀 라벨 정확도, 기존 report 카드 이미지 실패 2건 해결, 실제 기기 TTS·워치·배터리 실측을 통과했다고 처리하지 않는다.
- 로그 `%TEMP%\learnrun-p7-pre-mr.log`, 전체 XML·집계·성능 CSV `%TEMP%\learnrun-p7-pre-mr-results`.

## test: Phase 7 마무리 검증 — S15P31E104-197 (2026-10-23)

**상태: T060·T062·T063·T064·T065 완료, T061 정확도 평가는 자료 미확보로 미완료. Phase 7 전체 완료를 뜻하지 않는다.**

- 브랜치 `008-fatigue-detection/p7`, 시작 기준 `origin/dev` `301a98c6`(US4 MR !166 merge 포함).
- requirements 체크리스트 16/16 통과. `.specify/extensions.yml`이 없어 전후 실행 hook은 없다.
- T060: 피로 음성 5개·화면 템플릿 11개가 실제 코치 규칙을 통과하고 전체 registry에 등록돼 있는지 확인했다.
- T061: 팀 라벨 40개를 읽어 실제 엔진을 재생하고 기록별 FATIGUE 유무·재현율·거짓 신호율 CSV를 쓰는 평가 테스트와 입력 설명을 준비했다.
  자료가 없으면 SKIPPED, 자료 수·양성/음성 구성 오류나 기준 미달은 실패한다. 합성 fixture를 독립 라벨로 대신하지 않았다.
  팀 라벨 기록이 없어 재현율 ≥80%·거짓 신호율 ≤10%는 아직 검증하지 못했다.
- T062: 일반 러닝·120분 FAST 구간 각각 1,440 tick. 평균 **0.032583ms / 0.011527ms**, 레인별 최근 창 최대 **11개**(10분 경계 창 포함).
  프레임 변환과 준비 실행은 시간 측정에서 제외했고, `step`의 `MinutePaceSeries` 호출은 포함했다. JVM 측정이며 기기 배터리·TTS 실측은 하지 않았다.
- T063·T064: feature 간 의존을 추가하지 않도록 실제 연동 테스트를 `android/app/src/test/kotlin/com/learnrun/app/fatigue/`에 뒀다.
  실제 006 RunEngine·RunEngineRunner·ActiveRunSessionHolder·VoiceGuidanceQueue·MetronomeController,
  실제 007 IntervalPolicy·IntervalSegmentsTracker, 실제 008 FatigueSession·FatigueSignalFeed·FatigueFinalizerImpl,
  실제 009 FinalizeRunResultUseCase·ReportJudgementEngine·RecommendationPolicy를 연결했다.
  센서·오디오 출력·저장소만 fixture다. 실제 Room 종료 저장은 별도 12개 테스트로 확인했다.
- 처음 실행에서는 종료 직전 저장된 피로·과강도 신호가 종료 후 사라지는 **실제 연동 2개 실패**를 발견했다.
  승인받아 Bug S15P31E104-259를 생성했고, 별도 브랜치의 수정 커밋 `2d951116`을 Phase 7에 merge해 재검증했다.
  수정 후 실제 연동 **5개 모두 통과**: 1Hz 입력 → 신호·메트로놈·음성 로그, 첫 1km 과강도 문구와 신호 id 보존,
  전환 → 피로 → 페이스 큐 순서, 007 열림·닫힘 이벤트 id당 1회 조정, 009 GAP → 008 마감 → 결과 → 단계 판정 및 저장 신호의 추천 억제.

### 실행 결과

2026-10-23 17:03~17:05 KST, Windows/JDK 21.0.11, max-workers=2. 아래 명령은 quickstart의 domain·fixtures·fatigue 검증 전체를 포함하며 app 실제 연동을 추가한다.

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :app:testFakeDebugUnitTest --tests '*com.learnrun.app.fatigue.*' :core:domain:checkCoachPhrases :core:domain:ktlintCheck :app:ktlintCheck :feature:fatigue:lintDebug :app:assembleFakeDebug --continue --console=plain --max-workers=2
```

| 검사 | 전체 | 통과 | 실패 | 건너뜀 |
| --- | ---: | ---: | ---: | ---: |
| core:domain | 1,392 | 1,391 | 0 | 1(팀 라벨 없음) |
| core:fixtures | 335 | 335 | 0 | 0 |
| feature:fatigue | 44 | 44 | 0 | 0 |
| app 실제 연동 | 5 | 5 | 0 | 0 |
| Room RunRepositoryImplTest(별도 Bug 검증) | 12 | 12 | 0 | 0 |
| 합계 | 1,788 | 1,787 | 0 | 1 |

- 전체 명령 `BUILD SUCCESSFUL`(2분 6초). domain·app ktlint, fatigue lint, FakeDebug APK 빌드 통과.
- 전체 문구 70개 검사: 오류 0개, 기존 `assessment.start`·`split.km`의 길이 경고 2개. 008 문구 16개는 경고도 0개이며 다른 문구의 TTS 실측은 이번 범위에 포함하지 않았다.
- Bug 별도 명령의 data lint와 domain·fixtures·data ktlint도 통과했다.
- quickstart 라벨 명령도 2026-10-23 17:06 KST 별도 실행했다.

```powershell
.\gradlew.bat :core:domain:test --tests '*FatigueLabeledEvaluationTest*' --console=plain --max-workers=2
```

결과: 테스트 1개 **SKIPPED**, 실패 0개. `BUILD SUCCESSFUL`(15초)이지만 SC-001 통과가 아니다.
`core/domain/build/reports/fatigue/labeled.csv`에는 `NOT_EVALUATED: 팀 라벨 기록 40개 없음`이 기록된다.
자료가 준비되면 `core/fixtures/src/test/resources/fatigue/labeled/README.md` 형식에 맞춰 실행하고 T061을 마무리해야 한다.

### quickstart와 다른 점·확인 범위

- quickstart US1~US4의 기존 회귀 검사는 domain·fixtures·fatigue 전체 테스트에 포함했다. 기존 표의 미판정·심박 보충·복원·코칭 검사도 통과했다.
- T063·T064의 실제 테스트 위치는 task에 적힌 feature/fatigue 대신 app이다. feature 모듈끼리 참조할 수 없다는 plan의 의존 규칙을 지킨다.
- SC-001 실제 정확도 수치는 자료 미확보로 없다. 실제 기기 TTS·워치·배터리 실측 수치도 만들지 않았다.
- 과거 US4 전체 검사에서 확인한 report 카드 이미지 실패 2개는 이번 실행 대상에 포함하지 않았다. 이 기록의 성공은 해당 실패 해결을 뜻하지 않는다.
- 로그: `%TEMP%\learnrun-p7-validation.log`(수정 전), `%TEMP%\learnrun-p7-validation-green.log`(수정 후), `%TEMP%\learnrun-p7-labels.log`.
  전체 실행 XML·집계·성능 CSV는 `%TEMP%\learnrun-p7-green-results`에 보관했다. 별도 라벨 실행은 domain XML을 덮어쓰므로 전체 수치는 이 스냅샷으로 확인한다.

## fix: 종료 저장에서 피로 신호 보존 — S15P31E104-259 (2026-10-23)

- Phase 7 T063 실제 연동에서 발견했다. 008이 신호를 저장하고 음성을 재생한 뒤 006을 종료하면 `TrackingResult`의 빈 `fatigueSignals`가 저장된 신호를 덮어썼다. 피로·과강도 실제 연동 2개와 Room 저장소 회귀 2개에서 수정 전 실패를 확인했다.
- [Bug S15P31E104-259](https://ssafy.atlassian.net/browse/S15P31E104-259)를 피로 감지 Epic S15P31E104-190 아래에 등록했다(생성자 담당, 1포인트). 별도 브랜치 `fix/S15P31E104-259`에서 수정했다.
- Room의 기존 종료 저장 트랜잭션에서 종료 snapshot과 최신 저장 신호를 id로 합친다. 같은 id는 저장된 008 신호를 우선해 발화·종료 상태를 보존하고, snapshot에만 있는 다른 id도 유지한다. 종료 시간·거리 등 수치는 006 종료 snapshot 값을 쓴다. fixture 저장소도 같은 규칙을 따른다.
- 2026-10-23 17:00 KST 재검증: Room `RunRepositoryImplTest` 12개와 fixtures 전체 335개 통과. 신호 없는 종료 snapshot, 동일 id의 오래된 값, 다른 id 추가, 기존 완료 이벤트·롤백 경로를 확인했다.

```powershell
.\gradlew.bat :core:domain:ktlintFormat :core:fixtures:ktlintFormat :core:data:ktlintFormat :core:fixtures:test :core:data:testFakeDebugUnitTest --tests '*RunRepositoryImplTest' :core:data:lintFakeDebug :core:data:ktlintCheck :core:domain:ktlintCheck :core:fixtures:ktlintCheck --continue --console=plain --max-workers=2
```

- data lint와 domain·fixtures·data ktlint도 통과했다. 전체 명령 `BUILD SUCCESSFUL`(3분 31초).

- 로그: `%TEMP%\learnrun-259-red.log`, `%TEMP%\learnrun-259-green.log`. 수정 전 Room 실패 XML은 `%TEMP%\learnrun-259-red-results`에 보관했다. Phase 7 전체 재검증 결과는 이 파일의 Phase 7 마무리 검증 항목에 기록했다.

## fix: 고칠 점 시작 시각 전달·SC-004 누락 검출 (2026-10-23)

- MR !166 리뷰 2건을 반영했다. `ImprovementHintProvider`와 고칠 점 매퍼에 시작 시각을 필수 인자로 추가하고, 009 판정 엔진이 받은 `startedAt`을 그대로 넘긴다. `RunRecord` 경로는 실제 `run.startedAt`을 쓰며 매퍼 안의 `endedAt - elapsedMs` 역산을 제거했다.
- 일시정지 60초가 있는 표본에서 `elapsedMs`가 실제 경과 시간보다 60초 적거나 같은 경우·60초 많은 경우를 확인한다. 세 입력 모두 `RunRecord.validate()`를 통과하며 섹션과 고칠 점은 15분으로 일치한다. 009 실제 바인딩을 거친 `Report.improvement.numbers.startedMinute`도 15인지 검사한다.
- 수정 전 새 회귀 테스트가 `expected: 15, actual: 14`로 실패했다. 수정 뒤 매퍼 17개·숫자 2개·009 바인딩 2개, 총 21개가 통과했다.
- SC-004 표본별 기대 원인을 고정했다. 케이던스 하락 표본은 두 케이던스 키 존재와 비어 있지 않은 비교 표본을 먼저 검사한다. 케이던스 없는 페이스 저하 표본은 두 키가 없는지 검사하고 페이스를 비교한다. 키가 없다고 비교를 건너뛰지 않는다.
- 누락 주입 검사: SC-004 검사 복사본에서 `baselineCadenceSpm`·`laterCadenceSpm`을 각각 제거하자 두 검사가 각각 해당 키의 `누락` assertion으로 예상대로 실패했다. 임시 검사는 삭제했고 원본 21개를 다시 실행해 `BUILD SUCCESSFUL`(12초)을 확인했다.

```powershell
.\gradlew.bat :core:domain:ktlintFormat :feature:report:ktlintFormat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :feature:report:testDebugUnitTest :core:domain:ktlintCheck :feature:report:ktlintCheck :core:domain:lint :feature:report:lintDebug :app:assembleFakeDebug --continue --console=plain --max-workers=2
```

- domain 1,389개·fixtures 334개·fatigue 44개 통과. report 177개 중 175개 통과·기존 카드 이미지 2개 실패. 합계 1,944개 중 1,942개 통과·2개 실패, 오류·건너뜀 0개다.
- domain·report lint·ktlint와 FakeDebug APK 빌드는 통과했다. 전체 명령은 기존 FileProvider root 탐색·사진 decoder null 실패 때문에 `BUILD FAILED`(4분 28초)다. 실패 2건을 통과로 처리하지 않는다.
- 최종 확인: `:core:domain:test --tests '*FatigueSection*Test' :feature:report:testDebugUnitTest --tests '*FatigueSectionBindingTest' --console=plain --max-workers=2`.
- 로그: `%TEMP%\learnrun-us4-review-clock-red.log`, `%TEMP%\learnrun-us4-review-fix-validation.log`, `%TEMP%\learnrun-us4-review-missing-keys.log`, `%TEMP%\learnrun-us4-review-fix-green.log`. 전체 검사 XML과 누락 주입 검사는 `%TEMP%\learnrun-us4-review-fix-results`에 보관했다.

## test: US4 결과 섹션·고칠 점 구현 검증 (2026-10-23)

- Phase 6, S008-U4, Jira `S15P31E104-196`, T055~T059를 구현했다. 기반 브랜치는 US3가 merge된 `dev` `3c6cf2d9`다.
- 008 결과 모델을 원본으로 만들고 009 임시 모델은 typealias로 연결했다. 매퍼는 저장된 신호·판정·제외 구간만 읽는다. 첫 FATIGUE, 없으면 첫 OVERLOAD를 고르고 문구와 고칠 점 숫자는 같은 evidence를 쓴다. 숫자는 원래 정밀도를 유지하며 표시만 반올림한다.
- 미판정·대기는 신호와 고칠 점을 숨긴다. 심박 시계열이 없으면 심박 항목을 만들지 않으며, 비교 불가 심박을 안정적이었다고 표시하지 않는다. 009 결과 섹션 바인딩과 판정 엔진의 고칠 점 입력을 실제 매퍼로 연결했다. 화면 배치는 변경하지 않았다.
- 추가 테스트 20개가 통과했다: 섹션 매퍼 16개, SC-004 시계열 재계산·표시 반올림 2개, SCREEN 수치 괄호 문구 검사 1개, 009 섹션·고칠 점 바인딩 1개. 원시 표본을 지워도 저장된 근거 표시가 바뀌지 않는지, 겹친 일시정지·멈춤을 한 번만 빼는지도 확인했다.
- GAP 없는 3분 저하 표본은 기존 4분 지속 기준상 신호가 없는 것이 정상이다. 숫자 재계산 검증에는 신호가 발생하는 5분 저하 표본을 사용했다.

```powershell
.\gradlew.bat :core:domain:ktlintFormat :feature:report:ktlintFormat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :feature:report:testDebugUnitTest :core:domain:checkCoachPhrases :core:domain:ktlintCheck :feature:report:ktlintCheck :core:domain:lint :feature:report:lintDebug :app:assembleFakeDebug --continue --console=plain --max-workers=2
```

| 검사 | 결과 |
| --- | --- |
| core:domain | 1,381개 통과 |
| core:fixtures | 334개 통과 |
| feature:fatigue | 44개 통과 |
| feature:report | 176개 중 174개 통과·기존 2개 실패 |
| 합계 | 1,935개 중 1,933개 통과·2개 실패, 오류·건너뜀 0개 |
| 코치 문구 | 전체 70개, 위반 0건, 기존 VOICE 길이 경고 2건(`assessment.start`, `split.km`) |
| domain·report ktlint / lint | 통과 |
| 휴대폰 FakeDebug APK | 빌드 통과 |

- 명령 전체는 기존 `CardImageTest` 2건 때문에 `BUILD FAILED`(4분 57초)다. FileProvider가 Windows 임시 파일을 포함하는 root를 찾지 못한 오류와 사진 decoder의 null 반환 오류이며 US3 검증 기록과 같다. 해당 구현·테스트는 이번 US4에서 변경하지 않았다. 원인이 Windows에만 있는지는 확정하지 않았으며 통과로 처리하지 않는다.
- 로그: `%TEMP%\learnrun-us4-validation.log`. 테스트 XML은 각 모듈의 `build/test-results/`에 있다. APK: `android/app/build/outputs/apk/fake/debug/app-fake-debug.apk`.
- 009 연결은 바인딩 테스트와 앱 Hilt 빌드로 확인했다. 실기기 결과 화면 조작·실제 워치 입력·TTS 실측·원격 CI는 이 검증에 포함하지 않았다. Phase 7의 별도 연동·성능·라벨 평가는 완료로 표시하지 않는다.

## fix: 시작 확인이 페이지 읽기 실패로 끊기면 커서부터 이어 확인 (2026-10-23)

- 리뷰: 시작 확인이 페이지를 읽다 예외가 나면 확인 전체가 멈추고, 읽지 못한 페이지의 기록은 다음 실행까지 복구되지 않았다. 알림을 놓친 기록에게는 시작 확인이 유일한 복구 경로라 수정했다.
- 마지막으로 끝낸 페이지의 시작 시각·id를 커서로 기억하고, 실패하면 30초 뒤 그 지점부터 이어 읽는다. 모두 읽으면 커서를 지운다.
- 같은 리뷰의 "보충 재계산이 DRIFT 신호를 추가·제거하지 않음"은 앞선 수정(36816e10, 계약 2.2.0)에서 이미 반영돼 있음을 확인했다. 보충 때 DRIFT 추가·제거 테스트(`HeartRateBackfillListenerTest`, `RunTrackingSupplementTest`)가 통과한다.
- 테스트: 두 번째 페이지 읽기가 한 번 실패하는 저장소로 51개 기록이 30초 뒤 모두 확인되고 첫 페이지는 다시 읽지 않는지 확인. `HeartRateBackfillListenerTest` 8개 통과.

## fix: 심박 보충 복구를 시작 때 한 번·실패 기록 재시도로 축소 (2026-10-23)

- 30초마다 종료 기록 전체를 다시 계산하던 복구 방식을 바꿨다. 리뷰 ①(시작 때 복구 경로)·⑥(재시도 소진 뒤 복구)이 요구한 것은 복구와 재시도였고 주기적 전체 재계산은 아니었다. 기록이 쌓이면 바뀐 것이 없어도 30초마다 모두 계산해 배터리를 쓰게 된다.
- 이제 앱 시작 때 한 번 모든 페이지를 확인하고, 그 뒤에는 알림이 온 기록만 계산한다. 계산·저장에 실패한 기록만 기억해 30초 뒤 다시 시도한다. 실행 중 큐 초과(64개)로 버려진 알림은 다음 실행 때 복구된다.
- 테스트: 알림 없는 시작 복구 뒤 주기 재계산이 없고 알림으로만 갱신되는지, 시작 뒤 10분 동안 기록을 다시 읽지 않는지 확인하는 테스트로 바꾸고 추가했다. 3회 충돌 뒤 30초 재시도·성공 뒤 중단 테스트는 그대로 통과한다. `HeartRateBackfillListenerTest` 7개 통과.

## fix: 심박 보충 복구·지연 입력·DRIFT 일관성 (2026-10-23)

- 리뷰 6건을 반영했다. 알림은 비차단 힌트로 바꾸고, DB에 저장된 종료 기록을 앱 시작·30초 주기로 확인한다. 50개씩 읽되 시작 시각이 같아도 id 커서로 모든 페이지를 확인한다. 프로세스 종료·큐 유실·로딩 실패·3회 충돌 소진은 다음 실행·확인 주기에 복구한다. 요약과 DRIFT가 같으면 저장·outbox 생성을 생략한다.
- 심박 요약과 DRIFT를 같은 트랜잭션으로 갱신한다. 드리프트가 생기면 신호를 추가·갱신하고 사라지면 제거한다. FATIGUE·OVERLOAD, 음성·진행 수치·비심박 판정 값은 유지한다. 미판정이면 DRIFT를 생성하지 않는다. 계약 2.2.0과 data-model에 처리 범위를 맞췄다.
- 실시간 공백은 마지막 신뢰 표본 시각으로 판단한다. 공백 때 이전 과강도 누적을 끊고, 이후 미신뢰 표본으로 열린 안전 안내는 같은 신호로 유지한다.
- 006은 수신 시각 대신 실제 측정 시각을 저장한다. 화면의 최근 5초 표시 기준과 별개로 최대 30초 지연 표본을 받아 008에 전달한다. 008은 최근 측정 시각으로 중복을 제거하고, 페이스 필터가 대기하는 동안 측정된 분에 심박을 배정한다. 중복 상태는 최근 30초, 창용 심박은 최근 2분만 보관한다.
- 회귀 테스트 13개 추가: 신뢰 공백·미신뢰 안전 안내 유지, 지연 표본 1회 집계·분 경계 배정, 앞/뒤 절반 유효 창 없음·반을 가르는 창 가중치, 알림 없는 시작·다음 주기 복구·DRIFT 제거, 3회 충돌 후 재시도·변경 없는 재저장 생략, 같은 시작 시각 51개 기록 페이지 처리, 006 지연 표본 측정 시각 보존, 알림 큐 초과 비차단, Room의 DRIFT 교체·제거와 실시간 신호 보존.
- 최신 `dev` `13a476f8`을 merge했고 006 계약 변경 이력 충돌을 양쪽 내용을 보존해 해결했다. 실제 013 발행 코드·워치 실기기·TTS/오디오 포커스는 여전히 미검증이다.
- 커밋 전 검사에서 2건이 실패해 추가로 고쳤다. ① 미신뢰 표본까지 모든 심박 입력이 30초 끊기면 미신뢰 표본으로 연 안전 안내 신호가 닫히지 않았다. 마지막 입력 시각으로 닫고, 끊기기 전 시각의 창이 페이스 필터로 늦게 도착해도 다시 열지 않는다. ② 같은 시작 시각 51개 페이지 테스트가 id만 바꿔 복사해 `start.runId` 검증에 모두 거절되고 있었다(0개 저장). runId를 함께 맞췄다.
- 실행 결과(2026-10-23): `:core:domain:test` 1,344개, `:core:fixtures:test` 334개, `:core:data:testFakeDebugUnitTest` 580개(2개 skip), `:feature:fatigue:testDebugUnitTest` 42개, `:feature:tracking:testDebugUnitTest` 110개 모두 통과. 관련 모듈 ktlint, `:core:domain:checkCoachPhrases`, `:app:assembleFakeDebug` 통과.

## fix: 미판정 기록의 드리프트 요약 차단 (2026-10-23)

- MR !144 리뷰에서 `evaluated=false`인데 `driftDetected=true`·디커플링 값이 저장되는 문제를 재현했다. 수정 전 심박 종료 계산 테스트 10개 중 짧은 워치 기록·심박 보충 검사 2개가 실패했다(각각 디커플링 약 9.64%·9.99%가 null 대신 남음).
- `HeartRateSummary.applyTo`에서 `evaluated=false`이면 `decouplingPct`·`driftDetected`를 null로 만든다. 최초 종료 계산과 `recomputeHeartRate`가 같은 경로를 쓰며, 이미 잘못 채워진 값도 보충 계산 때 비운다. 미판정 사유·판정 시각·기존 신호·음성 기록은 유지한다.
- FR-004·FR-029에 따라 미판정 기록에 드리프트 판정 결과를 남기지 않는다. FR-017·FR-028의 과강도 누적 시간은 유효 심박 창에서 측정한 상한 초과 이동 시간으로 유지한다. 심박 상한·출처도 유지하며, 이 측정값이 미판정 상태를 판정 완료로 바꾸지는 않는다. data-model 3절에 조건을 명시했다.
- 회귀 테스트 4개 추가: 짧은 워치 최초 계산과 기존 과강도 신호 보존, 페이스 없는 기록의 심박 통계, 두 미판정 사유의 보충 계산·오래된 드리프트 값 제거, 짧은 워치 기록의 보충 후 저장 상태.

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :core:domain:ktlintCheck :feature:fatigue:ktlintCheck :core:domain:lint :feature:fatigue:lintDebug --continue --console=plain --max-workers=2
```

- domain 1,326개·fixtures 334개·fatigue 39개: 총 1,699개 통과, 실패·오류·건너뜀 0개.
- domain·fatigue lint·ktlint도 통과했고 명령 전체는 `BUILD SUCCESSFUL`(3분 7초)로 끝났다.
- 로그: `%TEMP%\learnrun-us3-unevaluated-red.log`, `%TEMP%\learnrun-us3-unevaluated-green.log`.
- 이번 수정 뒤에는 영향받은 모듈의 검증을 실행했다. 아래 전체 Android 검사에서 나온 결과 화면 이미지 테스트 2건 실패가 해결됐다고 보지는 않으며, 로컬 전체 CI·APK 빌드는 반복하지 않았다.

## test: US3 MR 전 전체 Android 검증 (2026-10-23)

- 이후 `dev` `632a95ff`의 Jenkins 상태·댓글 재시도 및 실패 사유 댓글 기능도 merge했다. Jenkinsfile과 001 tasks만 바뀌었고 Android 코드·검사 명령은 같아 Android 검사를 반복하지 않았다. 실제 Jenkins 동작은 MR 생성 후 확인한다.
- MR 생성 직전 최신 `dev` `f703ff23`을 추가 반영했다. 차이는 `ObserveTodayRunPlanTest`의 월요일 Room 알림 대기 테스트 수정뿐이며 US3 구현 코드는 바뀌지 않았다. `:core:data:testFakeDebugUnitTest --tests '*ObserveTodayRunPlanTest'` 재검증은 30개 통과·실패/오류/건너뜀 0개, `BUILD SUCCESSFUL`(53초). 로그: `%TEMP%\learnrun-us3-mr-latest-dev.log`. 아래 전체 검사 수치는 이 추가 merge 전 실행 결과다.
- 검증 커밋: `6ab93ef3`, 포함된 `origin/dev`: `5fb8d808`. Windows·JDK 21에서 Jenkinsfile의 Android 검사와 같은 명령을 실행했다. 모든 결과를 모으기 위해 `--continue`, 메모리 사용을 제한하기 위해 `--max-workers=2`를 더했다.

```powershell
.\gradlew.bat lint ktlintCheck :core:domain:test :core:fixtures:test testFakeDebugUnitTest testDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug --continue --console=plain --max-workers=2
```

- 결과: `BUILD FAILED`, 7분 29초. 실패한 Gradle task는 `:feature:report:testDebugUnitTest` 하나다.
- JUnit XML 합계: 총 2,880개, 통과 2,876개, 실패 2개, 오류 0개, 건너뜀 2개. `feature:report`는 175개 중 173개 통과·2개 실패다.
- domain 1,323개, fixtures 334개, fatigue 38개, tracking 105개는 모두 통과했다. core:data 전체 575개 중 573개 통과·2개 건너뜀이며, US3 Room 저장소 테스트 9개도 포함된다.
- 전체 `lint`·`ktlintCheck`, 휴대폰·워치 `assembleFakeDebug`는 통과했다. 워치 단위 테스트 task는 테스트 소스가 없다(`NO-SOURCE`).
- 로그: `%TEMP%\learnrun-us3-ci-equivalent.log`. 결과 화면 보고서: `android/feature/report/build/reports/tests/testDebugUnitTest/index.html`.

### 실패한 검사

1. `CardImageTest`의 `공유는 cacheDir 복사본을 FileProvider URI로 ACTION_SEND chooser에 넘긴다`: `ShareLauncher.chooser`에서 FileProvider가 Windows 임시 cache 파일을 포함하는 configured root를 찾지 못해 `IllegalArgumentException`이 발생했다.
2. `CardImageTest`의 `사진을 다시 그린 결과 PNG에는 EXIF와 좌표 문자열이 없다`: `CardPhotoDecoder.decode` 결과가 null이라 `CardImageTest.kt:71`의 `requireNotNull`에서 실패했다.

두 구현·테스트는 이 US3 브랜치와 `origin/dev` 사이에 변경이 없다. US2 검증 기록에도 같은 두 실패가 남아 있다. 이번에는 기준 브랜치를 따로 실행하지 않았으므로 Windows가 근본 원인이라고 확정하지 않는다. 두 검사는 통과로 처리하지 않으며, 이 MR에서 수정하지 않았다.

### 건너뛴 검사

- `GoalSettingsRepositoryImplTest`의 `스테이지가 없으면 축·목표·주간 빈도를 바로 바꾼다`: 기존 `@Ignore`. 현재 주간 빈도가 있으면 스테이지 전에도 직접 PATCH를 `RESERVATION_REQUIRED`로 막는 정책 때문이다(001 T153).
- `RunCheckpointWriterTest`의 `1회 쓰기 p95는 50ms 이하다`: 기존 `@Ignore`. 증분 저장 전에는 누적 점 수에 따라 비용이 늘어 실기기 T082에서 확인하도록 되어 있다.

### 아직 검증하지 않은 항목

- 실제 013 발행 코드가 심박 보충 커밋 뒤 `HeartRateBackfillNotifications.notifyStored`를 호출하는 연결.
- 실기기 워치 센서 간격·안전 안내 임시 기준, 실제 TTS·오디오 포커스 동작.
- Jenkins 서버에서의 이번 MR 실행 결과. 위 결과는 로컬 Windows 검사 결과다.

## feat: US3 심박 과강도·드리프트 (2026-10-23)

- 범위: Phase 5, T045~T054, Jira `S15P31E104-195`. 브랜치 `008-fatigue-detection/u3`.
- `origin/dev` `5fb8d808`을 merge한 뒤 검증했다. 환경은 Windows, JDK 21(`ms-21.0.11`), Gradle Wrapper이며 실행 위치는 `android/`다.
- 과강도는 생년 상한을 반올림하고, 생년이 없으면 171bpm을 쓴다. 처음 3분을 제외하고 유효한 1분 창의 평균 심박을 보며, 페이스 기준 준비와 처음 1km 여부는 기다리지 않는다.
- 1분 3개 미만·30초 공백인 심박 창은 지속 판정에서 뺀다. 상한 초과 5분 또는 안전 안내 조건에서 멈춤 문구를 요청한다. 미신뢰 심박은 평균에서 제외하고 안전 안내 조건의 비율 계산에만 쓴다.
- 006은 실제 심박 측정 시각·신뢰 여부·출처를 전달한다. 화면의 마지막 값이 매초 유지돼도 같은 측정을 중복 집계하지 않는다. 최근 창이 정리돼도 열린 신호의 장시간 지속 근거는 계속 누적한다.
- 종료 때 이동 시간 앞·뒤 절반의 평균 심박/GAP 속도로 디커플링을 계산하고, 조건을 만족하면 결정적인 id의 `DRIFT`를 만든다. 워치 단독 기록은 재생해 신호를 저장하며 음성 기록을 만들지 않고 `liveEvaluated=false`로 남긴다.
- 심박 보충 알림은 요약의 심박 5개 필드만 원자적으로 갱신한다. 기존 신호·음성·진행 수치·판정 시각·report·judgement는 유지한다. 계산 중 표본이 바뀌면 최신 기록으로 다시 계산한다.

### 자동 검증

```powershell
.\gradlew.bat :core:domain:test :core:fixtures:test :feature:fatigue:testDebugUnitTest :feature:tracking:testDebugUnitTest :core:data:testFakeDebugUnitTest --tests '*RunTrackingSupplementTest' :core:domain:ktlintCheck :core:fixtures:ktlintCheck :feature:fatigue:ktlintCheck :core:data:ktlintCheck :feature:tracking:ktlintCheck :core:domain:lint :feature:fatigue:lintDebug :feature:tracking:lintDebug :app:assembleFakeDebug --continue --console=plain --max-workers=2
```

| 대상 | 테스트 수 | 실패·오류·건너뜀 |
| --- | ---: | ---: |
| domain 전체 | 1,323 | 0 |
| fixtures 전체 | 334 | 0 |
| fatigue 전체 | 38 | 0 |
| tracking 전체 | 105 | 0 |
| Room `RunTrackingSupplementTest` | 9 | 0 |
| 합계 | 1,809 | 0 |

- 과강도 8개, 심박 종료 계산 7개와 측정 중복 방지·멈춤 안내 기한·워치 종료·보충 동시 저장·Room 보존 검사 등 회귀 테스트를 추가했다.
- SC-002 fake 지연 검사에 `HIGH_HEART_RATE`·`HR_GAP_40S`를 추가했다. 지연 0~8초에서 판정부터 첫 발화까지 10초 이내, 같은 문구 발화 간격 90초 이상을 확인했다.
- domain·fixtures·fatigue·data·tracking ktlint와 domain·fatigue·tracking lint를 확인했다.
- 위 명령은 `BUILD SUCCESSFUL`(4분 32초)로 끝났다. 휴대폰 FakeDebug APK와 Hilt 주입 연결을 확인했다. APK: `android/app/build/outputs/apk/fake/debug/app-fake-debug.apk`.
- 장시간 과강도 테스트를 19분 이상 누적 확인으로 강화한 뒤 `:core:domain:test :core:domain:ktlintCheck`를 다시 실행했다. 1,323개 통과, `BUILD SUCCESSFUL`(24초). 로그: `%TEMP%\learnrun-us3-long-duration.log`.
- 로그: `%TEMP%\learnrun-us3-latest.log`. 도중 dev merge가 반영된 이전 빌드는 검증 근거에서 제외하고 최신 코드로 다시 실행했다.

### 검증 범위

- 013이 심박 보충 커밋 뒤 호출할 `HeartRateBackfillNotifications.notifyStored` 계약과 큐·listener·앱 시작 연결을 구현했다. 실제 013 발행 코드와 워치 실기기 연결은 013 구현 때 검증한다.
- 실제 TTS·오디오 포커스·워치 센서 간격 실측은 포함하지 않았다. 불규칙 조건은 research 7절의 임시 기본값이다.
- 이번 검증은 US3와 영향받은 기존 모듈 범위다. 전체 CI·워치 APK·결과 화면 이미지 테스트는 다시 실행하지 않았다. US4와 Phase 7 최종 통합 검증은 남아 있다.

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
