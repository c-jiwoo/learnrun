# Contract: Health Connect 보충 수집

## 1. 권한

- 심박 읽기와 체중 읽기 권한을 따로 관리한다.
- 권한 거절은 watch 연결 상태를 `NO_PERMISSION`으로 만들지 않는다. watch 운동 측정 권한만 연결 상태에 영향을 준다.
- 권한이 없으면 설정 이동 경로를 제공하고 해당 보충 작업만 건너뛴다.
- Health Connect는 사용 목적 안내 화면이 선언되지 않은 앱의 권한 요청을 띄우지 않는다. phone 앱은 Android 13 이하용 `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` activity와 Android 14 이상용 `VIEW_PERMISSION_USAGE`·`HEALTH_PERMISSIONS` activity-alias를 같은 안내 화면으로 연결한다.
- 안내 화면은 심박은 끊긴 구간 보충에만, 체중은 프로필 현재 체중과 추이에만 쓴다는 것과 연결 해제·계정 삭제 때의 처리를 보여 준다.
- 종료 10분 뒤 재확인은 앱이 foreground가 아닐 때 worker가 하므로 `READ_HEALTH_DATA_IN_BACKGROUND`를 함께 요청한다. 이 권한이 없으면 백그라운드 재확인만 건너뛰고 다음 앱 실행 때 확인한다.

## 2. 심박 보충

- 완료 기록의 빈 심박 구간만 조회한다.
- 종료 뒤 10분 동안 새 값을 기다리고, 이후 값은 다음 앱 실행 또는 worker에서 다시 확인한다.
- 기존 watch 앱 샘플과 겹치면 watch 값을 유지한다.
- 보충 샘플 출처는 `HEALTH_CONNECT`이며 케이던스는 보충하지 않는다.
- 종료 기록 보충은 001 `TrackingSupplement`의 심박 보충 타입을 통해 저장한다. 현재 구현에는 이 타입이 없으므로 013 US3가 계약·저장 구현·회귀 테스트를 함께 추가한다.
- 기록 자체의 완료와 결과 표시는 Health Connect 응답을 기다리지 않는다.

## 3. 체중 가져오기

- 마지막 동기화 이후의 원본 식별자와 측정 시각을 읽는다.
- 같은 원본은 한 번만 반영하고 30kg 미만·200kg 초과는 제외한다. 원본의 수정·삭제 변경은 반영하지 않는다(011 체중 기록은 append-only, 011 data-model 1절).
- 모든 유효 원본은 011 추이 입력으로 전달한다.
- 001 프로필 현재 체중 반영은 011 `WeightRecordRepository`가 같은 트랜잭션에서 `CurrentWeightPolicy`(같은 날 직접 입력 우선)로 한다. 013은 port만 부르고 프로필을 따로 patch하지 않는다(011 contracts/android-records.md).
- 체중 데이터는 체중 줄이기 목표·스테이지 축을 만들지 않는다.

## 4. 개인정보

- 외부 동기화와 AI 전달은 001 동의 snapshot을 따른다.
- watch 연결 해제만으로 기존 심박·체중을 삭제하지 않는다.
- 계정 삭제 때 phone 저장값과 보충 동기화 토큰(`HealthConnectSyncStore.clear`)을 제거한다. 호출 연결은 T047 계정 삭제 정리에서 한다. watch 보관값은 [watch-transfer.md](watch-transfer.md)의 계정 삭제 요청·ACK 재시도 계약으로 제거한다.
