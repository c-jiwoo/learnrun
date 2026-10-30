# Implementation Plan: 기반 — 계정·권한·동의·공통 계약

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/001-foundation/spec.md`의 2026-10-19 공통 계약 개정까지 반영한다. 2026-10-22에 EC2 구성(완료된 Phase 1 변경, research 12절)을 더했다. 공통 계약은 1.1.0이다(002~012 요청을 선택 필드로 더한 minor 개정, [research.md](research.md) 11절). 2026-10-30에 US7 기록 초기화를 더했다. 서버 `profile/AccountResetService`·`POST /me/data-reset-challenges`·`POST /me/data-reset`, `users.data_reset_at`·`deletion_challenges.purpose` migration, 앱 `AuthRepository.requestDataReset`·`confirmDataReset`과 설정 > 프로필 확인 시트를 쓴다(research 4절, data-model 18절).

## Summary

001은 FOUNDATION plan이다. 계정·권한·동의와 공통 데이터의 저장·동기화·검증 방식을 여기서 확정하고, 002~012 plan은 이 결정을 참조한다. 013·014도 같은 엔티티 계약을 쓴다. 후속 plan은 자기 기능의 규칙만 더하며 공통 기술 선택이나 모델을 다시 정의하지 않는다. 사용자 결정에 따라 001~012의 12개 plan을 한 MR로 제출한다.

휴대폰은 Kotlin + Jetpack Compose, Galaxy Watch는 Kotlin + Compose for Wear OS로 만든다. 순수 Kotlin 모델·규칙과 repository 인터페이스를 공유하고 Room을 앱 조회의 기준으로 삼는다. Java Spring Boot + PostgreSQL 서버는 Google 인증, 동의 검증, 다중 기기 복원, 외부 LLM 전송을 맡는다. 기록은 시작할 때 UUID를 발급하고 outbox로 재전송한다. 시작 조건과 확정 결과는 현재 프로필이 바뀌어도 유지한다.

## Technical Context

**Language/Version**: Android는 Kotlin 2.2.20, 서버는 Java 21(2026-10-20 Kotlin에서 변경, research 2절). JDK 21 toolchain, 서버 Java release 21, Android JVM target 17과 core library desugaring. Spring Boot 3.5.x(초기 3.5.16), PostgreSQL 16 유지보수 패치. Kotlin·Compose compiler 버전을 맞추고 구현 시 version catalog와 lockfile에 고정한다.

**Primary Dependencies**: Jetpack Compose, Compose for Wear OS, Hilt, Coroutines/Flow, Room, WorkManager, Retrofit + OkHttp + kotlinx.serialization, Credential Manager, Wear Data Layer, Health Connect. 서버는 Spring MVC·Security·Data JPA, Jackson, Lombok, Flyway. 서버 DTO·값 객체는 Java `record`, JPA 엔티티·서비스의 반복 코드는 Lombok이고 코드 스타일 검사는 Spotless(google-java-format)다. GMS는 서버 `FeedbackProvider` port 뒤에서 010이 연결한다. FCM은 012의 알림 전송 수단이다.

**Storage**: 휴대폰·워치 Room, 서버 PostgreSQL 16. 사용자별 로컬 저장소와 outbox를 분리한다. 토큰은 Android Keystore로 보호하고 DB·로그에 평문으로 남기지 않는다. 서버에는 refresh JWT 해시와 session 상태를 보관한다. 표·관계·필드 소유권은 [data-model.md](data-model.md)에 둔다.

**Testing**: JUnit5, kotlinx-coroutines-test/Turbine, Robolectric·Compose UI test·Room in-memory, Testcontainers(PostgreSQL 16), OpenAPI 요청·응답 계약 검사. Android instrumentation은 AndroidJUnitRunner/JUnit4 어댑터를 쓴다. fixture는 006 없이 002~014가 쓴다.

**Target Platform**: phone minSdk 28, compileSdk/targetSdk 37(Android 17 안정판). Galaxy Watch는 Wear OS 3 이상(API 30 이상)을 초기 지원 범위로 두고 SDK 호환성을 별도 검증한다. Health Connect는 phone에서 provider·설치·권한을 검사한다. iOS는 MVP1 범위 밖이다. 서버는 Linux/JDK 21이다.

**CI/CD**: Jenkins(EC2)에서 돌리고 GitLab CI는 쓰지 않는다. `dev` 대상 MR 생성·갱신 때는 소스 브랜치에 최신 `dev`를 합친 결과에서 바뀐 모듈(`android/`, `server/`, `shared/`·`Jenkinsfile` 변경 시 둘 다)만 빌드·테스트하고, `dev` 머지 때 바뀐 모듈을 빌드해 서버는 EC2 개발 서버에 배포(health 실패 시 이전 이미지 유지), 앱은 APK를 Jenkins artifact로 보관한다. 결과는 GitLab commit status로 MR에 표시하고 Mattermost로 알린다. EC2는 nginx·Tailscale을 호스트에 두고 Jenkins·개발 서버(PostgreSQL + API)를 Docker로 띄운다. 공개는 `/api/`와 GitLab webhook 경로뿐이고 Jenkins UI·DB 같은 관리 콘솔은 Tailscale로만 들어가며, 설정은 저장소 `infra/`에서 관리하고 서버는 pull만 한다([research.md](research.md) 12절).

**Project Type**: Android phone·watch + REST API monorepo. MVVM + 단방향 상태 흐름. `ViewModel → use case/repository → Room`으로 읽고 동기화 결과도 Room을 거쳐 UI에 전달한다. feature에서 Retrofit·DAO를 직접 호출하지 않는다.

**Performance Goals**: SC-001 가입 2분 이내 완료율 90%, SC-002 복원 일치율 100%, SC-003 권한 허용률 85%, SC-004 거절 안내율 100%, SC-006 연결 후 5분 이내 동기화·유실 0건. 비율 지표는 사용자 검증으로 측정한다. 5분은 정상 네트워크·서버와 OS 실행 허용 조건에서 검증한다. Doze·강제 중지에서는 WorkManager만으로 보장할 수 없어 대기 상태와 지연을 표시한다.

**Constraints**: FR-019 offline-first, FR-025 시작 조건·달력 소속 불변, 만 14세 미만 가입 차단, 삭제 요청 즉시 로그인 차단·30일 뒤 개인 데이터 삭제. LLM·학습 외부 전송에서 위치·이름·연락처를 서버가 제외한다. 지도·법무·GMS·배터리 정책의 외부 확인 사항에는 [research.md](research.md)의 임시 기본값을 적용한다.

**Scale/Scope**: 6개 User Story, FR-001~027, SC-001~009, 공통 엔티티 16개 항목. 트래픽 규모는 명세에 없어 임의의 사용자 수를 전제로 분산 서비스를 도입하지 않는다. 단일 서버·DB로 시작한다. 샘플 간격·운동 판정 수치·지도·AI 프롬프트·XP는 해당 후속 spec이 정한다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/` 전부, 헌법·001 명세를 읽었다. Cushion 라이브러리 지정은 없다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 001의 plan 단계다. 코드·Jira는 변경하지 않는다. 구현 전 tasks의 phase Jira 키를 확인한다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks` 확인. 상위 최신 병합은 통합 전에 별도 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 12개 plan 단일 MR은 사용자의 명시적 지시로 따르며 phase별 구현 MR 규칙을 바꾸지는 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·라이브러리·경로는 English 식별자를 유지한다.|
| 산출물 위치·범위 | PASS | PASS | spec-kit 산출물은 레포에 둔다. `specs/001-foundation/` 밖에는 쓰지 않으며 spec 원문도 유지한다. |
| 공통 계약·검증 | PASS | PASS | 엔티티·REST·Android port·fixture·인수 검증을 연결했다. 1.1.0 추가 필드와 완료 이벤트·서버 도메인 이벤트도 data-model·contracts·tasks에 같이 반영했다. 외부 확인 항목에는 담당 후속 spec과 임시 동작이 있다. |

2026-10-22 EC2 구성 변경은 완료된 Phase 1(S15P31E104-83)의 변경이라 `docs/conventions/jira.md` C3으로 처리한다. tasks에 새 체크박스를 더하고 `/speckit-jira`로 변경 Task를 만든 뒤 구현한다.

기존 plan 템플릿의 절 구조를 사용했다. `.specify/extensions.yml`이 없어 전후 hook은 없다. 적용 범위 내 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/001-foundation/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── openapi.yaml
│   └── android-interfaces.md
└── checklists/requirements.md
```

### Source Code (repository root)

아래는 구현할 실제 경로의 설계다. 현재 레포에는 Gradle 앱·서버 구현이 없으며 이번 작업에서는 생성하지 않는다.

```text
android/
├── gradlew / gradlew.bat / settings.gradle.kts
├── gradle/libs.versions.toml
├── app/                         # phone 진입점·탭·설정·DI
├── wear/                        # watch 진입점·서비스·Data Layer
├── core/
│   ├── domain/                  # 순수 Kotlin 엔티티·stage/judgement/scoring·port
│   ├── data/                    # Room·outbox·Retrofit·WorkManager·repository 구현
│   ├── designsystem/            # Compose 테마·공통 UI
│   └── fixtures/                # 샘플·fake 구현(debug/test 전용)
└── feature/
    ├── foundation/              # 001 계정·권한·동의
    ├── onboarding/              # 002
    ├── assessment/              # 003
    ├── stage/                   # 004
    ├── prerun/                  # 005
    ├── tracking/                # 006
    ├── interval/                # 007
    ├── fatigue/                 # 008
    ├── report/                  # 009
    ├── feedback/                # 010
    ├── records/                 # 011
    ├── engagement/              # 012
    └── watch/                   # 013 phone 연동
server/
├── gradlew / gradlew.bat / build.gradle.kts
├── compose.yaml                 # PostgreSQL 개발 환경
└── src/
    ├── main/java/com/learnrun/
    │   ├── auth/ profile/ consent/ run/ stage/
    │   ├── feedback/            # port와 GMS adapter
    │   └── shared/              # 오류·시각·계약 버전
    ├── main/resources/db/migration/
    └── test/                    # 단위·Testcontainers·계약 테스트
shared/coach/coach-rules.json     # 단일 문구 규칙 원본
server/Dockerfile                 # 개발 서버 이미지(bootJar)
Jenkinsfile                       # 바뀐 모듈만 빌드, dev 배포
infra/                            # EC2 설정(서버는 pull만 한다)
├── nginx/                        # 호스트 nginx: 80(certbot·리다이렉트), 443(/api/, GitLab webhook)
├── jenkins/                      # Jenkins Docker 이미지·JCasC·compose
└── dev-server/                   # PostgreSQL + API compose, deploy.sh(실패 시 되돌림)
```

**Structure Decision**: `core/domain`은 Android·Room·Spring에 의존하지 않는다. `scoring`은 범위 안 시간 비율과 변동 폭 계산이며 삭제된 점수·별을 복원하지 않는다. 서버는 Android 모듈을 가져오지 않고 OpenAPI와 공통 fixture로 의미 일치를 검증한다. `core/data`의 플랫폼 adapter를 주입하며 watch에서 phone 전용 Health Connect를 호출하지 않는다.

서버 없이 Room + fake API로 온보딩·목표 예약·stage 규칙·준비·추적·인터벌·피로 감지·리포트·기록 조회·XP·권한 안내·코치 검사·watch 전달을 개발할 수 있다. 실제 Google 검증, 다중 기기 복원, refresh 회전·삭제 차단, 동의 최종 집행, GMS 연동은 서버가 필요하다. MVP1(001~013)은 FCM을 쓰지 않는다. 012 달리기 알림은 로컬 알람이고(012 research R6·R13), FCM은 014(MVP2) 친구 알림이 쓸 때 014가 정한다. fake는 같은 repository 계약을 구현하며 운영 보장을 대신하지 않는다. 홈·탭·설정 그룹은 FR-026/027 그대로 구성하고 첫 유효 측정 전에는 stage를 생성하지 않은 잠금 화면을 보여 준다.
