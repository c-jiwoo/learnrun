# Implementation Plan: 갤럭시 워치·Health Connect 연동

**Branch**: `013-galaxy-watch/spec` | **Date**: 2026-10-21 | **Spec**: [spec.md](spec.md)

**Input**: `specs/013-galaxy-watch/spec.md`의 User Story 1~6과 FR-001~FR-036 전체

> (2026-11-16, S15P31E104-622) "워치만"(`RunMode.WATCH`) 러닝 방식과 US6(FR-021~FR-026·FR-036), 심박 구간·최대 심박 추정(FR-031), 프로필 워치 연결 여부(FR-004)를 없앴다. 러닝 방식은 휴대폰만·휴대폰+워치 두 가지이고, 휴대폰+워치에서는 휴대폰이 페이스 안내를 낼 때 워치가 빠름·느림·범위 안을 진동으로 함께 알린다(FR-037, 메시지 protocol 1.4 `WatchPaceCue`). 아래의 WATCH 준비 전달·워치 단독 기록·전송·워치 배터리 경고 설명은 이전 설계다. `RunMode.WATCH`는 이전 기록 읽기용으로만 남는다.

## Summary

Wear OS 앱과 휴대폰 앱을 Data Layer로 연결해 워치 상태, 준비 정보, 제어 명령, 실시간 심박·케이던스, 종료 기록을 주고받는다. `PHONE_WATCH`에서는 휴대폰의 006 엔진이 기록을 소유하고 워치는 센서 값만 보낸다. `WATCH`에서는 005가 발급한 `runId`와 004가 준비한 `RunStartSnapshot`을 워치가 보관한 뒤 워치 엔진이 위치·심박·케이던스를 기록하고, 완료 기록을 휴대폰의 001 저장소로 넘긴다. WATCH 준비값이 없거나 오늘 것이 아니면 시작을 막으며 013은 WATCH용 ID나 스냅샷을 자체 생성하지 않는다. PHONE_WATCH는 휴대폰의 `PhoneWatchSessionBridge.confirm`에서 ID를 확정한 뒤 006이 같은 ID로 시작 조건을 준비한다.

심박 공백이 남은 기록의 ID는 계정별로 보관하고, 다음 앱 실행 때 모든 기록을 keyset 페이지로 확인한다. 7일·50건 같은 전체 대상 제한을 두지 않으며, 일부 보충·권한 없음·값 없음·조회 실패는 대기로 남긴다.

Health Connect는 실시간 수집 경로로 쓰지 않는다. 종료 뒤 심박 공백 보충과 체중 가져오기에만 사용한다. 워치가 없어도 휴대폰 러닝은 독립적으로 동작해야 한다.

## Technical Context

- **Language/Version**: Kotlin 2.2.20, JDK 21, JVM target 17
- **Primary Dependencies**: 기존 Hilt·Coroutines/Flow·Room·WorkManager·Compose, Wear Compose. Wear OS 통신과 센서는 공식 Data Layer·Health Services SDK, 휴대폰 보충 수집은 공식 Health Connect SDK를 사용하며 정확한 버전은 구현 시 compileSdk 37과 호환되는 버전으로 고정한다.
- **Storage**: 휴대폰은 기존 001 `RunRecord`·프로필 저장소를 사용한다. 워치는 전송 전 기록, 준비 정보, 연결 끊김 버퍼와 전송 상태를 로컬에 보관한다. 탈퇴 요청 ID와 ACK 상태는 사용자 데이터와 분리된 phone 기기 저장소에 둔다.
- **Testing**: JUnit 5, kotlinx-coroutines-test, Turbine, Robolectric/Compose UI 테스트, phone·wear instrumentation, fake Data Layer·Health Connect adapter, 실기기 현장 테스트
- **Target Platform**: Android phone minSdk 28, Wear OS 앱 minSdk 30(갤럭시 워치4 이후)
- **Project Type**: Android 멀티 모듈 phone + Wear OS 앱
- **Performance Goals**: 실시간 샘플 95%가 측정 뒤 5초 안에 도착, 시각 보정 오차 2초 이내 99%, 앱 실행 뒤 체중 반영 10초 이내(워치 단독 60분 배터리 소모 40% 이하는 2026-11-16 "워치만" 폐기로 뺐다)
- **Constraints**: 오프라인 기록 보존, 새 외부 서버 API 없음, 워치 부재 시 phone 기능 영향 없음, WATCH handoff의 ID·스냅샷 누락/불일치/날짜 불일치 차단, 오프라인 탈퇴 요청의 ACK 기반 재시도, 체중은 정보로만 수집하고 목표·스테이지 축으로 제공하지 않음
**Scale/Scope**: User Story 6개, FR-001~FR-037, SC-001~SC-010(2026-11-16 US6·FR-004·FR-021~FR-026·FR-031·FR-036·SC-008~SC-010 삭제, FR-037 추가). 여러 미전송 기록을 시작 순서대로 재전송한다.

## Constitution Check

*GATE: Phase 0 전과 Phase 1 설계 후 모두 확인한다.*

| 원칙 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `docs/conventions/`, constitution, 001·005·006 관련 코드와 문서를 확인했다. |
| II. spec·Jira 우선 | PASS | PASS | 전체 spec을 기준으로 plan·tasks를 맞췄고 Epic·Phase Jira 키를 tasks.md에 기록했다. |
| III. 브랜치·통합 | PASS | PASS | `013-galaxy-watch/spec`에서 작업하며 rebase·force push를 쓰지 않는다. |
| IV. 이름·커밋 단위 | PASS | PASS | Setup·Foundational·US1~US6·Polish phase와 독립 커밋 가능한 task로 나눈다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 코드 식별자와 플랫폼 고유명은 원문을 유지한다. |

설계 후 재검토 결과, 기존 모듈 경계를 유지하고 001·005·006의 타입을 복제하지 않는다. 헌법 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation

```text
specs/013-galaxy-watch/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── watch-prerun.md
│   ├── watch-live.md
│   ├── watch-transfer.md
│   └── health-connect.md
├── tasks.md
└── checklists/requirements.md
```

### Source Code

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/watch/
│   ├── WatchStatus.kt
│   ├── WatchStatusProvider.kt
│   ├── WatchPrepSender.kt
│   ├── WatchCapabilities.kt
│   ├── WatchConnection.kt
│   ├── WatchProtocol.kt
│   ├── WatchSampleMerge.kt
│   └── WatchTransfer.kt
├── core/data/src/main/kotlin/com/learnrun/core/data/watch/
│   ├── PhoneWatchConnection.kt
│   ├── WatchDataLayerClient.kt
│   ├── WatchLiveDataSource.kt
│   ├── WatchRecordImporter.kt
│   ├── WatchAccountDeletionCoordinator.kt
│   └── WatchBackfillCoordinator.kt
├── core/data/src/main/kotlin/com/learnrun/core/data/health/
│   ├── HealthConnectPermissionStore.kt
│   ├── HealthConnectHeartRateReader.kt
│   └── HealthConnectWeightReader.kt
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/watch/
│   ├── FakeWatchStatusProvider.kt
│   ├── FakeWatchPrepSender.kt
│   ├── FakeWatchDataLayer.kt
│   └── WatchScenarios.kt
├── feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/watch/
│   └── WatchSettingsScreen.kt
├── app/src/main/kotlin/com/learnrun/app/watch/
│   ├── WatchSyncWorker.kt
│   └── WatchModule.kt
├── app/src/main/kotlin/com/learnrun/app/health/
│   └── HealthPermissionRationaleActivity.kt
└── wear/src/main/kotlin/com/learnrun/wear/
    ├── connection/
    ├── sensor/
    ├── run/
    ├── storage/
    └── ui/
```

파일명은 책임 경계를 보여 주는 계획이며, 구현 시 기존 패키지와 충돌하면 해당 phase 안에서 최소 범위로 조정한다.

**Structure Decision**: 기기와 무관한 상태·프로토콜·병합 규칙은 `core:domain`에 둔다. 휴대폰의 Data Layer·Health Connect·001 저장 연동은 `core:data`, 설정 화면은 `feature:foundation`, 주기 작업과 DI는 `app`이 맡는다. 워치 센서·로컬 기록·화면은 `wear` 안에 둔다. 006이 이미 제공한 `WatchLiveData`를 013이 구현하며 새 실시간 입력 port를 만들지 않는다.

## Phase Design

- **Setup**: 공식 SDK 의존성, 권한, phone/wear 테스트 기반을 준비한다.
- **Foundational**: 005가 먼저 사용할 `WatchStatusProvider`, `WatchPrepSender`, Fake와 공통 프로토콜 기본형을 제공한다.
- **US1**: 연결·지원 모델·권한 상태와 설정 화면을 완성한다.
- **US2**: `PHONE_WATCH` 실시간 센서 전송과 006 `WatchLiveData` 연결을 완성한다.
- **US3**: 001의 종료 기록 심박 보충 계약을 확장하고, 연결 끊김 재전송과 Health Connect 심박 보충을 완성한다.
- **US4**: Health Connect 체중을 011 입력 경계에 전달한다. 프로필 현재 체중 반영은 011이 한다.
- **US5**: 권한 회수·앱 삭제·연결 끊김 중에도 phone 기록을 유지하고 사용자 안내를 제공한다.
- **US6**: (2026-11-16 삭제, S15P31E104-622) `WATCH` 준비 수신, 워치 단독 기록·복구·전송, 휴대폰 저장·결과 연결을 완성한다. 대신 휴대폰+워치 페이스 진동(FR-037)을 더했다.
- **Polish**: 전체 계약·성능·배터리·실기기 시나리오를 검증한다.
