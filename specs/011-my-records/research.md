# 011 기술 결정

기준일: 2026-10-19. 001 [research.md](../001-foundation/research.md)의 스택·동기화·동의 결정은 그대로 쓰고, 여기서는 011에서 새로 정하는 것만 적는다. "확인 필요"는 담당 spec과 임시 기본값을 함께 둔다.

## 1. 집계 위치 — Room 쿼리 + 순수 Kotlin 규칙

- **Decision**: 목록·최근 7일·이번 주·앨범·누적 거리는 Room DAO의 SQL 집계와 `@DatabaseView`로 계산하고 `Flow`로 관찰한다. 계열 분리, 일별 대표 체중, 문구 반올림처럼 분기가 많은 규칙은 `core/domain/records`의 순수 함수에서 처리한다. 서버 집계 API는 만들지 않는다.
- **Rationale**: 001에서 Room이 화면의 기준이다. 서버 미반영 기록도 집계에 한 번씩 들어가야 하고(FR-037), offline에서도 같은 값이 나와야 한다. minSdk 28(SQLite 3.22)에는 window function이 없어 "같은 날 마지막 값", "같은 계열의 최신 측정" 같은 규칙은 SQL보다 Kotlin이 읽기 쉽고 테스트하기도 쉽다.
- **Alternatives considered**: 서버 집계 API는 offline 값이 달라지고 미반영 기록을 놓친다. 집계 결과를 테이블에 미리 저장하는 방식은 지연 기록·재전송 때 무효화 규칙이 늘어난다. 데이터 규모(수백 건)에서는 매번 계산해도 1초 안에 끝난다.

## 2. 목록 paging

- **Decision**: Paging 3 + Room `PagingSource`, page 30개, 정렬 `startedAt DESC, id DESC`. `runs(userId, startedAt DESC)` index를 001 Room migration에 추가해 달라고 001 data 담당에 요청하고, 없으면 011 migration에서 만든다. 목록은 `endedAt`이 있는 기록만 보여 준다.
- **Rationale**: SC-001(500개, 1초)을 첫 page query 하나로 맞춘다. 같은 시작 시각의 다른 id도 순서가 고정된다. 진행 중인 기록은 006이 복구하므로 목록에 넣지 않는다.
- **Alternatives considered**: 전체 Flow 후 LazyColumn은 500개 이상에서 첫 그리기가 늦어진다. offset 기반 수동 paging은 새 기록이 들어오면 중복·누락이 생긴다.

## 3. 최근 7일 요약 계산식

- **Decision**: 기간은 현재 기기 시간대의 오늘과 앞선 6일이고, 각 기록의 저장된 `localDate`로 포함 여부를 정한다. 거리·이동 시간은 값이 있는 기록의 산술 평균, 페이스는 `sum(movingMs) / sum(distanceMeters)`(둘 다 유효한 기록만), 케이던스는 `sum(avgSpm × validMs) / sum(validMs)`. 분모 0이면 `null`로 두고 화면이 "측정 안 됨"을 쓴다.
- **Rationale**: FR-006과 검토 사례(1km·6분 + 5km·40분 → 7분 40초/km, 160SPM·10분 + 180SPM·20분 → 173.3SPM)를 그대로 옮긴 식이다. 기록의 달력 소속은 시작 당시 값을 쓰고(FR-037) "오늘"만 현재 시간대로 정한다.
- **Alternatives considered**: 개별 페이스·케이던스의 단순 평균은 spec이 금지한다. 기간을 `startedAt` 기준 168시간으로 잡으면 시간대 변경·지연 기록에서 저장된 날짜와 달라진다.

## 4. 기록별 케이던스 요약 — 파생 표

- **Decision**: `run_cadence_summaries(runId, avgSpm, validMs, trackingRevision)`를 Room에 둔다. `CadenceSummaryProjector`가 run의 tracking revision이 바뀔 때 `cadenceSamples`에서 다시 계산한다. 유효 측정 시간은 연속 두 sample 사이 간격의 합이며, 간격이 **10초(임시 기본값)** 를 넘거나 일시정지 구간에 걸치면 그 간격은 뺀다. sample이 없으면 행이 없다.
- **Rationale**: 001 RunRecord에는 기록 단위 평균 케이던스·유효 시간이 없다. 매번 sample 전체를 읽으면 7일 요약이 느려지므로 기록마다 한 번만 계산한다. 이 표는 원본이 아니라 언제든 다시 만들 수 있는 캐시다.
- **Alternatives considered**: 001 RunRecord에 필드 추가는 공통 계약 minor 개정이 필요하다. 006 sample 간격 계약이 확정되면 그 값으로 바꾼다. **확인 필요(후속: 006)** — sample 간격과 결측 판단 기준. 그 전까지 10초를 쓴다.

## 5. 1km 구간 평균 페이스

- **Decision**: 001 `splits` 중 `distanceMeters ≥ 999.5`(임시 허용 오차 0.5m)이고 `paceSecPerKm != null`인 구간만 완성 구간으로 본다. 같은 `index`끼리 `sum(movingMs)/sum(distanceMeters)`로 평균하고, 완성 구간이 없는 순번은 내보내지 않는다.
- **Rationale**: FR-007과 Edge Case(3km와 1.4km 기록 → 2km 구간은 3km 기록만)를 만족한다. 거리 반올림 오차로 1000m를 살짝 못 채운 구간을 버리지 않도록 허용 오차를 둔다.
- **Alternatives considered**: 마지막 잔여 구간까지 환산하면 spec 위반이다. 허용 오차 0은 GPS 반올림에 취약하다. 006의 split 생성 규칙이 정확히 1000m를 보장하면 허용 오차를 없앤다.

## 6. 이번 주 진행과 측정 제외

- **Decision**: "이번 주 N/M회 완료"는 004 "주간 러닝 안내"의 완료 수와 그 주의 주간 빈도를 그대로 읽는다. 요일별 거리는 `belongingWeek = 이번 주 월요일`인 모든 완료 기록(측정 포함)의 `distanceMeters`를 `localDate`별로 합친다. 테스트에서는 004 완료 수가 `stageRunRecognized = true`인 기록 수와 같은지 불변식으로 검사한다.
- **Rationale**: FR-009·FR-036은 004 값을 011·012가 같이 읽도록 정했다. 011이 따로 세면 012와 어긋날 수 있다.
- **Alternatives considered**: `stageRunRecognized` 직접 집계는 Edge Case 문장과도 맞지만, 004의 주간 빈도 적용 시점(월요일 기준)을 다시 구현해야 해서 원본을 하나로 두는 쪽을 골랐다.

## 7. 성장세 계열 분리

- **Decision**: `GrowthSeriesBuilder`가 점을 `SeriesKey(axis, metric, targetDistanceMeters?, configuration?)`로 묶고, 같은 key 안에서만 선을 잇는다. metric은 `ASSESSMENT_SUSTAINED`(측정 지속 시간), `CHALLENGE_MOVING`(도전 이동 시간), `DISTANCE`, `RECORD_ACTUAL`(실측 완주), `RECORD_ESTIMATE`(예상)다.
  - 측정 점은 `MeasurementResult.valid = true`만 쓴다. 이어 달리는 시간 축은 `sustainedMs`와 `configuration`이 있어야 하고, 없으면 `excludedReason = MISSING_MEASUREMENT_INFO`로 목록에만 남긴다.
  - 도전 점은 `kind = CHALLENGE` 기록만 쓴다. 기록 유지·낮은 스테이지 유지는 넣지 않는다.
  - 기록 줄이기 실측은 `TargetDistanceMeasurement.movingMs`만 쓴다. report가 아직 없으면 `CALCULATING`("계산 중"), report는 있는데 실측 행이 없으면 `INCOMPLETE`(미완주)로 두고 선에 잇지 않는다.
  - `judgement.status = PENDING`이면 판정 표시를 "판정 중"으로 둔다. "계산 중"과 별개 필드다.
  - 축 선택 기본값은 현재 `StageState.axis`, stage가 없으면 최근 유효 측정의 축이다. 002가 프로필에 새 축·목표를 즉시 저장해도 사다리 갱신 전에는 기존 사다리 축을 쓴다. 004가 다음 조회·출발 준비에서 사다리를 갱신하면 새 축을 기본으로 쓴다.
- **Rationale**: DEC-011-02·DEC-011-04와 SC-010·SC-012를 계열 key 하나로 강제할 수 있다. 화면은 key별 선만 그리므로 다른 의미의 값을 잇는 코드가 생기지 않는다.
- **Alternatives considered**: 축별 선 하나에 점 종류만 표시하는 방식은 실수로 선이 이어질 여지가 크다. 연속 지속 시간을 일시정지 구간으로 추정하는 방식은 spec이 금지한다.

## 8. 기록 줄이기 예상값의 출처

- **Decision**: 001 계약 1.1.0의 `MeasurementResult.estimatedTargetTimeMs`를 읽는다. 003이 측정 때 계산해 저장하고, 011은 다시 계산하지 않는다. 값이 null이면(측정 거리가 목표 거리 이상, 필드 추가 전 기록) `RECORD_ESTIMATE` 점을 만들지 않는다.
- **Rationale**: spec은 "003이 계산한 예상 기록"을 보여 주라고 한다. 저장값을 읽으면 003 결과 화면·사다리 출발점과 값이 항상 같고, 003 공식이 바뀌어도 과거 측정의 예상값이 바뀌지 않는다.
- **Alternatives considered**: 011이 003의 `RecordEstimator.estimate`를 같은 입력으로 다시 호출하는 방식은 공식 버전이 바뀌면 과거 값이 달라지고 003과 계산 지점이 둘이 된다. 011 자체 공식은 003과 값이 달라질 수 있다.

## 9. 누적 거리 비교 대상

- **Decision**: 비교 대상 표는 서버가 아니라 `core/domain`의 `ComparisonTargetCatalog`(버전 `draft-2026-10-19`)에 상수로 둔다. 각 대상은 고정 `key`(예 `EIFFEL_TOWER`)를 가진다. 거리·범위·반올림은 spec 초안 값을 그대로 쓴다.
  - 후보: `cum/10 ≤ target ≤ cum×10`. 후보가 없으면 `|target - cum|`이 가장 작은 대상 하나.
  - 표시: 후보를 섞어 최대 2개. 직전에 첫 번째로 보여 준 대상은 후보가 2개 이상일 때 첫 자리에서 뺀다. 난수는 주입한 `Random`으로 테스트에서 고정한다.
  - 문구: `r = cum/target`. `r ≥ 2` 정수 반올림, `1 ≤ r < 2` 소수 첫째 자리 반올림, `r < 1`은 정수 % 반올림 결과가 50이면 "절반", 33이면 "3분의 1", 나머지는 "N%".
  - 누적 0이면 "첫 러닝을 하면 비교가 시작돼요".
- **Rationale**: DEC-011-09로 표는 대략적인 초안이며 자주 바뀌지 않는다. 앱 상수면 offline에서도 같고 테스트로 SC-004 20개 표본을 고정할 수 있다. "정확히 절반·1/3"은 부동소수점으로 정확히 같기 어려워 정수 % 결과로 판정한다(임시 해석).
- **Alternatives considered**: 서버 원격 설정은 MVP에 비해 과하다. 원격 갱신이 필요해지면 key를 유지한 채 catalog 버전만 올린다.

## 10. 누적 거리 이정표와 축하 1회

- **Decision**: `distance_milestones(userId, targetKey)` unique. 001 계약 1.1.0 `RunRepository`가 완료 저장 뒤 내는 `RunCompleted(runId, origin)` Flow를 011 `RunCompletedSubscriber`가 구독한다. origin이 `LOCAL_FINISH`(휴대폰에서 끝냄)·`WATCH_TRANSFER`(워치에서 넘어옴)일 때만 `MilestoneDetector`가 저장 전·후 누적 거리로 새로 넘은 대상을 찾아 행을 만든다. 009는 결과 화면에서 이 행을 읽고 축하한 뒤 `celebratedAt`을 채운다. 전체 복원(`SYNC_RESTORE`)·cursor 동기화로 들어온 기록에서는 이정표를 만들지 않는다. 서버는 `(userId, targetKey)` 첫 행을 유지하고 `celebratedAt`은 null→값으로 한 번만 바꾼다.
- **Rationale**: FR-019의 재전송·재열람·지연 기록 중복 축하를 막는다. 재설치 뒤 복원된 과거 기록 때문에 옛 대상을 다시 축하하지 않는다. 워치 지연 기록은 휴대폰 도착이 "처음 저장"이므로 그 기록이 넘었으면 한 번 축하할 수 있다.
- **Alternatives considered**: 001 `RunRepository.finish` 안에 011 hook을 직접 넣는 방식은 001이 011을 알게 되고 워치 전송 경로를 따로 처리해야 한다. 009의 "비교 대상 축하 이력"을 따로 두면 같은 사실을 두 곳에 저장한다. 이 엔티티 하나를 009와 공유한다(spec 정합성 메모 참고). 이정표를 매번 누적 거리로 다시 계산하는 방식은 축하 여부를 보관할 곳이 없다.

## 11. 앨범 paging

- **Decision**: `localDate`의 `yyyy-MM`으로 월을 정하고, 그 달의 달린 날을 `localDate DESC`로 16개씩 나눈다. 하루 한 칸이며 칸에 기록 수·대표 카드 종류(사진 카드가 하나라도 있으면 `PHOTO`, 없으면 `AUTO`, 카드가 아직 없으면 `NONE`)를 둔다. "오늘"은 현재 시간대 오늘 날짜와 같은 칸이다. 이전·다음 달 이동은 기록이 있는 달 목록 query로 정한다.
- **Rationale**: DEC-011-01과 SC-009(17일 → 16+1, 월 경계 누락·중복 0)를 SQL `GROUP BY localDate` + `LIMIT 16 OFFSET page×16`으로 바로 만든다.
- **Alternatives considered**: 달력형 격자는 4×4와 맞지 않는다. 연속 날짜 목록은 사용자가 고르지 않았다.

## 12. "새 결과" 표시

- **Decision**: Room 전용 `run_result_views(runId, firstViewedAt)`. 009 결과 화면이나 011 상세가 열리면 `ResultSeenRepository.markSeen(runId)`로 행을 만든다. 행이 없는 완료 기록에 "새 결과"를 붙인다. 서버 전체 복원으로 들어온 기록은 `RunCompletedSubscriber`가 `RunCompleted(origin = SYNC_RESTORE)`를 받아 `markSeen(runId, RESTORE)`로 열람한 것으로 표시한다. 서버에 동기화하지 않는다.
- **Rationale**: 기기에서 보는 UI 상태라 서버 계약을 늘릴 이유가 없다. 복원 처리 덕분에 재설치 뒤 모든 기록에 "새 결과"가 붙지 않는다. 워치에서 넘어온 기록은 새 결과로 보인다.
- **Alternatives considered**: 서버 동기화는 기기 간 표시를 맞출 수 있지만 MVP1은 휴대폰 한 대 사용이 기본이다. run 표에 열을 추가하면 001 계약 개정이 필요하다.

## 13. "아직 올라가지 않음"

- **Decision**: 001 `runs.syncState`가 `SYNCED`가 아니면(PENDING·SYNCING·RETRY·CONFLICT) 목록·상세에 "아직 올라가지 않음"을 붙인다. 집계에서는 상태와 관계없이 id당 한 번 포함한다.
- **Rationale**: FR-037. 001이 ack 기준으로 SYNCED를 정하므로 011은 읽기만 한다. CONFLICT도 사용자 입장에서는 서버에 아직 반영되지 않은 상태다.
- **Alternatives considered**: CONFLICT를 별도 오류로 보여 주는 방식은 사용자가 할 수 있는 일이 없어 같은 표시로 묶는다.

## 14. 그래프 라이브러리

- **Decision**: 외부 라이브러리 없이 Compose Canvas로 그린다. 선(`LineChart`)·막대(`BarChart`) 기본형은 011이 Foundational에서 `core/designsystem/chart`에 만들고 소유한다. 성장세 선, 요일별 막대, 1km 구간 막대, 체중 추이 선을 그리며 축 서식·색 token·점 표시(출처별 marker, "예상" 점)·null 점 생략·접근성 설명을 담는다. 009는 이 기본형을 재사용·확장해 공유 커서·시간 구간 띠가 있는 `SyncedMetricCharts`를 만든다.
- **Rationale**: 011 그래프는 P1(US2 막대)부터 필요하므로 011이 먼저 만들어야 일정이 막히지 않는다. 같은 기본형을 쓰면 결과 화면 그래프와 나의 기록 그래프가 같은 모양이고, 차트 의존성이 하나도 늘지 않는다. 011 그래프는 점 수가 적고(주·월 단위) 끌기 커서가 필요 없어 기본형만으로 충분하고, 커서 동기화는 009 확장으로 둔다.
- **Alternatives considered**: Vico 2.x는 선·막대·marker를 바로 쓸 수 있지만 009와 렌더러가 둘로 갈리고, 009의 여러 차트 커서 동기화에는 맞지 않는다. MPAndroidChart는 View 기반이라 Compose interop가 필요하고 유지보수가 멈춘 상태다.

## 15. 체중 기록 저장과 일별 대표값

- **Decision**: `weight_records`에 모든 원본을 저장한다. 출처는 `MANUAL`(011 직접 입력, 002 온보딩·목표 변경 입력)과 `HEALTH_CONNECT`(013). 측정 시각과 그 시점의 `zoneId`·`localDate`를 저장한다. HC 값은 `(userId, source, externalRecordId)` unique로 중복을 막는다. 일별 대표값은 `DailyWeightSelector`가 같은 `localDate`에서 MANUAL 중 `measuredAt` 최신, 없으면 HEALTH_CONNECT 중 `measuredAt` 최신을 고른다.
- **Rationale**: FR-025·Edge Case(수신 시각이 아니라 측정 시각). 원본을 지우지 않아 출처 표시와 재계산이 가능하다.
- **Alternatives considered**: 일별 한 행만 저장하면 선택하지 않은 원본이 사라진다. HC를 매번 직접 읽어 그리는 방식은 권한 철회·연결 해제 때 추이가 사라진다(013 FR-033과 충돌).

## 16. 체중 입력 검증과 프로필 반영

- **Decision**: 직접 입력은 30~200kg, 0.1kg 단위(초안, 002와 동일). HC 값은 30~200kg 범위만 검사하고 원래 정밀도로 저장한다. 체중 쓰기의 원본은 `WeightRecordRepository` 하나다. 직접 입력은 `addManual(input, entryPoint)`로만 들어오고 entryPoint는 `ONBOARDING`(002 온보딩)·`GOAL_CHANGE`(002 목표 변경)·`RECORDS`(011 체중 화면)다. `core/data` 안의 Room 트랜잭션 하나에서 체중 기록 insert·outbox와 프로필 `currentWeightKg` 갱신을 함께 쓴다. `CurrentWeightPolicy`가 전체 기록 중 `measuredAt` 최신 날짜의 일별 대표값을 후보로 정하고, 그 값이 기존 프로필 값과 다를 때만 프로필을 바꾸고 profile patch를 outbox에 넣는다. 002·013은 프로필 체중을 직접 patch하지 않는다. 체중 기록 수정·삭제 UI는 spec에 없어 두지 않는다.
- **Rationale**: FR-038과 013 FR-028(최신 체중, 같은 날 직접 입력 우선)을 한 함수로 처리해 011·013·002 경로가 같은 결과를 낸다. 과거 날짜 입력이 더 새 HC 값을 덮지 않는다.
- **Alternatives considered**: 입력 경로마다 프로필을 따로 갱신하면 우선순위가 갈리고 체중 기록과 프로필이 어긋날 수 있다. 002가 프로필을 먼저 patch하고 체중 기록을 따로 쓰는 방식은 두 쓰기 사이에 실패하면 원본과 프로필이 달라진다. 시작 당시 체중(001 snapshot)과 칼로리는 이 반영으로 바뀌지 않는다(FR-004).

## 17. 주간 감량 속도 안내

(2026-11-16 폐기, S15P31E104-622: 체중 줄이기 목표가 없어져 안내와 `weight_pace_notices`를 지웠다. 아래는 당시 결정이다.)

- **Decision**: 이번 주와 지난주(`belongingWeek` 기준) 각각 마지막 일별 대표값을 비교해 `지난주 - 이번 주 > 1.0kg`(초안)이면 안내한다. 한쪽이 없으면 "비교할 기록이 부족해요". 같은 주 1회 표시는 Room 전용 `weight_pace_notices(week, shownAt)`로 막고 동기화하지 않는다.
- **Rationale**: FR-026. 1kg은 002와 같은 제품 안내 초안이며 의료 판정이 아니다. 기기 간 중복 안내는 해가 작아 서버 계약을 늘리지 않는다.
- **Alternatives considered**: 이동 평균·선형 추세는 spec 기준과 다르다. 기준값 변경은 002·011 초안을 함께 개정한다.

## 18. 주간 칼로리

- **Decision**: `belongingWeek = 이번 주`인 기록의 `caloriesKcal` 합(001 저장값). `null`인 기록은 합에서 빼고 개수를 함께 돌려줘 "칼로리가 없는 기록 N개 제외"를 표시한다. 기본 체중으로 계산한 기록(`weightSource = DEFAULT`)이 있으면 "추정" 외에 기본 체중 사용 표시를 단다.
- **Rationale**: FR-004·FR-024. MET 표·65kg 기본값(초안)은 009가 버전으로 관리하고 011은 다시 계산하지 않는다.
- **Alternatives considered**: 현재 체중으로 재계산하면 SC-008 위반이다.

## 19. 학습용 기록 — 저장소 분리와 가명 처리

- **Decision**: 같은 PostgreSQL 인스턴스 안에 `training` schema(학습용 기록)와 `training_link` schema(가명 대응표)를 나누고 role을 분리한다. 앱 API role은 수집·보충·연결·삭제에 필요한 두 schema 읽기·쓰기 권한을, 학습 파이프라인 role은 `training` 읽기만 가진다. 가명 키는 (사용자, 학습 동의 id)마다 새로 만든 무작위 UUID, 원본 참조 키는 run마다 무작위 UUID이며 대응은 `training_link`에만 있다. **확인 필요(후속: 001/011 법무 확인)** — 운영에서 별도 DB·인스턴스 분리 필요 여부. 그 전까지 schema·role 분리를 임시 기본값으로 쓴다.
- **Rationale**: FR-030은 대응표를 학습용 저장소와 분리하라고 한다. 무작위 키는 비밀 키 유출로 되돌릴 수 없고, 대응표만 지우면 연결이 끊긴다. 재동의 때 새 가명 키를 만들어 이전 데이터와 잇지 않는다.
- **Alternatives considered**: `HMAC(secret, userId)`는 같은 사용자를 결정적으로 이어 버려 재동의 경계를 넘고, secret 유출 때 역추적된다. 별도 DB 인스턴스는 운영 비용이 커서 법무 결론 뒤 결정한다.

## 20. 학습용 기록 — 수집 시점과 보충

- **Decision**: 001 계약 1.1.0 서버는 run sync 영역(start·tracking·report·judgement) 반영 뒤 `RunAreaApplied` `ApplicationEvent`를 발행한다. 011 `TrainingJobEnqueuer`가 이 이벤트를 커밋 뒤(`AFTER_COMMIT`) 받아 `training_jobs`에 runId를 넣고, 1분 간격 worker가 처리한다. 수집 조건은 모두 참이어야 한다.
  1. `start.trainingConsentId`가 있고, 그 동의가 지금도 유효(철회 없음, 현재 문구 버전, 재동의 필요 아님)
  2. `startedAt ≥ consent.agreedAt`
  3. 계정이 `ACTIVE`
  4. 해당 가명 링크가 철회·삭제 대기 상태가 아님
  같은 run은 원본 참조 키 하나로 upsert하며 영역마다 `supplementedAt`을 남긴다. 다음 러닝 연결은 같은 가명 키 안에서 `startedAt` 순으로 다시 계산한다.
- **Rationale**: FR-028·FR-039·DEC-011-03. 동의 판단은 서버 이력으로 하고 클라이언트 값만 믿지 않는다(001 research §7). job으로 분리해 sync 응답 시간을 늘리지 않는다.
- **Alternatives considered**: 앱이 학습용 기록을 만들어 올리는 방식은 가명 처리 전 데이터를 앱 경계에서 다루게 되고 철회 집행이 어렵다. 일 단위 batch는 철회 직전 수집 경계가 흐려진다.

## 21. 학습용 기록 — 담는 값

- **Decision**: FR-029 항목을 `startConditions`, `outcome`, `signals`, `recommendation`, `environment`, `nextRun` JSONB로 나눠 저장한다. 원본 러닝의 날짜·시각은 담지 않고 `sequenceIndex`(가명 키 안 순번), `dayOfWeek`, `startHourLocal`, `daysSincePrevious`만 둔다. FR-039의 동의·생성·갱신·보충·만료 관리 시각은 보존한다. 음성 안내는 `phraseKey`만, 피로 신호는 종류·원인 코드·근거 수치만 담는다. 심박은 평균·최대·드리프트 요약(있을 때)만 담는다.
  - 출처는 서버에 저장된 001 run 영역을 읽기만 한다: 005 체크인(`start.checkIn`의 pain·painAreas·fatigue), 006 GAP(`tracking.gapSplits`, 009가 확정하고 `gapSource` 표시)·날씨(`tracking.weather`)·음성 기록(`voiceLogs`), 008 피로(`fatigueSignals`, `fatigueEvaluation`), 009 추천 응답(report 영역). 항목별 매핑은 `TR_FIELD_MAP` 테스트로 고정한다.
- **Rationale**: FR-030 금지 항목(식별자·닉네임·좌표·연락처·사진)을 DTO에 필드 자체가 없게 만든다. 001 research §7의 외부 전송 날짜 제외 규칙과 맞춘다. 학습에는 순서와 간격이면 충분하다.
- **Alternatives considered**: 원본 run JSON 복사는 금지 항목이 섞일 위험이 크다. 심박 요약은 FR-029 목록에 없지만 US7.7·FR-039가 심박 보충을 말해 포함했다(spec 정합성 메모).

## 22. 학습용 기록 — 철회·보관·탈퇴

- **Decision**:
  - 001 서버가 동의 철회·탈퇴 커밋 뒤 발행하는 `ConsentWithdrawn`·`AccountDeletionRequested` `ApplicationEvent`를 011 `TrainingConsentListener`가 커밋 뒤(`AFTER_COMMIT`) 받는다. 수집 worker는 처리 때마다 동의·계정 상태를 다시 확인하므로 이벤트 처리 전에도 생성·보충은 막힌다.
  - 철회 이벤트를 받으면 해당 가명 링크에 `revokedAt`을 찍어 이후 생성·보충을 막는다. 1시간 간격 purge job이 `revokedAt`이 있는 링크의 학습용 기록·다음 기록 연결·대응표를 지운다. 기한은 서버 수신 후 24시간이다.
  - 보관 기간은 생성 후 2년(DEC-011-08 확정). `expiresAt = createdAt + 2y`이고 보충으로 늘리지 않는다. 만료 기록은 purge하고 다른 기록의 `nextRun` 연결에서도 뺀다.
  - 탈퇴 요청이 서버에 반영되면 즉시 생성을 멈추고, 001 purge(요청 + 30일)에 학습용 기록과 대응표를 포함한다. 철회와 겹치면 더 이른 기한을 쓴다.
  - 개별 원본 삭제는 학습용 기록을 지우지 않는다(동의가 유효할 때).
- **Rationale**: FR-031·FR-032·SC-007. offline 철회는 서버가 알 수 없으므로 앱은 001처럼 즉시 로컬 차단·전송 대기를 표시하고, 24시간은 서버 수신 시점부터 센다.
- **Alternatives considered**: 철회 즉시 동기 삭제는 대량 기록에서 요청을 오래 붙잡는다. soft delete는 "삭제"로 보기 어렵다.

## 23. 서버 API 범위

- **Decision**: 새 REST는 체중 기록(`GET /me/weights`, `POST /me/weights:sync`)과 이정표(`GET /me/distance-milestones`, `POST /me/distance-milestones:sync`) 네 개다. 001과 같은 mutationId 멱등, cursor 복원, 오류 형식을 쓴다. 학습용 기록 API는 열지 않는다. 체감 강도 후속 입력은 001 run sync의 report 영역(009 소유 use case)을 그대로 쓴다.
- **Rationale**: 다중 기기 복원이 필요한 011 소유 데이터만 서버에 둔다. 집계·열람 표시는 기기에서 끝난다.
- **Alternatives considered**: 체중을 profile에 배열로 넣으면 profile last-write 규칙과 충돌한다. 이정표를 run report에 넣으면 run 영역 소유권(009)이 섞인다.

## 24. 초안 값과 확인 필요 항목 정리

| 항목 | 값 | 상태·담당 |
| --- | --- | --- |
| 기본 체중·MET 표 | 65kg, 009 버전 | 초안 유지(DEC-011-07). 009가 관리 |
| 비교 대상 표·범위 | spec 표, 1/10~10배 | 초안 유지(DEC-011-09). `ComparisonTargetCatalog` 버전으로 관리 |
| 절반·1/3 판정 | 정수 % 50·33 | 임시 해석. spec 개정 시 교체 |
| 감량 속도 기준 | 주 1kg | 2026-11-16 폐기(S15P31E104-622) |
| 체중 범위·단위 | 30~200kg, 직접 입력 0.1kg | 초안(002·013과 같음) |
| 학습용 기록 보관 | 생성 후 최대 2년 | 확정(DEC-011-08) |
| 철회 후 삭제 | 서버 수신 후 24시간, purge 1시간 간격 | spec 확정값, 주기는 설계값 |
| 케이던스 유효 간격 | 10초 | 확인 필요(후속: 006) |
| 1km 구간 허용 오차 | 0.5m | 확인 필요(후속: 006) |
| 예상 기록 저장 | 001 계약 1.1.0 `MeasurementResult.estimatedTargetTimeMs`(003 저장, 011 읽기) | 확정 |
| 학습 저장소 분리 수준 | 같은 인스턴스, schema·role 분리 | 확인 필요(후속: 001/011 법무) |
| 목록 page·앨범 page | 30개, 16일 | 설계값 |
