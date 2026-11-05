> 폐기(2026-11-05): 007 인터벌 러닝은 앱·워치·서버에서 제거한다. 아래 내용은 이전 설계 참고용이며 구현 기준으로 쓰지 않는다. 현재 기준은 [폐기 결정](spec.md)을 따른다.

# 007 현장 테스트 결과

quickstart 5절의 에뮬레이터·실기기 검증(T040~T043) 결과를 적는다. 표의 빈칸은 실기기로 테스트하는 사람이 채운다.

## T040 에뮬레이터 26분 인터벌(화면 끔·강제 종료 복구)

app androidTest `com.learnrun.app.interval.IntervalEmulatorRunTest`(fakeDebug). 실제 앱 Hilt 그래프·FGS·Room·TTS 음성 큐·`IntervalPolicy`로 돌린다. 26분을 기다리지 않도록 015 `VirtualTimeline` 시계·대기를 넣어 가상 1초마다 실제 100ms만 쉰다. 위치는 GPX 대신 006 재생 fixture로 구간별 페이스를 바꾼 1Hz 점이다.

- 에뮬레이터: learnrun_s25plus(API 36), `-gpu host -dns-server 8.8.8.8,1.1.1.1`. 인터넷과 Google TTS 한국어 음성이 되는 상태(`tts probe outcome=DONE`).
- 커밋: 007-interval-running/p7, MR !320.

| 테스트 | 확인 | 결과(2026-10-30) |
| --- | --- | --- |
| `fullIntervalWithScreenOffCompletes` | 화면 끈 채 26분 + 30초, 14구간 완료 저장·`completed`·구간 카드(`IntervalView`)·페이스 카드 목표·위치 점 수 | 통과(173초) |
| `fullIntervalWithScreenOffLogsTransitions` | 전환 안내 `voiceLogs` 14회 이상 | 통과(182초). 15회: 워밍업 1·빠르게 6·회복 6·쿨다운 1·끝 1 |
| `killDuringFastSegment`(`-e intervalRecovery true`) | 빠른 구간 2 가운데 중간 저장(510초, 남은 30초) 뒤 5초 더 달리고 `am force-stop` | 의도대로 `Process crashed.`로 끝남. 죽을 때 남은 25초 |
| `resumeAfterKill`(`-e intervalRecovery true`) | 40초 뒤 다시 열어 RESUME. 저장 시점 구간·남은 시간(30초)·이동 시간에서 재개, 공백 45초 APP_GAP·이동 시간 제외, 공백에 걸친 구간 판정 유지, APP_GAP 제외 구간 없음, 완료 저장 | 통과(118초). 전환 안내 15회 |

- 재개 위치는 죽은 시점이 아니라 마지막 중간 저장(10초 주기)이다. 저장 뒤 죽기 전까지 달린 몇 초는 공백에 들어간다.
- `excludedReason=APP_GAP`은 구간 전체가 공백일 때만 붙는다. 구간 타이머가 이동 시간 기준이라 끝난 구간에서는 생기지 않는다.
- 이 검증에서 006 엔진 결함을 찾아 고쳤다. 중간 저장이 suspend한 사이 들어온 위치 점이 저장에서 빠졌고, 복구 뒤 seq가 겹쳐 종료가 `DUPLICATE tracking.routePoints`로 막혔다(JVM `RunEngineCheckpointRaceTest`).
- 인터넷이 없고 오프라인 한국어 음성이 없는 에뮬레이터는 TTS 합성이 실패해 전환 안내가 0회다(006 계약상 `Spoken`만 voiceLogs에 남음). 그때 TTS 단언 테스트는 원인 메시지와 함께 건너뛴다.

실행 명령

```
./gradlew :app:connectedFakeDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.learnrun.app.interval.IntervalEmulatorRunTest
T=com.learnrun.fake.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class com.learnrun.app.interval.IntervalEmulatorRunTest#killDuringFastSegment -e intervalRecovery true $T   # Process crashed.가 정상
adb shell am instrument -w -e class com.learnrun.app.interval.IntervalEmulatorRunTest#resumeAfterKill -e intervalRecovery true $T
```

## T041 실기기 전환 시각(SC-001)

Galaxy·이어폰·음악 재생 상태로 인터벌 5회 녹음. `intervals.startedAt`과 녹음상 발화 시작 차이가 ±2초 안인 비율 95% 이상.

| 회차 | 날짜 | 전환 수 | ±2초 안 | 비율 | 메모 |
| --- | --- | --- | --- | --- | --- |
| 1 |  |  |  |  |  |

## T042 실기기 워치 끊김

| 날짜 | 끊은 시간 | 페이스 판정 계속 | 013 보충 뒤 심박 채움 | 메모 |
| --- | --- | --- | --- | --- |
|  |  |  |  |  |

## T043 사용자 테스트

| 항목 | 기준 | 결과 |
| --- | --- | --- |
| "오늘 몇 번 빠르게 달리나요?" 정답률(SC-002) | 80% 이상 |  |
| 처음 달려요 걷기·달리기 인터벌 완료율(SC-007) | 80% 이상 |  |
| 결과 화면 인터벌 섹션 열람률(SC-006) | 90% 이상 |  |
