> 2026-11-13(S15P31E104-550): 014 친구 기능을 제거했다. 아래 친구 관련 결정·완료 작업은 당시 기록이다. 친구 탭·설정·MVP2 플래그·집계는 없어졌고, FCM 기기 등록·발송은 018 주간 리포트용 공용 push 패키지에 남긴다.

﻿# 001 공통 기술 결정

기준일: 2026-10-19. 사용자 확정 선택과 이번 설계의 기본값을 구분했다. 후속 plan은 이 문서를 참조한다.

## 1. 앱 플랫폼과 버전

- **Decision**: 사용자 확정대로 phone은 Kotlin + Jetpack Compose, watch는 Kotlin + Compose for Wear OS. 초기 고정값은 Kotlin 2.2.20, JDK 21, phone minSdk 28, compileSdk/targetSdk 37이다. Android 바이트코드는 JVM 17, `java.time`은 desugaring한다. Health Connect와 Wear Data Layer를 쓴다.
- **Rationale**: foreground service·GPS·센서·TTS·메트로놈이 핵심이다. MVP1에 iOS가 없어 네이티브 기능을 직접 쓰는 편이 단순하다. [Android 17 SDK 설정](https://developer.android.com/about/versions/17/setup-sdk)과 [정식 출시](https://android-developers.googleblog.com/2026/06/Android-17.html)를 기준으로 API 37을 골랐다. [Kotlin 2.2.20](https://kotlinlang.org/docs/whatsnew2220.html)은 최신 버전 추종보다 초기 조합의 재현성을 우선한 선택이다.
- **Alternatives considered**: React Native는 foreground service·센서·Wear Data Layer·Health Connect bridge 관리가 추가되고 iOS 이점도 없어 제외했다. Flutter도 같은 이유로 제외했다. KMP로 iOS를 준비하는 작업은 범위 밖이다.

Health Connect SDK 자체는 API 26부터지만 실제 이용은 API 28 이상과 Google Play services가 필요하다. Android 14 이상은 시스템 모듈, 13 이하는 별도 앱이므로 `getSdkStatus()`와 개별 권한을 확인한다. [시작 가이드](https://developer.android.com/health-and-fitness/health-connect/get-started), [지원 환경](https://developer.android.com/health-and-fitness/health-connect/availability).

## 2. 서버와 DB

- **Decision**: 사용자 확정대로 Java Spring Boot 3.x + PostgreSQL 16. 기본은 Boot 3.5.16, Java 21, MVC·JPA·Flyway다. 처음에는 Kotlin Spring Boot로 정하고 001을 Kotlin으로 구현했으나, 2026-10-20 사용자 결정으로 서버만 Java로 바꾸고 이미 머지한 001 서버 코드와 테스트를 Java로 다시 작성한다(tasks.md T144~T151). Android는 Kotlin 그대로다. DTO·값 객체는 Java `record`, JPA 엔티티·서비스의 반복 코드는 Lombok(`@Getter`, `@RequiredArgsConstructor` 등)을 쓰고, 서버 코드 스타일 검사는 ktlint 대신 Spotless(google-java-format)다. 빌드 스크립트는 `build.gradle.kts`(Gradle Kotlin DSL)를 유지한다. Kotlin `suspend` port는 Java 일반 메서드(동기)로 바꾼다. PostgreSQL 16.x 보안 패치를 반영한다.
- **Rationale**: 계정·동의·기록 저장에 트랜잭션과 유일성 제약이 필요하다. 단일 앱을 도메인 package로 나누면 충분하다. [Boot 3.5 요구사항](https://docs.spring.io/spring-boot/3.5/system-requirements.html), BOM 정렬과 JUnit5를 쓴다.
- **Alternatives considered**: Boot 4는 사용자 지정 3.x 범위 밖이다. WebFlux·microservice·MongoDB는 초기 규모에서 복잡도가 더 크다. 서버는 Jackson, 앱은 kotlinx.serialization을 사용하되 wire 계약을 동일하게 검사한다. 서버를 Kotlin으로 두는 안은 처음 선택이었지만 2026-10-20 Java로 바꿨다. 한 서버에 Kotlin과 Java를 섞는 안은 빌드·스타일 도구가 둘이 되고 002~014 서버 코드의 기준이 흐려져 제외했다.

## 3. 앱 구조와 서버 없는 개발

- **Decision**: MVVM + 단방향 상태, Hilt, Coroutines/Flow, Room, WorkManager, Retrofit + OkHttp + kotlinx.serialization. `core/domain`에 port·순수 규칙, `core/data`에 구현, `feature/*`에 화면·use case를 둔다.
- **Rationale**: UI가 Room만 읽으면 offline·online 화면이 갈리지 않는다. phone/watch는 같은 rule engine을 쓰고 장치 접근만 adapter로 분리한다. fake API + 실제 Room으로 저장·복구·재시도까지 서버 없이 검증한다. 서버가 필요한 작업은 plan의 구조 결정과 Android 계약에 구분했다.
- **Alternatives considered**: Ktor client도 가능하지만 Android 중심의 Retrofit·OkHttp를 선택했다. 화면의 직접 HTTP 호출과 feature별 repository 중복 정의는 FR-019와 fake 교체를 어렵게 한다.

## 4. 인증·나이·삭제

- **Decision**: Credential Manager의 Google ID token을 서버가 검증하고 자체 access/refresh JWT를 발급한다. 서명·issuer·audience·expiry·challenge nonce를 검사하며 Google `sub`를 계정 키로 쓴다. access 15분, refresh 30일과 매번 회전을 기본값으로 둔다. 서버는 매 요청 계정·session 폐기 상태를 검사한다.
- **Rationale**: 앱은 Google token을 자체 access token처럼 쓰지 않는다. 새 가입은 닉네임·생년월일·필수 동의를 한 트랜잭션으로 검증한 뒤 만든다. Google token이 생일을 제공한다고 가정하지 않는다. 만 나이는 입력 생년월일과 서버 날짜(Asia/Seoul)로 계산한다. 생년월일 원문은 저장하지 않고 확인 기준일·시각만 남기며 선택 프로필 `birthYear`와 분리한다. [Google 서버 검증 지침](https://developers.google.com/identity/sign-in/android/backend-auth)을 따른다.
- **Alternatives considered**: Google token 직접 인증, Firebase Auth 의존, 생년만으로 만 나이를 계산하는 방식은 제외했다. 가입 전 계정은 저장하지 않고 짧은 challenge만 유지한다. 삭제는 UI 두 번 확인 + 일회성 confirmation token으로 확정하고 즉시 차단한 뒤 30일간 격리·삭제한다. 삭제 대기 중 복구는 없다.

- **기록 초기화(2026-10-30, US7)**: 탈퇴는 30일 동안 같은 Google 계정의 재가입을 막으므로, 계정 행을 남기고 데이터만 지우는 별도 기능으로 둔다. 확인은 탈퇴의 일회성 token 표(`deletion_challenges`)에 `purpose`를 더해 재사용한다. 서버는 계정 잠금 한 트랜잭션에서 사용자 소유 표를 지우고 `users.data_reset_at`을 남긴다. 다른 기기 session은 폐기하고, 로그인 응답의 `dataResetAt`으로 잠가 둔 이전 DB를 지우게 한다. changeSeq·revision을 이어 가는 방법도 봤지만, 이전 DB·outbox를 가진 기기가 지운 기록을 다시 올리는 문제는 그대로라 기기 DB를 지우는 쪽을 골랐다. 지울 표 목록은 data-model 18절에 두고, 통합 테스트가 `information_schema`로 계정 열이 있는 표를 모두 찾아 빠진 표가 없는지 본다.

## 5. 동기화·충돌·시간

- **Decision**: 시작 장치가 UUIDv4 `runId`를 한 번 만든다. watch→phone→server에서도 유지한다. Room run 변경과 outbox 추가는 한 트랜잭션이다. 같은 id는 갱신, 다른 id는 시작 시각이 같아도 보존한다. 서버가 `revision`, `updatedAt`, 단조 증가 `changeSeq`를 발급한다.
- **Rationale**: profile은 전달된 필드만 서버 수신 순서로 last-write한다. run은 `start`·`tracking`·`report`·`judgement` 영역을 나누고 영역별 revision을 검사한다. 중복 `mutationId`는 원래 응답을 재사용한다. 오래된 영역 revision은 충돌로 돌려주며 재조회 후 보충 필드만 합친다. 시작 조건·확정 결과를 초기화해서 충돌을 해결하지 않는다. 시간은 `Instant` UTC + IANA `zoneId` + `localDate` + Monday `belongingWeek`를 시작 시 고정한다. 표시 시간대 변경은 달력 소속을 바꾸지 않는다.
- **Alternatives considered**: timestamp 기록 키는 동시 기록을 잃는다. 기기 시계 기반 last-write는 시계 오차에 취약하다. run 전체 last-write와 CRDT는 각각 유실 위험과 불필요한 복잡도가 있다.

WorkManager는 네트워크 조건이 있는 one-time unique work로 예약한다. 앱 복귀·종료 저장·연결 복구 때 같은 coordinator를 즉시 호출한다. 재시도는 지수 backoff·jitter, 401은 refresh 후 한 번, 409는 병합 대기, 422는 수정 필요로 남긴다. 주기 작업은 최소 15분이라 5분 요구에 쓰지 않는다. OS가 실행을 제한하는 동안은 5분 SLA를 보장하지 않는다. 정상 실행 조건의 SC-006과 Doze·강제 중지 지연을 따로 측정한다. [PeriodicWorkRequest](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest), [작업 요청](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work).

## 6. API·공통 계약 버전

- **Decision**: REST `/api/v1`, JSON camelCase, UTC RFC3339, UUID 문자열, 오류 `{error:{code,message,traceId,details}}`. 목록은 계정 범위 opaque cursor, 최대 100개다. 공통 엔티티 초기 배포 버전은 `1.0.0`이다.
- **Rationale**: 배포 데이터가 없어 2026-10-19의 점수·별 삭제와 stage 개정을 초기 버전에 포함한다. 이후 필드·의미 삭제·변경은 major, 선택 필드 추가는 minor, 설명 정리는 patch다. 필수 필드 추가도 major다. `spec.md` 공통 계약 개정 → data model·OpenAPI·fixture → 영향 spec 순으로 바꾼다. 삭제·이름 변경은 MR에 영향 목록을 적는다.
- **Alternatives considered**: 날짜만으로 버전 식별, feature별 DTO, offset pagination은 호환성과 동기화에 불리하다. 기존 `/api/v1`을 깨면 `/api/v2`로 병행한다. 앱은 알 수 없는 선택 필드를 무시하고 알 수 없는 enum은 계산하지 않은 채 원문을 보존한다.

## 7. 동의와 외부 LLM

- **Decision**: 사용자 확정대로 GMS는 서버에서만 호출한다. `FeedbackProvider` port 뒤에 provider를 숨긴다. 1.1.0부터 시그니처는 010 정의 `suspend generate(ProviderRequest): ProviderOutcome`이고, 001은 port 선언만 두며 구현·fake·동의 gate는 010이 만든다(11절). 모델·rate limit은 **확인 필요(후속: 010)**. 임시 기본값은 외부 호출 비활성 + fake provider다.
- **Rationale**: 동의는 문구 버전별 이력으로 남기고 철회 시각을 한 번 기록한다. 재동의는 새 행이다. run 시작 시 consent id를 복사하고 서버가 시작 당시 유효성·현재 버전·철회 상태를 다시 확인한다. 시작 때 미동의였던 run은 나중에 동의해도 전송하지 않는다. 철회 시 미발송 queue도 막는 보수적 기본값을 쓴다. 이미 생성된 피드백은 보존한다. offline 철회는 로컬에서 즉시 막고 동의 outbox를 run보다 먼저 반영한다. 서버가 아직 알 수 없는 offline 철회는 수신 전 원격 집행이 불가능하므로 앱에 전송 대기를 표시한다.
- **Alternatives considered**: 앱 직접 호출과 클라이언트 boolean만 믿는 방식은 제외했다. `FeedbackInput`은 허용한 수치·분류만 갖는 DTO다. 좌표·경로·이름·닉네임·연락처·계정 식별자·날짜를 serializer·로그·prompt에서 제외한다. 학습 외부 전송에도 같은 금지 규칙을 적용하며 보관은 011이 정한다.

## 8. 테스트·샘플·코치

- **Decision**: JUnit5, coroutines-test/Turbine, Robolectric·Compose UI test, Room in-memory, Testcontainers, OpenAPI contract test. `core/fixtures`에 seed·clock 주입형 generator와 fake repository를 제공한다. 서버 sample endpoint는 두지 않는다. debug 앱에서 주입한 표본을 일반 sync로 보내며 운영 앱에는 generator를 넣지 않는다.
- **Rationale**: 006 없이 002~014가 같은 숫자·null·판정·예약 전이를 검증해야 한다. 시간대 경계·미동의·권한 회수·중복 전송·watch id 유지 표본을 포함한다. 코치는 `shared/coach/coach-rules.json`에서 phone/watch/server resource를 생성하고 lint-style checker로 검사한다. 이름은 디자인 확정 전 `코치`를 임시 표시명으로 쓴다. 해요체, 음성 한 번 한 문장·3초를 기본으로 둔다.
- **Alternatives considered**: feature별 샘플, 운영 sample API, 화면별 규칙 복사는 제외했다. 글자 수만으로 3초를 보장할 수 없어 정적 20자 경고와 TTS 실측을 함께 쓴다. 금지 문자열만으로 의료 판단을 완전히 잡을 수 없어 AI 출력 검사·고정 안전 문구·표본 검토를 병행한다.

## 9. 외부 확인 항목과 임시 기본값

| 항목 | 결정·근거 | 검토한 대안·확인 담당 |
| --- | --- | --- |
| 배터리 최적화 직접 제외 요청 | **확인 필요(후속: 001/006)**. 설정 링크와 삼성 안내만 제공하고 건너뛰기를 허용한다. | 직접 exemption intent는 Play 정책 적합성 확인 후 검토한다. |
| 민감정보 필수 동의·국외 이전·위치정보 의무 | **확인 필요(후속: 001/010/011)**. 개발에서는 FR-013의 필수 AI·선택 학습을 분리해 검증한다. 실제 외부 전송·운영 가입 공개는 법무 확인 후 연다. | 필수 불가 판단이면 FR-013을 먼저 개정해 선택으로 내리고 010 철회 동작을 쓴다. 30일 삭제 보관의 적정성도 확인한다. |
| GMS 모델·rate limit·국외 처리 | **확인 필요(후속: 010)**. 외부 호출 비활성, timeout·retry·quota를 adapter 설정으로 격리한다. | 임의 모델·quota를 추정하지 않는다. provider 교체는 port 계약을 유지한다. |
| 009 지도 provider | **확인 필요(후속: 009)**. 개발 중 로컬 경로 renderer로 지도 없이 표시한다. | Google Maps·Naver Maps 등은 비용·키·라이선스·위치 전송 검토 후 선택한다. FR-017에 따라 좌표를 외부 provider에 보내는 기본값은 허용하지 않는다. |
| 삭제 대기 계정 오류 코드 | **확인 필요(후속: 001)**. 지금은 인증이 필요한 경로는 JWT 필터의 403 `ACCOUNT_BLOCKED`, 로그인(`/auth/google`)은 403 `ACCOUNT_DELETION_PENDING`을 그대로 쓴다. 앱은 403을 모두 차단으로 처리한다. | 하나로 합치면 openapi·서버·`FakeFoundationApi`를 함께 고친다. |
| 오프라인 재전송 대기 상한 | **확인 필요(후속: 001)**. SC-006(연결 뒤 5분 안 반영)에 맞춰 네트워크 오류 backoff 상한을 4분(jitter 2~4분)으로 두고, 연결 복구 트리거에서는 이 대기를 건너뛴다. 서버 429·5xx 대기는 상한 1시간이다. | T142 기기 실측 결과로 값을 다시 정한다. |
| 동의 전송 허용의 문구 버전 조건 | **확인 필요(후속: 001/010)**. 010 research R2에 더해 "run 시작 시각에 발효 중이던 문구 버전에 동의했는지"(`OUTDATED_AT_START`)를 본다. R2만 따르면 새 문구 발효 전 이전 버전 동의로 시작한 run도 재동의 뒤 다시 허용된다. | 010 구현 때 R2와 맞출지 정하고 `ConsentEnforcementTest`를 고친다. |
| tasks.md T089 `accountHint` 문구 | **확인 필요(후속: 001)**. 구현은 data-model 1절·T132대로 원천 값을 저장하지 않고 SHA-256 앞 16자만 둔다. T089 문구("원천 무작위 값 저장")는 완료된 체크박스라 그대로 뒀다. | 문구를 고치려면 변경 체크박스로 처리한다. |

## 10. 계획 통합 단위

- **Decision**: 사용자 결정대로 001~012 plan 12개를 한 MR로 제출한다. 이번 산출물은 그중 001이다.
- **Rationale**: 공통 결정과 후속 참조를 함께 검토한다. 실제 작업 브랜치는 변경하지 않는다.
- **Alternatives considered**: plan별 MR은 선택하지 않았다. 구현 phase별 커밋·Jira·MR 규칙까지 통합하는 결정은 아니다.

## 11. 공통 계약 1.1.0

- **Decision**: 002~012 plan의 001 보강 요청을 2026-10-19에 1.1.0 minor 개정으로 한 번에 반영한다. 새 항목은 모두 선택 필드(OpenAPI `required`에 넣지 않음)이고, 기존 schema·필드는 지우거나 이름을 바꾸지 않는다. 의미를 바꿔야 하는 값은 새 필드를 더하고 이전 필드를 `deprecated`로 남긴다. 그래서 009가 요청한 `splitPaceVariationSecPerKm → splitPaceCv` 개명은 `splitPaceCv`(0~1 변동계수) 추가 + 기존 필드 deprecated로 처리했고, 005의 여러 통증 부위도 `painArea`를 남긴 채 `painAreas`를 더했다. `Goal` 하위 필드·`GoalSnapshot.goal`·`StageState.challengeGoal`·`defaultPhonePosition`의 필수 조건 완화도 기존 값이 계속 유효하므로 minor로 본다. 서버는 `contractVersion` 1.0.0·1.1.0 payload를 모두 받는다.
- **Rationale**: 6절 버전 규칙상 필드 삭제·개명은 major다. 이름만 바꾸면 기존 이름을 읽는 쪽(004·011·013 등)과 1.0.0 payload가 함께 깨진다. 단위도 sec/km 변동 폭에서 0~1 변동계수로 바뀌어 같은 필드에 넣으면 저장된 값의 뜻이 달라진다. 새 필드로 두면 1.0.0 기록은 `splitPaceCv=null`로 읽히고 값의 뜻이 섞이지 않는다. 구현 전이라 Room은 1.1.0을 포함한 schema 1로 시작하고, 서버는 1.1.0 열을 별도 Flyway migration으로 더해 계약 버전과 migration을 1:1로 맞춘다.
- **Alternatives considered**: 2.0.0 major로 개명하는 안은 `/api/v2` 병행과 영향 spec 전체 수정이 필요해 제외했다. 각 spec이 자기 Room 표에만 두는 안은 다른 기기 복원(FR-003)과 서버 판정에서 값이 사라져 제외했다. `Pause.kind`에 멈춤·맞바람·앱 공백을 더하는 안은 기존 enum 의미가 바뀌어 `Tracking.segments` 하나로 모았다.

1.2.0(2026-10-26, 014): `UserProfile`에 선택 필드 `friendNotificationReceive`(기본 true)와 `friendSharePromptedAt`(한 번 채우면 null로 되돌리지 않음)을 더했다. 같은 minor 규칙이라 OpenAPI `required`에 넣지 않고, 서버는 1.1.0 클라이언트가 두 필드를 보내지 않으면 값을 유지한다(014 data-model 7절).

영향 spec: 002(Goal), 003(Goal·`estimatedTargetTimeMs`·`selectLadder`), 004(`challengeGoal`·`completed`·`selectLadder`), 005(`painAreas`·`defaultPhonePosition`. `autoPause`는 2026-11-06 자동 일시정지 제거로 삭제), 006(`segments`·`completed` 등·`trackingEndReason`·진행 중 tracking 보류), 008(`fatigueEvaluation`), 009(`splitPaceCv`·`improvement`·`gapSource`·`elevationProfile`), 010(`FeedbackProvider` 시그니처·서버 이벤트), 011(`RunCompleted`·`estimatedTargetTimeMs`), 012(`accountHint`·`completed`·서버 이벤트), 013(`WATCH_TRANSFER`).

## 12. CI/CD

- **Decision**: 사용자 결정(2026-10-20)대로 CI/CD는 Jenkins(EC2)에서 하고 GitLab CI(`.gitlab-ci.yml`)는 쓰지 않는다.
  - 모듈별 변경 감지: 바뀐 경로로 `android/`·`server/`를 나눠 바뀐 쪽만 돈다. `shared/`(코치 규칙 원본)는 phone·watch·server가 함께 쓰므로 바뀌면 둘 다 돈다.
  - MR 생성·갱신: 바뀐 모듈의 정적 검사·자동 테스트(Android lint·ktlint·`checkCoachPhrases`·앱 빌드, 서버 Spotless·Testcontainers 포함).
  - `dev` 머지: 바뀐 모듈을 빌드하고 서버는 EC2 개발 서버에 배포, 앱은 APK를 Jenkins artifact로 보관한다. 스토어·테스터 배포 채널은 쓰지 않는다.
  - 결과 표시: Jenkins가 GitLab commit status(이름 `jenkins/build` 고정)로 MR에 결과를 남기고, Jenkins는 webhook을 받는 즉시 `pending`부터 올려 결과가 나오기 전임을 MR에 보인다. GitLab 프로젝트 설정 "파이프라인 성공 시에만 머지"는 켜지 않고, 머지하는 사람이 `jenkins/build` 성공을 확인한다(2026-10-26 결정. 빌드 서버 장애·대기열 때문에 머지 전체가 막히지 않게 한다). 성공·실패와 `dev` 빌드·배포 결과는 Mattermost 채널로 알린다. 배포가 실패하면 이전 버전을 그대로 둔다.
- **Rationale**: 팀 서버(EC2)에 Jenkins·Mattermost 알림·모듈별 배포를 한곳에 모은다. 프로젝트에 GitLab runner가 없어 GitLab CI는 job이 시작되지 못하고 `stuck_or_timeout_failure`로 실패만 쌓였다.
- **Alternatives considered**: GitLab CI + runner 등록은 배포·알림을 Jenkins와 이중으로 관리하게 돼 제외했다. 앱 테스터 배포(Firebase App Distribution, Play 내부 테스트)는 서명 키·계정이 정해진 뒤 검토한다.
- **임시 기본값**: EC2·Jenkins가 준비되기 전에는 MR마다 같은 명령을 로컬에서 돌려 결과를 MR 설명에 적고, 머지 차단은 켜지 않는다.
- **EC2 구성(2026-10-22 사용자 결정)**: EC2(`k15e104.p.ssafy.io`, Ubuntu 24.04)를 받아 아래처럼 구성한다.
  - nginx와 Tailscale은 호스트에 직접 설치하고, Jenkins와 개발 서버(PostgreSQL 16 + API)는 Docker로 띄운다.
  - Docker는 ufw를 거치지 않고 포트를 열기 때문에 기본 publish 주소를 `127.0.0.1`로 둔다(`/etc/docker/daemon.json`의 `"ip"`). 공개 경로는 nginx HTTPS의 `/api/`(API 서버)와 GitLab webhook 수신 경로(`/jenkins/project/`)뿐이다. ufw는 공개 인터페이스에 22·80·443만 연다.
  - 서비스 도메인(2026-10-27 사용자 결정): 가비아에서 산 `learn-run.run`을 같은 EC2에 붙인다. 앱 API는 `https://learn-run.run/api/v1/`(서버 경로 규칙 그대로), 친구 공유 링크는 `https://learn-run.run/f/{code}`다. `www`는 apex로 301. SSAFY 주소는 SSH·GitLab webhook·CI 정적 파일용으로 유지하고 `/api/`도 계속 연다. 하위 도메인 `api.`는 인증서·DNS·nginx 설정이 하나씩 늘고 서버 경로 규칙을 바꿔야 해 쓰지 않는다.
  - SSH는 SSAFY가 준 주소(`k15e104.p.ssafy.io:22`)로 접속한다. Tailscale(호스트 이름 `k15e104`)은 어드민 콘솔 전용이다. Jenkins UI(8081), PostgreSQL(5432)과 앞으로 붙일 Redis·Grafana 같은 어드민 콘솔은 tailnet에서만 열고 공개 nginx에는 올리지 않는다. ufw는 `tailscale0`으로 들어오는 접속을 허용하고, Docker 컨테이너의 관리 포트는 Tailscale IP에만 publish한다. GitLab(lab.ssafy.com)은 tailnet 밖이라 webhook 경로만 공개한다. 인증서는 certbot webroot로 받고 갱신 뒤 nginx를 reload한다.
  - 설정은 저장소 `infra/`(`nginx/`, `jenkins/`, `dev-server/`)와 `server/Dockerfile`, `Jenkinsfile`에서 관리한다. 서버는 `/home/ubuntu/workspace/S15P31E104` clone에서 `git pull`만 하고, 서버에서 직접 채우는 건 env 파일(`infra/jenkins/jenkins.env`, `infra/dev-server/server.env`, 커밋하지 않음)뿐이다.
  - Jenkins는 `dev` 기준으로 돈다. `dev` 대상 MR(생성·갱신)과 `dev` push에만 trigger를 걸고, MR은 소스 브랜치에 최신 `dev`를 workspace 안에서 합친 결과로 빌드한다(push하지 않음).
  - 바뀐 모듈만 빌드한다. `android/`·`server/`를 나누고 `shared/`·`Jenkinsfile`이 바뀌면 둘 다, 비교 기준을 못 찾으면 전체를 돈다. workspace와 Gradle 홈을 유지하고 Gradle build cache를 켜서 모듈 안에서도 바뀐 부분만 다시 빌드한다.
  - Jenkins 설정(job, GitLab connection, webhook trigger, credential)은 JCasC(`infra/jenkins/casc/casc.yaml`)로 둔다. Jenkins 컨테이너는 host network로 띄워 Testcontainers 컨테이너와 배포한 서버에 `localhost`로 붙는다. host network라 Jenkins 포트는 Docker가 아니라 ufw 규칙을 따르므로, 공개 인터페이스에서는 막히고 `tailscale0`으로만 열린다.
  - `dev` 배포는 `learnrun-server:<commit>` 이미지를 먼저 후보 컨테이너로 띄워 health(`GET /api/v1/consent-documents`, 인증 없이 DB를 읽음)를 보고, 2분 안에 통과했을 때만 `current`로 교체한다. 후보가 실패하면 지금 서버를 그대로 두고, 교체 뒤에 실패하면 `previous`로 되돌린다(`infra/dev-server/deploy.sh`). 후보도 같은 DB를 쓰므로 Flyway 마이그레이션은 후보가 먼저 적용하고, 실패한 이미지가 적용한 마이그레이션은 되돌리지 않는다.
  - MR 빌드는 Docker socket과 개발 서버 비밀값이 있는 Jenkins에서 돌기 때문에 프로젝트 멤버의 `dev` 대상 MR만 빌드한다. 외부 기여를 받게 되면 빌드 agent를 분리한다(`infra/README.md` 보안 경계).
  - **Alternatives considered**: nginx·Jenkins를 모두 Docker로 올리는 안은 인증서 갱신과 호스트 포트 관리가 컨테이너 안으로 들어가 복잡해져 제외했다. Jenkins agent를 따로 두는 안은 서버 한 대에서 이득이 없어 controller에서 빌드한다. MR 빌드를 소스 브랜치만으로 하는 안은 `dev`와 합친 뒤에야 드러나는 실패를 놓쳐 제외했다.
