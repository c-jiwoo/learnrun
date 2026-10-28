# Jenkins Android 빌드 OOM 해결 (2026-10-28)

API 서버·DB·관측 스택과 Jenkins를 EC2 한 대(RAM 15.4GB, vCPU 4)에서 같이 돌린다. 이날 Android 빌드가 메모리를 다 써서 서버가 멈추고, 한도를 건 뒤에는 빌드가 계속 강제 종료됐다. 원인을 단계별로 좁혀 Jenkins Android 검사를 다시 설계했다.

## 요약

| 항목 | 전 | 후 |
| --- | --- | --- |
| Android 검사 구성 | Gradle 한 번에 lint·테스트·APK, 전 모듈, lint 전 변형 | 4단계로 나눠 실행, 바뀐 모듈만, lint 변형 하나 |
| Jenkins 메모리(테스트 단계) | 9GB 한도 초과 → OOM | 4.3~4.8GB |
| 바뀐 모듈만 검사하는 MR | 16~27분(성공 시) | 5~11분(#380 `:wear`, #369 `:app`·`:wear`) |
| OOM으로 실패한 빌드 | 10-28 하루 6건 이상 | 적용 뒤 16개 빌드 중 0건 |

## 타임라인

| 시각(KST) | 일 | 조치 |
| --- | --- | --- |
| 13:09, 13:58 | 호스트 OOM. API 서버·DB까지 응답 없음 | Jenkins 컨테이너 `mem_limit: 9g`(!265). 빌드만 죽고 서비스는 살게 함 |
| 같은 시간대 | Grafana가 256MB 한도에서 기동 중 OOM 재시작 두 번 | 384MB로 올리고 기동 때 플러그인 설치 끔(!267) |
| 14:35 | Jenkins cgroup OOM(#352). Android·Server·Web이 `parallel`로 동시에 빌드 | 빌드 단계를 순서대로 실행, Android 뒤 `gradlew --stop`(!269) |
| 14:59 | 재시작 전에 멈춰 있던 빌드가 옛 Jenkinsfile(병렬)로 이어 돌아 OOM(#350) | 재시작 절차에 "대기 빌드 정리 후 `/jenkins` 재요청" 추가(!272) |
| 15:48, 16:26, 16:48 | 순차 빌드에서도 **Android 단계 혼자** 9GB 초과(#358·#362·#364) | 원인 분석·측정 → Android 검사 재설계(!279) |
| 17:18~ | 새 Jenkinsfile 적용. #369 성공(11분), 터졌던 !266·!274 재빌드 통과 | 다음 날 아침까지 빌드 16개 OOM 0 |

## 원인 분석

### 1차: 단계 병렬 실행

Jenkinsfile이 Android·Server·Web을 `parallel`로 돌렸다. Android Gradle(-Xmx4g)·Kotlin daemon·Robolectric 테스트 JVM과 서버 Gradle·Testcontainers 테스트 JVM, Jenkins(2GB)가 한꺼번에 떠서 호스트 메모리를 넘겼다. 순차 실행으로 바꿔 서버와 겹치는 부분은 없앴다.

### 2차: Android 단계 자체가 9GB 초과

순차 실행 뒤에도 OOM이 났다. 커널 로그에 Gradle daemon(RSS 약 4.4GB)이 cgroup OOM으로 죽은 기록이 남았다. Android 단계 하나에서 동시에 뜨는 것:

| 프로세스 | 크기(관측) |
| --- | --- |
| Gradle daemon(-Xmx4g, lint가 이 안에서 돔) | 4.4GB |
| Kotlin 컴파일 daemon | 1.7GB |
| Robolectric 단위 테스트 JVM(모듈마다, `org.gradle.parallel` + vCPU 4) | 0.8~1GB × 여러 개 |
| Jenkins 본체 | 1.2~1.9GB |

Android 빌드가 무거운 이유:
- Kotlin 컴파일러가 Compose·Hilt·Room 등 의존성 전체의 타입 정보를 메모리에 올린다. Compose 플러그인·KSP가 분석을 한 번 더 한다.
- lint가 소스와 라이브러리 전체를 UAST/PSI로 올려 규칙 수백 개를 돌린다.
- Robolectric은 테스트 JVM마다 Android 프레임워크(android-all)와 앱 리소스를 올린다(`:app`은 `isIncludeAndroidResources = true`).
- 이 셋이 Gradle 한 번 실행 안에서 병렬로 겹칠 때가 피크다.

## 검토한 대안

| 안 | 판단 |
| --- | --- |
| Jenkins 한도를 11GB 이상으로 | 서버·DB 몫이 줄어 호스트 OOM이 다시 생긴다 |
| JVM 설정만 조이기(max-workers=1, Gradle 3g, Kotlin 1.5g) | 로컬 재현에서 `:app:testFakeDebugUnitTest` 중 OOM. 부족 |
| 노트북을 Android 전용 Jenkins agent로(RAM 64GB) | 구현까지 했으나 노트북 상시 가동·관리 부담으로 접음 |
| 9~18시에만 머지, 밤에는 쌓기 | 실제 MR 205개 중 193개(94%)가 9~18시에 생성. 밤 부하는 문제가 아니었다 |
| 각자 로컬 Docker로 빌드 | 결과를 MR에서 검증할 수 없고 최신 dev 합친 상태를 보장 못 해 CI 대체 불가 |
| **Android 검사 재설계** | 채택 |

## 해결: Android 검사 재설계 (!279)

1. **단계 분리**: 코드 스타일 → 단위 테스트 → lint → APK를 Gradle 실행 4번으로 나눴다. lint·테스트·컴파일이 겹치지 않아 피크가 한 단계 몫으로 줄었다. 실패 로그에 단계 이름이 남는다.
2. **lint 변형 하나**: `lintFakeDebug`·`lintDebug`·JVM 모듈 `lintJvm`만 돌린다.
3. **바뀐 모듈만**: MR이 `feature/*`·`app`·`wear`·`prototype`의 `src`만 바꿨으면 그 모듈만 검사한다. feature끼리는 서로 의존하지 않고 `:app`만 feature·prototype을 쓰므로 그때 `:app`을 더한다. core·빌드 설정·lockfile·`shared/`·Jenkinsfile을 건드리면 전체를 검사한다. dev push는 항상 전체.
4. **동시 작업 줄이기**: `--max-workers=2`, `kotlin.compiler.execution.strategy=in-process`로 Kotlin daemon을 따로 띄우지 않는다.

## 검증

### 로컬 재현(EC2 조건 흉내)

노트북 WSL에서 `systemd-run --user --scope -p MemoryMax=7.5G -p AllowedCPUs=0-3`(Jenkins 9GB − Jenkins 본체 1.5GB, vCPU 4)로 묶고 빌드 캐시 없이 전체 검사를 돌렸다. 피크는 cgroup `memory.peak`.

| 구성 | 결과 |
| --- | --- |
| 기존 한 번 실행 + 설정 조임(max-workers=1, Gradle 3g, Kotlin 1.5g) | `:app` 단위 테스트 중 OOM kill |
| 새 구성 전체 검사 | 통과, OOM 0. 코드 스타일 98초, 단위 테스트 940초, lint 205초, APK 107초, 합계 1351초 |

새 구성의 피크 7.68GB는 한도에 붙은 값이다. 커널이 회수할 수 있는 파일 캐시가 들어 있어 kill은 없었지만 단위 테스트 단계 여유가 크지 않다. 다시 OOM이 나면 단위 테스트를 모듈 묶음별로 더 나눈다.

### 실제 Jenkins

- 적용 전 Jenkinsfile 문법은 `pipeline-model-converter/validate`로 확인했다.
- #369(MR !273, `:app`·`:wear`만): 4단계 모두 통과, 약 11분, OOM 0.
- #371(MR !266, 전체 검사): 단위 테스트 단계에서 Jenkins 4.3~5.7GB / 9GB, OOM 0. `:app` 테스트 2개(`IntervalResultSlotTest`, `SimulatorSessionTest`)가 실패해 멈췄고, 같은 MR을 다시 돌린 #385는 통과했다(메모리와 무관).
- 적용 뒤 10-28 17:18 ~ 10-29 07:42 KST 빌드 16개(#369~#386): **OOM 0건, Gradle daemon 강제 종료 0건**. 테스트 실패 1건(#371)을 빼고 모두 성공. 이전에 OOM으로 실패한 !266·!274도 통과(#372·#383·#385).
- 걸린 시간(빌드 전체, Server·Web 포함): 바뀐 모듈만 검사한 #380(`:wear`) 5분, #369(`:app`·`:wear`) 11분. 전체 검사 MR은 19~37분.

## 같이 정리한 것

- **재시작 뒤 이어 도는 빌드**: Jenkins를 다시 띄우면 quietDown 중 기다리던 빌드가 처음 읽은 Jenkinsfile로 이어 돈다. 그래서 Jenkinsfile을 고쳐도 그 빌드는 옛 방식이다. 재시작 전에 정리하고 다시 요청하는 절차를 README에 넣었다(!272).
- **dev push 빌드 중복**: dev push 빌드는 시작할 때 dev 최신을 받고, 이미 성공한 커밋이면 건너뛴다. 옛 커밋 빌드는 배포 단계가 더 새 커밋을 덮지 않게 막혀 있다.
- **5xx 알림 오탐 아님**: 같은 시간대 Grafana "5xx 비율 5% 초과" 알림은 빌드와 무관했다. 기상청 서비스 키가 없어 바람 예보 API가 매번 503을 낸 것이었다(키 등록으로 해결, Encoding 키를 넣어 이중 인코딩된 것도 바로잡음).

## 배운 점

- 메모리 한도는 서비스 보호용 울타리다. 한도 안에 들어가게 하는 건 빌드 구성의 몫이다.
- "설정을 조이면 될 것"이라는 추정은 틀렸다. 같은 조건을 cgroup으로 재현해 재 보고 나서야 단계 분리가 필요하다는 걸 알았다.
- 대안을 데이터로 걸렀다. MR 생성 시각 분포 하나로 "밤에 몰아서 머지" 안을 버렸다.
- CI는 빌드 결과를 MR에 남기는 신뢰 지점이라 로컬 빌드로 대신할 수 없다. 대신 CI가 가볍게 돌도록 범위를 줄였다.
