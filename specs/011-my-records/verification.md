# 011 구현 검증 기록

## 2026-10-27: 남은 실제 port 연결 확인

이 기록은 Phase 3·5의 잔여 연동과 Phase 10 T096의 일부를 확인한 결과다. 전체 Phase 10이나 T103의 quickstart 명령 네 개를 완료했다는 뜻은 아니다.

### T031: 실제 보상 헤더

- 012의 !153에서 연결한 `EngagementRecordsModule.recordsRewardSource`가 실제 `XpRepository.observeTotal`·`StreakRepository.observe`를 읽는다. `MainActivity`와 `LearnRunNavHost`를 거쳐 011 헤더로 전달하며, 주간 완료 수/N은 004 안내를 사용한다.
- 새 계산이나 임시 보상 값을 추가하지 않았다. 기존 `EngagementRecordsRewardsTest` 2건과 `RecordsListDetailTest` 15건을 실행해 보상 전달·로그아웃·헤더 표시·주간 초과 달성 표시 등 기존 정상 흐름을 확인했다. 실패·오류·건너뜀은 모두 0건이다.
- 아래 후속 항목과 함께 실행한 로컬 검증이며, 실기기·전체 CI 결과를 뜻하지 않는다.

### T032: 상세 XP와 그래프 연결

- 상세 조회에 필요한 `RecordXpReader`의 실제 binding이 없어 저장된 XP도 결측으로 표시되던 경로를 보완했다. app provider가 012 `XpRepository.observeRunAward`의 저장된 사유·금액을 그대로 전달한다. 적립 없음은 null을 유지하고 후속 보충도 관찰한다. 보상 지급·판정·run 원본은 수정하지 않는다.
- 새 `EngagementRecordsXpIntegrationTest` 2건은 실제 Room → `XpAwardStore` → `DefaultXpRepository` → app provider → 상세 조회의 초기 결측·적립·보충·원본 보존과, 활성 조회 중 계정 전환·로그아웃 격리를 확인한다. 새 규칙이나 허용·거절 조건을 추가한 작업은 아니다.
- 009 !210·!211의 지표 화면 연결은 이미 존재한다. 새 `RecordsGraphIntegrationTest` 1건은 실제 `LearnRunNavHost`의 상세 버튼 → `ReportRoutes.METRICS`의 같은 runId → 뒤로 가기 → 같은 상세·열람 출처를 확인한다. 지표 화면 본문은 가벼운 콜백을 사용하므로 전체 009 차트 렌더링 검증은 아니다.
- 011 FR-036과 012 run별 XP 조회 계약을 실제 저장소·소비 경로와 대조했다. 기존 `RecordDetailAssemblerTest` 10건도 함께 통과했다.
