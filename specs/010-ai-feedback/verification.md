# 010 검증 결과

## 2026-10-27 US4 감춤 처리 — T056·T062

범위는 S15P31E104-214의 앱 감춤 처리다. US4 전체나 T070의 quickstart 1~34 전체 시나리오 검증 완료를 의미하지 않는다. 서버 운영자 API·90일 보관 정리와 Polish는 별도 작업으로 남아 있다.

### 수정 전 재현

- fake 감춤 응답을 실제 저장소로 받으면 Room 문장이 지워지고 `Empty(HIDDEN)`이 되는 기본 동작은 확인했다.
- 지연된 GENERATED polling 응답이 HIDDEN 증분 조회 뒤 도착하면 이전 문장이 되살아났다. 낮은 revision 응답과 같은 revision 재전송도 기존 값을 덮어썼다.
- `FeedbackResultOrderingTest`의 세 시나리오가 수정 전 assertion 실패, 수정 후 통과하는 것을 확인했다. 감춤은 해제하지 않는 API 계약도 함께 검증했다.
- Room의 실제 스레드 작업을 기다리는 polling 테스트는 `Dispatchers.Default`에서 실행했다. 가상 시간이 먼저 8초를 진행해 조회를 취소하던 초기 테스트 구성은 수정했다.

### 최종 자동 검증

[quickstart.md](quickstart.md)의 US4 감춤 자동 검증 명령으로 실행했다. 최종 JUnit XML 기준 총 **88회**, 실패·오류·건너뜀 0건이다. 공통 테스트를 두 Android variant에서 실행한 횟수를 포함하며, 중간 실패와 재실행 횟수는 합산하지 않았다.

| 모듈·variant | 실행 수 | 범위 |
| --- | ---: | --- |
| core:data / fakeDebug | 39 | feedback package 전체 37개, RecordDetailAssemblerTest의 LATE_FEEDBACK 2개 |
| core:data / serverDebug | 28 | feedback package의 공통 저장소·조회·동의·API·응답 순서 검증 |
| feature:feedback / debug | 12 | AI 자리 상태 전이·감춤·표시 시간 회귀 |
| feature:report / debug | 8 | ResultSectionsTest: READY 문장, HIDDEN·EXPIRED 접힘 등 |
| feature:records / debug | 1 | RecordsListDetailTest의 LATE_FEEDBACK: 표시된 문장이 감춤 후 제거됨 |

- core:data·feature:feedback의 이번 브랜치 변경 Kotlin 파일에 한정한 ktlint 검사 통과. 임시 init script로 검사 대상을 제한했으며 저장소 전체 검사 통과는 아니다.
- 저장소는 실제 DefaultFeedbackRepository·Room in-memory, API는 fake 또는 제어 가능한 대역, 화면은 Robolectric을 사용했다. 기록 상세의 실제 010 Room reader 연결도 확인했다.
- serverDebug는 Android 데이터 모듈 variant다. 서버 HTTP 왕복·운영자 감춤 API 호출·실기기 수동 검증·원격 CI는 실행하지 않았다.
- 이전 임시 Gradle 변환 캐시에서 결과 디렉터리 누락 경고가 반복돼 해당 실행을 중단했다. 새 임시 Gradle 사용자 홈에서 최종 검증했으며, 기존 캐시·사용자의 Gradle 설정·SDK 설정은 변경하지 않았다.

### 문서 정리

- plan·research·data-model의 요청 생성 시점을 report 커밋 뒤 새 트랜잭션으로 통일했다.
- 실제 migration V24, SC-008, 서버 CoachRuleCheck의 별도 구현과 일관성 확인 이슈를 반영했다.
- 이미 연결된 011 기록 상세의 미완료 연동 노트를 정정하고, 감춤 응답의 revision 병합 규칙을 Android 계약에 적었다.
- quickstart의 설정 prefix·variant 테스트 명령을 바로잡고 이번 선택 검증 명령을 추가했다.
