# 011 검증 시나리오

아래 시나리오로 spec의 Acceptance Scenario·SC를 검증한다. 앱·서버 Gradle 프로젝트는 구현돼 있다. 표의 값은 fixture 기대값이며 실제 실행 결과는 [verification.md](verification.md)와 구분한다.

## 공통 준비

- 고정 시계: `2026-10-23T21:00+09:00`(금), 시간대 `Asia/Seoul`. 이번 주 월요일 `2026-10-19`, 최근 7일 `2026-10-17 ~ 2026-10-23`.
- fixture: `core/fixtures/records/RecordsScenarios`(001 `SampleRunGenerator` + 체중·이정표·카드·004 주간 안내·012 보상 fake). seed 고정.
- 빌드 변형: 서버 없는 검증은 `fakeDebug`, 동기화·학습용 기록은 `serverDebug` + Testcontainers.

```bash
# 순수 규칙(집계식·문구·계열·체중)
./android/gradlew -p android :core:domain:test --tests "*records*"
# Room 집계·paging·outbox
./android/gradlew -p android :core:data:testFakeDebugUnitTest --tests "com.learnrun.core.data.records.*"
# 화면(Compose UI, 기기·에뮬레이터 필요)
./android/gradlew -p android :feature:records:connectedDebugAndroidTest
# 서버 API·학습용 기록(Docker 필요)
./server/gradlew -p server test --tests "com.learnrun.weight.*" --tests "com.learnrun.milestone.*" --tests "com.learnrun.training.*"
```

기대: 모든 테스트 통과, 실패 0건. 아래 시나리오 이름은 테스트 이름의 접두어로 쓴다.

## 1. 목록·상세 (US1, FR-001~005·FR-034~037, SC-001·SC-002·SC-013)

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `LIST_ORDER` | run 5개(10-15·17·19·21·23) | 10-23부터 최신순 5개, 날짜·종류·거리·이동 시간 표시 |
| `LIST_500` | run 500개 | 최신 5개 표시까지 1초 이내(SC-001, macrobenchmark 또는 UI test 시간 측정) |
| `LIST_MORE` | run 36개 | 처음 5개, "더보기"를 누를 때마다 15·25·35·36개 표시. 모두 펼치면 버튼 숨김. page 크기는 30을 유지하고 펼친 범위에 필요한 page만 조회(DEC-011-12) |
| `REASSESS_ENTRY` | 기록 저장소가 있는 화면과 없는 대체 화면 | 제목 옆·대체 화면 모두 "실력 측정" 버튼 없음. 재측정은 스테이지 탭의 달리기 선택 패널과 설정 > 운동 목표의 "실력 측정" 카드에서 진입 |
| `RECORD_SHORTCUTS` | 기록 탭 | 맨 위 글자 버튼 대신 최근 7일 요약 바로 아래 성장세·주간 리포트 바로가기 카드가 위아래로 보임. 설명은 "처음과 지금 비교하기"·"지난주 요약"이고 각 화면으로 이동(칼로리·체중 바로가기는 2026-11-16 DEC-011-18 결정 3으로 뺐다) |
| `DETAIL_EQUALS` | 거리 5,000m·이동 30:00·split 5개·걸음 5,400·케이던스 sample·칼로리 320kcal | 상세 값이 001 run과 100% 일치(SC-002), 칼로리에 "추정" |
| `NO_CADENCE` | cadence sample 없음, inRangeTimeRatio 0.82·passed=true | 케이던스 "측정 안 됨", "목표 페이스를 지킨 시간 82%"·통과 유지 |
| `EMPTY_BEFORE_ASSESSMENT` | run 없음, stage 없음 | 일반 기록 화면, 출발선·이어 하기 안내 없음, "아직 러닝 기록이 없어요" |
| `NOT_UPLOADED` | syncState=PENDING인 run 1개 | "업로드 전" 배지, 집계에는 1회 포함 |
| `NEW_RESULT` | 워치에서 넘어온 run 1개, 열람 기록 없음 | "새 결과" 표시. 상세 1회 진입 후 사라짐. 전체 복원 run에는 표시 없음 |
| `PAST_LOWER_STAGE` | snapshot current=6·selected=5, 현재 stage 8 | 상세에 당시 스테이지 6·선택 스테이지 5·당시 목표 |
| `LATE_RPE` | perceivedExertion=null 도전 run(PASSED, promotionApplied=true) | 상세에서 3 입력 → report만 갱신, judgement·promotionApplied·사다리 불변 |
| `LATE_FEEDBACK` | 010 상태 READY / HIDDEN / NOT_GENERATED | READY 문장만 표시, HIDDEN은 문장 없음, 재열람 시 request 호출 0회 |
| `REWARD_HEADER` | 012 누적 1,240XP·연속 3주·최고 5주, 004 완료 4·N 3 | 상단 "4/3회 완료"와 012 값, 상세에 해당 run 적립 내역 |
| `DURATION_CONTINUOUS` | 시간 축 목표 20분, 10분 이동·5분 휴식·10분 이동, maxContinuous=10분, achieved=false | 전체 이동 20분·최대 연속 10분·미달(SC-013). 과거 null이면 "정보 없음" |

`LIST_500`은 기존 `:benchmark` 모듈의 `RecordsBenchmark`로 실행한다. 대상은 release 설정과 R8을 쓰는 `serverBenchmark`이며, benchmark 전용 진입점에서 실제 Room·목록 저장소·화면을 사용한다. DB 500건 준비는 측정 전에 끝내고, 기록 화면 진입 후 조회 시작부터 최신 5개를 그릴 때까지 5회 모두 1초 이내인지 확인한다.

```powershell
# android 디렉터리, 연결된 기기에서 실행
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.learnrun.benchmark.RecordsBenchmark"
```

Debug UI 측정은 병목 조사에만 쓰고 위 성능 판정과 구분한다. 에뮬레이터에서 진단하려면 `"-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR"`를 추가하고, 결과에는 에뮬레이터 사용과 실기기 미검증을 명시한다.

## 2. 최근 7일·이번 주 (US2, FR-006~010, SC-003)

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `WINDOW_7D` | 10-18·20·22 run, 10-16(8일 전) run | 평균은 3개 기준, 10-16 제외 |
| `AGG_PACE` | 1km·6:00, 5km·40:00 | 평균 페이스 7:40/km(46분÷6km). 7:00 아님 |
| `CADENCE_WEIGHTED` | 160SPM·10분, 180SPM·20분, 결측 10분 | 약 173.3SPM. 결측 0 대입 없음. 모두 결측이면 "측정 안 됨" |
| `SPLIT_AVG` | 3.0km 기록, 1.4km 기록 | 1km 구간은 두 기록, 2·3km 구간은 3km 기록만. 0.4km 잔여 제외 |
| `WEEK_BARS` | 월·수·금 run | 월·수·금만 막대, 나머지 0 |
| `WEEK_4_OF_3` | N=3, 004 완료 4(낮은 스테이지·추가 러닝 포함), 측정 1회 | 맨 위 보상 칸 "이번 주 완료" 4/3. 측정 거리는 요일별 거리 계산값·누적 거리에 포함, 완료 수에는 없음. 이번 주 카드는 없음(DEC-011-13) |
| `NO_RECENT` | 최근 7일 run 없음 | "최근 7일 기록이 없어요" |
| `SUNDAY_WATCH_LATE` | 10-18(일) 23:30 시작 워치 run이 10-19에 도착, 이후 체중·스테이지 변경 | 10-12 주·10-18에 반영, 당시 목표·칼로리 유지(SC-008) |
| `DUP_RESEND` | 같은 runId 2회 수신 + 같은 시각 다른 id 1개 | 실제 두 run만 합산·표시 |
| `RECOGNIZED_INVARIANT` | 위 주간 fixture | 004 완료 수 = `stageRunRecognized=true` run 수 |
| `SUMMARY_500` | run 500개(최근 7일 포함) | 화면 진입 뒤 최근 7일 카드와 이번 주 완료 수 표시까지 1초 이내(plan Performance Goals). 이번 주 카드는 DEC-011-13으로 없앴다 |

`SUMMARY_500`은 `LIST_500`과 같은 release 설정의 benchmark 진입점을 쓴다. 500건과 004 주간 안내를 Room에 준비한 뒤, 화면 진입부터 실제 조회·집계·두 카드 값 그리기까지 측정한다. 5회 모두 1초 이내인지 확인한다.

```powershell
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.learnrun.benchmark.RecordsBenchmark#summary500CardsWithinOneSecond"
```

## 3. 성장세 (US3, FR-011~014, SC-010·SC-012)

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `DISTANCE_LINE` | 거리 축 첫 측정 2.0km, 도전 2.4·2.8·3.0km | `DISTANCE` 계열 하나, 첫 측정이 출발점 |
| `RECORD_SPLIT` | 기록 줄이기 5km. 3km 측정(예상 5km 32:10), 5km 실측 31:20, 4km 미완주 | `RECORD_ACTUAL` 선은 31:20 한 점, 예상은 "예상"·측정 거리 3km 별도 점, 4km는 미완주(SC-010) |
| `RECORD_CALCULATING` | 줄이기 도전, report 없음, judgement PENDING | 값 자리 "계산 중", 판정 "판정 중", 선 연결 없음. report 반영 후 연결 |
| `DURATION_SPLIT` | 측정 sustained 10분(COMFORTABLE), 도전 10분 이동·5분 휴식·10분 이동 | 측정 지속 시간 10분, 별도 영역 도전 이동 시간 20분. 두 점 연결·"두 배" 표현 없음(SC-012) |
| `CONFIG_SPLIT` | WALK_RUN 측정 10분, COMFORTABLE 재측정 12분, 사다리 교체 | 구성별 선 2개, 각 구성의 "최근 측정" 표시, 교체 이력(적용 주·시작 번호) 표시, XP·연속 기록 불변 |
| `SINGLE_POINT` | 유효 첫 측정 1개 | 한 점 + 기록 부족 안내. 재측정 요구·알림 생성 0건 |
| `MISSING_INFO` | 측정 configuration 또는 sustainedMs 결측 | 목록·상세에는 남고 비교 선에서 제외, 정보 부족 안내 |
| `INVALID_REASSESS` | 무효 재측정 | 목록에 "무효" 배지(이유는 상세), 비교 기준 불변 |
| `KEEP_LADDER` | 유효 재측정 후 KEEP | 이전 점 유지, 새 측정 "최근 측정" |
| `LOWER_STAGE_KEEP` | current 6에서 스테이지 5 기록 유지 완료 | 성장 점 없음, 승급·도전 결과로 표시 안 함 |
| `LATE_OLD_LADDER` | 교체 뒤 이전 사다리 도전 판정 도착 | 이전 기록 판정만 갱신, 새 사다리 스테이지·목표 불변 |
| `AXIS_CHANGED` | 프로필에 새 축·목표를 저장한 직후, 004의 사다리 갱신 전 | 축·목표 예약은 새로 만들지 않는다. 성장세는 현재 사다리 축을 기본으로 쓰고, 다음 조회·출발 준비에서 사다리가 갱신되면 새 축을 기본으로 쓴다. 이전 축도 선택 가능 |

## 4. 누적 거리 비교 (US4, FR-015~020, SC-004)

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `PHRASE_EIFFEL` | 누적 3km, 대상 에펠탑 0.33km | "에펠탑 높이의 9배를 달렸어요" |
| `PHRASE_HALF` | 누적 218.5km, 대상 제주 올레길 완주 437km | "제주 올레길 완주의 절반을 달렸어요" |
| `PHRASE_TABLE_20` | 누적 0, 0.03, 0.5, 1, 1.5, 3, 4, 8, 12, 21.1, 30, 40, 42.195, 60, 100, 140, 200, 300, 600, 6,000km | 각 문구가 범위·범위 밖 대체·0km 안내·반올림 규칙과 일치(SC-004) |
| `FALLBACK_NEAREST` | 누적 5,000,000km(표 최대 384,400km의 10배 초과) | 가장 가까운 달까지 거리 하나 |
| `ROTATE` | 누적 4km, 고정 Random | 다시 열면 첫 대상이 바뀜. 후보 1개면 유지 |
| `SUM_ALL` | 스테이지 10km + 측정 5km | 15km |
| `MILESTONE_ONCE` | 누적 10km에서 3km run 완료 | `MARIANA_TRENCH` 이정표 1개, 009 축하 1회 후 celebratedAt 채움. 재열람·재전송·복원 후 재축하 0건 |
| `MILESTONE_RESTORE` | 서버 전체 복원으로 run 50km 수신(`RunCompleted` origin `SYNC_RESTORE`), 이정표 없음 | 이정표 생성 0건, `RESTORE` 열람 표시 |
| `MILESTONE_ORIGIN` | 누적 10km에서 휴대폰으로 끝낸 3km run(`LOCAL_FINISH`), 같은 조건에서 워치에서 넘어온 3km run(`WATCH_TRANSFER`) | 각 경우 `MARIANA_TRENCH` 이정표 1개 |
| `OTHER_USER` | 내 run 10km + 같은 기기 Room에 남은 다른 userId run 50km | 누적 10km, 다른 사용자 run으로 이정표·문구가 바뀌지 않음(FR-020) |
| `ZERO` | 누적 0 | "첫 러닝을 하면 비교가 시작돼요" |
| `CATALOG_18` | 카탈로그 | 버전 `2026-11-11`, 18개 key·거리·순서가 spec Assumptions 표와 같음. 서버의 현재 버전 허용 목록도 같음. 구버전 outbox 호환은 DEC-011-15 예외로 별도 검증 |
| `LEGACY_OUTBOX` | `draft-2026-10-19`, `FULL_MARATHON`, 누적 40→43km | 허용. 미도달 거리·버전과 key 혼용은 거부. 종료일은 미정이며 구버전 앱 강제 업데이트와 대기 outbox 처리 확인 후 별도 변경으로 종료 |
| `SCENE_SLOW_READ` | 저장값 76km 조회가 2초 지연되고 현재 84km | 조회가 끝난 뒤 76→84km 연출. 조회 전·실패 시 저장값을 덮어쓰지 않음 |
| `SCENE_CANCEL` | 76→84km 연출 도중 취소 | `fresh` 비움, `celebrating=false`, 표시줄 복구. 저장 완료 콜백 없이 취소되며 다음 진입에서 재생 |
| `SCENE_HOME` | 누적 37.42km | 마스코트가 마리아나 해구와 파나마 운하 사이, 처음 문구 "마리아나 해구 깊이의 3배를 달렸어요", 아래 "다음 목표까지 44.6km" |
| `SCENE_FOCUS` | 누적 37.42km에서 제주 올레길·에베레스트를 누름 | "400km 남았어요" / "28.6km 더 달렸어요"(막대 가득) |
| `SCENE_TAP_HOME` | 내 위치에서 카드를 두 번 누름 | 장면 위치 그대로, 문구가 마리아나 해구 ↔ 파나마 운하로 바뀜 |
| `SCENE_NEW_PASS` | 마지막으로 보여 준 76km, 지금 84km | 76km 위치에서 84km까지 이동하며 `PANAMA_CANAL` 강조 1회, 다시 들어오면 연출 없음 |
| `SCENE_SPACE` | 누적 38,000km | 마스코트가 우주 구간에서 비행 자세, 아래 "다음 목표까지 2,075km" |

## 5. 앨범 (US5, FR-021~023, SC-009)

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `ALBUM_8` | 10월 달린 날 8일 | 4열에 최신순 8칸, 빈 칸 자리 표시 없음 |
| `ALBUM_KIND` | 사진 카드 날, 자동 카드만 있는 날 | 사진 날은 사진만, 자동 날은 스테이지 섬만. 칸에 기록 글자 없음, 날짜만 |
| `ALBUM_TODAY` | 10-23 run | 해당 칸 테두리·날짜 표시 강조 |
| `ALBUM_17` | 10월 17일치, 9월 1일치 | 10월 17칸 한 목록, 9월 1칸. 누락·중복 0(SC-009) |
| `ALBUM_TWO_RUNS` | 10-21에 run 2개 | 한 칸 뒤에 겹친 카드, 누르면 둘 다 |
| `ALBUM_PHOTO_ONLY` | 사진 카드에 사진만 담은 파일 있음 / 예전 카드(파일 없음) | 사진만 담은 이미지 / 그날 스테이지 섬. 합성 카드 이미지는 칸에 쓰지 않음 |
| `ALBUM_EMPTY_MONTH` | 기록 없는 달 | 빈 안내 |

## 6. 칼로리·체중 (US6, FR-024~027·FR-038)

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `KCAL_WEEK` | 이번 주 250·300·280kcal | 830kcal, "추정" |
| `KCAL_MISSING` | 위 + caloriesKcal=null run 1개 | 830kcal + 제외 1개 표시 |
| `WEIGHT_MIXED` | 직접 입력 3개, HC 2개(다른 날) | 일별 대표 선 하나, 점마다 출처 |
| `WEIGHT_SAME_DAY` | 10-22 08:00 직접 70.5kg, 10-22 21:00 HC 70.1kg | 대표 70.5kg(직접), 원본 2개 보존. 프로필 현재 체중 70.5kg |
| `WEIGHT_TOO_FAST` | 지난주 마지막 72.0kg, 이번 주 마지막 70.5kg | 감량 속도 안내 없음(FR-026 2026-11-16 삭제, S15P31E104-622). 체중 추이만 보임 |
| `WEIGHT_INSUFFICIENT` | 지난주 체중 없음 | "비교할 기록이 부족해요", 경고 없음 |
| `WEIGHT_EMPTY` | 체중 없음 | 입력·워치 연결 안내만 |
| `WEIGHT_TOGGLE` | 축 DISTANCE·DURATION·RECORD 각각, 체중 기록 있음·없음 | 주간 칼로리 표시, 체중 영역 기본 접힘. 펼치면 축과 무관하게 기록 추이 또는 입력 안내 표시 |
| `WEIGHT_INPUT_RANGE` | 29.9kg, 200.1kg, 70.25kg 직접 입력 | 모두 저장 거부. 70.2kg은 저장 |
| `HC_DUP` | 같은 externalRecordId 2회 | 한 점 |
| `KCAL_FROZEN` | run 뒤 프로필 체중 65→70kg | 지난 run 칼로리·주간 합 불변 |

## 7. 학습용 기록 (US7, FR-028~033·FR-039, SC-006·SC-007·SC-011)

서버 Testcontainers로 실행한다. 각 계정은 같은 run fixture를 sync한다.

| 시나리오 | 입력 | 기대 결과 |
| --- | --- | --- |
| `TR_CONSENTED` | TRAINING 동의 후 시작한 run 1개 | 학습용 기록 1개, pseudonymKey·sourceRefKey 있음 |
| `TR_NOT_CONSENTED` | TRAINING 미동의, AI_FEEDBACK만 동의 | 생성 0건(SC-006) |
| `TR_BEFORE_CONSENT` | 동의 전에 시작한 run이 동의 후 도착 | 생성 0건 |
| `TR_FIELDS` | 생성된 기록 | userId·runId·원본 사다리 식별자·닉네임·좌표·연락처·사진·원본 러닝 날짜/시각 열·키 없음(SC-006). FR-039 관리 시각은 보존. 학습 파이프라인 role로 `training_link` 조회·`training` 쓰기 불가 |
| `TR_RESEND_SUPPLEMENT` | 같은 run 재전송, 이후 심박·체감 강도·판정 보충 | 기록 1개, `supplementedAt` 영역별 갱신, 없는 값은 null(SC-011) |
| `TR_NEXT_LINK` | 도전 추천(응답 없음. 2026-11-09 전 기록은 "알겠어요"), 다음 run은 낮은 스테이지 유지 | 이전 기록 recommendation과 nextRun(kind·selectedStage) 따로 저장 |
| `TR_NEXT_ORDER` | run B(10-20)가 run A(10-21)보다 늦게 도착 | nextRun은 시작 시각순(B→A) |
| `TR_WITHDRAW` | 기록 3개 후 철회 서버 반영 | 이후 생성·보충 0건, 24시간 안(purge job 실행 후) 기록·링크 0건(SC-007) |
| `TR_WITHDRAW_LATE` | 철회 뒤 예전 run 재전송·보충 도착 | 생성·복원 0건(SC-011) |
| `TR_RECONSENT` | 철회 → 재동의 → 새 run | 새 pseudonymKey, 이전 기록과 연결 없음, 철회 기간 run 소급 없음 |
| `TR_VERSION_CHANGED` | TRAINING 문구 새 버전 발효, 재동의 전 run | 생성 0건 |
| `TR_EXPIRE` | createdAt 2년 + 1일 경과(시계 이동) | 기록 삭제, 앞 기록 nextRun에서 제거. 보충이 있었어도 만료 연장 없음 |
| `TR_FIELD_MAP` | 005 체크인(통증 2곳·피로), 006 GAP·날씨·음성 기록, 008 피로 신호·평가, 009 추천 응답이 모두 있는 run과 일부가 없는 run | 항목마다 학습용 기록 필드로 그대로 옮겨짐. 없는 값은 null이며 0·실패·통증 없음으로 바뀌지 않음(FR-029) |
| `TR_ACCOUNT_DELETE` | 탈퇴 요청 | 생성 즉시 중단, 001 purge(30일)에 함께 삭제. 철회가 먼저면 24시간 기한 |

## 8. 동기화 API (contracts/openapi.yaml)

| 시나리오 | 요청 | 기대 결과 |
| --- | --- | --- |
| `API_WEIGHT_DUP` | 같은 mutationId·body 2회 | 두 번째 DUPLICATE, 행 1개 |
| `API_WEIGHT_HC_DUP` | 다른 id, 같은 externalRecordId | DUPLICATE, 기존 행 유지 |
| `API_WEIGHT_RANGE` | weightKg 25 | 항목 REJECTED(422), 다른 항목은 APPLIED |
| `API_MILESTONE_RACE` | 두 기기가 같은 targetKey CREATE | 먼저 도착한 행 유지, 두 번째 DUPLICATE |
| `API_MILESTONE_CELEBRATE` | MARK_CELEBRATED 2회 | 첫 값 유지 |
| `API_MILESTONE_RUN_MISSING` | 서버에 없는 runId로 CREATE | 422 RUN_NOT_SYNCED |
| `API_RESTORE` | cursor 없이 GET 후 nextCursor로 증분 | 전체 복원 후 이후 변경만 수신 |

## 9. spec 검토용 확인 사례 대응

spec의 "검토용 확인 사례" 표 각 행은 위 시나리오로 검증한다.

| spec 입력 | 시나리오 |
| --- | --- |
| 1km·6분, 5km·40분 | `AGG_PACE` |
| 케이던스 160·10분, 180·20분, 결측 10분 | `CADENCE_WEIGHTED` |
| N=3, 인정 4회, 측정 1회 | `WEEK_4_OF_3` |
| 같은 식별자 2회, 같은 시각 다른 식별자 | `DUP_RESEND` |
| 일요일 시작·월요일 수신, 이후 변경 | `SUNDAY_WATCH_LATE`, `KCAL_FROZEN` |
| 3km 측정 예상, 5km 실측, 4km 미완주 | `RECORD_SPLIT` |
| 측정 10분, 도전 10·휴식 5·10 | `DURATION_SPLIT` |
| 혼합 10분, 달리기 전용 12분, 교체 | `CONFIG_SPLIT` |
| 측정점 하나, 버틴 시간·구성 결측 | `SINGLE_POINT`, `MISSING_INFO` |
| 월 17일, 하루 2회, 지난달 1일 | `ALBUM_17`, `ALBUM_TWO_RUNS` |
| 3km÷0.33km, 0km, 10배 초과 | `PHRASE_EIFFEL`, `ZERO`, `FALLBACK_NEAREST` |
| 직접 체중과 같은 날 늦은 HC | `WEIGHT_SAME_DAY` |
| AI만 동의, 동의 전 시작, 철회 후 지연 | `TR_NOT_CONSENTED`, `TR_BEFORE_CONSENT`, `TR_WITHDRAW_LATE` |
| 재전송·후속 결과, 철회·재동의 | `TR_RESEND_SUPPLEMENT`, `TR_WITHDRAW`, `TR_RECONSENT` |
| 기록 줄이기 31분 목표, 실측 31:20, 비율 80% | `RECORD_CALCULATING` 이후 상태로 상세·성장세 확인: 실측·비율 보존, 실패 표시 |
| 같은 스테이지 두 도전 통과, 승급 반영 하나 | `REWARD_HEADER` 변형: 012 적립 내역을 그대로 표시, 조회로 지급 0건 |
| 지난주 워치 기록 7일 이내/경과 | `SUNDAY_WATCH_LATE` 변형: 원래 소속 주 유지, 연속 기록은 012 값 조회 |
| N=3, 004 완료 4, 알림 켜짐 | `WEEK_4_OF_3`: 011·012 같은 4/3 |
| 워치 전송 후 휴대폰 스테이지 변경 | `PAST_LOWER_STAGE` 변형: 013이 보존한 시작 조건 그대로 표시 |
| 추천(응답 없음) 후 낮은 스테이지 유지 | `TR_NEXT_LINK` |

## 사용성 지표

SC-005(80%가 10초 안에 이번 주 횟수를 말함)는 자동 테스트가 아니라 사용자 테스트로 잰다. 5명 이상에게 `WEEK_4_OF_3` fixture 화면을 보여 주고 응답 시간을 기록한다.

fakeDebug 앱의 별도 런처 **나의 기록 테스트**를 열면 같은 fixture와 고정 시계로 기존 기록 화면이 열린다. 앱 조립 지점에서 별도 메모리 Room을 만들고 실제 004 주간 안내를 읽으며, 진입할 때마다 새로 준비한다. 일반 사용자 DB에 fixture를 주입하거나 main 내비게이션을 바꾸지 않는다. 전용 `:records_debug` 프로세스는 debug Application을 사용하고, 일반 앱 프로세스의 시작 경로는 기존 Application으로 위임한다. 이 진입점은 serverDebug·release에 등록되지 않는다.

```powershell
# android 디렉터리에서 fakeDebug를 연결 기기에 설치한 뒤 실행한다.
.\gradlew.bat :app:installFakeDebug
adb shell am start -n com.learnrun.fake/com.learnrun.app.records.RecordsDebugActivity
```

런처 이름이나 별도 안내로 정답을 미리 알려 주지 않는다. 진입점의 Robolectric 검증이 사용자 5명의 응답 시간 측정을 대신하지는 않는다. `feature:records`는 flavor가 없는 라이브러리이므로 위 기기 테스트 명령은 `connectedDebugAndroidTest`를 쓴다. 전체 네 범주의 최종 실행(T103)은 별도 완료 조건이다.
