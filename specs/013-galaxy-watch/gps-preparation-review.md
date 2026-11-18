# 359 GPS 준비·복구 통합

> (2026-11-16, S15P31E104-622) "워치만" 러닝 방식을 없애 아래 WATCH 준비·워치 GPS 측정 내용은 당시 검토 기록으로만 남긴다.

## 기준과 출처

- 기준: `origin/dev`의 `0ddda2ccb`(358·395·396 반영).
- 기존 359 `0cadf2868`은 `chore/S15P31E104-359-backup-20261102`에 보관한다.
- 팀원 384 `e2187b344`의 서비스 사용 수 관리, 준비 실패 후 재준비, 60초 대기 안내를 참고해 현재 구조에 통합한다. 해당 브랜치·MR !359·Jira 384는 변경하지 않는다.
- 385의 종료 샘플 flush·기록 전송·Activity 수명 변경은 포함하지 않는다.

## 변경 기준

1. GPS 준비는 LOCATION 서비스의 실제 승격 응답을 받은 뒤 시작한다. WATCH는 HEALTH와 LOCATION, PHONE_WATCH는 HEALTH를 사용하며 각각의 사용이 끝날 때만 해제한다. 승격 실패·취소 시 획득을 되돌린다.
2. 현재 dev의 센서 호출 직렬화·요청별 콜백 등록 확인을 유지한다. 해제된 콜백의 늦은 이벤트는 무시한다.
3. 준비 중단·등록 실패는 FAILED, 위치 기능 꺼짐은 LOCATION_OFF로 구분한다. 단순 탐색은 SEARCHING이며 60초 뒤 SEARCHING_SLOW 안내로 바꾼다. 60초 경과를 GPS 성공으로 처리하지 않는다.
4. 명시적 재시도와 모드 전환은 이전 준비 작업의 취소·센서·서비스 정리 완료를 기다린다. 정리 작업은 controller 잠금을 재획득하지 않아 모드 전환과 교착하지 않게 한다.
5. WATCH 시작 시에는 측정용 서비스가 준비용 서비스를 이어받는다. PHONE_WATCH 시작·종료 후에는 358의 기존 준비값 무효화·NoPrep 복귀와 396의 최대 심박·게이지를 유지한다.

`prepareExerciseAsync` 응답 상한 15초와 센서 정리 상한 5초는 기존 359·358에서 가져온 잠정값이다. GPS 위치 확보를 15초로 제한한다는 의미가 아니며 실기기 검증 후 조정한다.

## 원인 확인용 로그

`watch_gps phase=`로 다음 단계를 구분한다. 좌표·생년·심박 원본은 로그에 쓰지 않는다.

- `service_ready`: 위치 서비스 실제 승격 확인
- `callback_registered`: 측정 서비스 콜백 등록 확인
- `prepare_accepted`: GPS 준비 API 응답 완료(위치 확보 성공과 다름)
- `availability`: GPS 가용 상태
- `first_location`: 첫 위치 데이터 수신과 정확도
- `prepare_ended`: 준비 도중 운동 세션 종료와 종료 사유

## 검증과 남은 일

서비스 응답 대기·사용 수·실패/취소 복원, GPS 실패·재시도·위치 꺼짐·60초 안내, 모드 전환 시 정리, 이전 콜백 무시와 기존 심박 표시를 자동 테스트한다.

2026-11-02 로컬 검증 결과:

- `:wear:testServerDebugUnitTest`에서 `WearRunControllerTest`, `ForegroundLeasesTest`, `WearPhoneWatchRegistrationTest`, `WearStartCoordinatorTest`, `WearMessageRouterTest`, `PhoneWatchDisplayTest`를 선택 실행해 78개가 통과했다.
- 마지막 위치 설정 변경 경계 보완 후 `WearRunControllerTest` 24개를 다시 실행해 모두 통과했다. 이전 실행 대비 테스트 1개가 추가됐다.
- 최종 `:wear:assembleServerDebug`, `:wear:ktlintCheck`, `git diff --check`가 통과했다. 테스트의 코루틴 실험 API opt-in 경고는 남아 있다.
- 새 APK를 기기에 설치하거나 실제 GPS 수신을 검증하지 않았다.

이 변경만으로 실제 GPS 미수신 원인을 확정하거나 해결했다고 표시하지 않는다. 실제 워치에 설치 후 WATCH 준비 상태에서 위 단계 로그와 시스템 GPS 상태를 함께 수집하고, 화면 켜짐·꺼짐과 야외 수신·정확도·모드 전환을 확인해야 한다. 실내 또는 준비 실패를 우회해 READY로 만드는 변경은 하지 않는다.

참고: [Android ExerciseClient 준비·서비스 수명](https://developer.android.com/health-and-fitness/health-services/active-data), [location 서비스 조건](https://developer.android.com/develop/background-work/services/fgs/service-types#location).

## MR !381 리뷰 보완

- 같은 준비값의 FAILED는 일반 화면 갱신·전송 완료로 지우지 않고 명시적 재시도까지 유지한다. 위치 설정을 켜고 복귀한 경우는 다시 준비할 수 있다.
- 준비 취소는 콜백을 정리한 뒤 취소를 전파하고, 실제 준비 실패 상태로 기록하지 않는다.
- 서비스 해제 적용 오류는 기록하고 다음 서비스 변경에서 재확인한다. 취소는 일반 오류처럼 삼키지 않는다.
- 콜백과 콜백이 읽는 정확도·첫 위치 수신 플래그의 스레드 가시성을 보완한다. 복합 상태의 원자적 처리를 보장하는 수단으로 사용하지 않는다.
- 서비스 승격 실패·측정 시작 취소, 실패 상태 유지·위치 설정 복귀, 해제 실패 후 복원, 준비 취소 회귀 테스트 6개를 추가했다. 관련 세 클래스 48개 테스트와 워치 APK 빌드가 통과했다.
- 이 보완 APK는 기기에 설치하지 않았다. 실제 GPS 미수신 원인이 해결됐다는 의미는 아니다.
