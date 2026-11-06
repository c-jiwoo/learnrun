# 배포 시점 통제 계획 (2026-10-28 결정, 미적용)

2026-11-06: T190의 코드·운영 절차를 구현했다. main push만 배포하고 dev/main 빌드 이력을 분리한다. 로컬 함수 테스트·JCasC YAML 검사는 통과했다. 원격 반영과 아래 적용 순서의 실제 배포 확인은 아직 하지 않았다. 현재 절차는 `infra/README.md`의 배포 절을 따른다.

서버는 EC2 한 대뿐이고, 그 서버가 개발 서버이면서 `learn-run.run`으로 공개돼 있다. 지금은 dev에 머지될 때마다 Jenkins가 자동 배포한다. 서버를 나누기 전까지 **배포 시점만 사람이 정하도록** 바꾼다. 이 문서는 계획이고 아직 적용하지 않았다(001 T190).

## 지금 상태

| 항목 | 현재 |
| --- | --- |
| 서버 | EC2 한 대(API 서버·PostgreSQL·관측 스택·Jenkins·어드민 웹) |
| 공개 주소 | `https://learn-run.run/api/v1/` |
| 배포 | dev push 빌드가 성공하면 `infra/dev-server/deploy.sh`로 자동 배포 |
| 앱 | `serverDebug`·release 모두 `learn-run.run`(`android/core/data/build.gradle.kts`) |
| DB·비밀값 | 하나. 비밀값은 운영 값이 아니다(`infra/README.md`) |
| `main` | 2026-10-16 첫 커밋 뒤 쓰지 않음 |

문제: dev에 머지된 버그가 바로 공개 서버에 나간다. 배포 시점을 정할 수 없다.

## 검토한 안

| 안 | 내용 | 판단 |
| --- | --- | --- |
| 1. 같은 EC2에 운영 스택 추가 | compose·DB·서브도메인 분리 | 메모리 부족(Jenkins 한도 축소 필요). 보류 |
| 2. EC2 추가 | 개발·운영 서버 분리 | 가장 깔끔. SSAFY에서 받을 수 있으면 다음 단계 |
| **3. 서버는 하나, 배포만 통제** | `main`에 들어올 때만 배포 | **채택** |

## 바꿀 것

1. **배포 브랜치를 `main`으로**
   - Jenkinsfile: `isDevPush`(dev push일 때 배포·serverDebug APK 보관)를 `main` push 기준으로 바꾼다. dev push는 검사만 한다.
   - `infra/jenkins/casc/casc.yaml`: GitLab trigger `includeBranchesSpec`에 `main`을 더한다.
   - 배포 단계의 "더 새 커밋이 이미 배포됐으면 건너뜀"과 `/var/jenkins_home/learnrun-deployed`는 그대로 쓴다.
2. **릴리스 흐름**
   - dev → main MR을 만든다. 제목 `release: YYYY-MM-DD`, 설명에 포함 MR 목록. 리뷰·Jenkins 통과 뒤 머지하면 배포된다.
   - 머지 커밋에 태그 `vYYYY.MM.DD`(같은 날 두 번이면 `-2`)를 단다. 되돌릴 때 `deploy.sh <이전 태그 커밋>`.
   - 급한 수정은 main에서 `hotfix/S15P31E104-xxx` 브랜치 → main MR → 배포 뒤 main을 dev에 합친다.
3. **GitLab 설정**
   - `main` 보호 브랜치: push 금지, 머지는 Maintainer. pre-push 훅이 이미 main 직접 push를 막는다.
4. **문서**
   - `infra/README.md` 배포 절, `docs/architecture/README.md` 운영 서버 항목, `AGENTS.md`·git-naming skill의 브랜치 규칙(`release`·`hotfix`)을 고친다.
5. **알림**
   - Mattermost 배포 알림을 main 배포 때만 보낸다(지금 문구 "개발 서버 배포 완료"를 "배포 완료(vYYYY.MM.DD)"로).

## 그대로 두는 것

- 서버·DB·비밀값은 하나다. 테스트 계정과 실제 데이터가 같은 DB에 있다.
- 앱 debug·release가 같은 서버에 붙는다. 서버를 나눌 때 debug는 `dev.learn-run.run`으로 바꾼다.
- Jenkins와 서비스가 한 대에서 돈다. 빌드 메모리는 `docs/troubleshooting/2026-10-28-jenkins-android-oom.md`로 줄였다.

## 적용 순서

1. 팀 공지: 언제부터 dev 머지가 바로 배포되지 않는지, 릴리스 MR을 누가 언제 만드는지 정한다.
2. main을 현재 dev로 맞춘다(dev → main MR, 첫 태그).
3. Jenkinsfile·casc 변경 MR → 머지 → EC2에서 casc 다시 읽기.
4. dev push 빌드가 배포하지 않는지, main 머지가 배포하는지 한 번씩 확인한다.
5. EC2를 하나 더 받을 수 있으면 2안으로 넘어간다(개발 서버 `dev.learn-run.run`, 운영 `learn-run.run`).

## 정할 것

- 릴리스 주기(매일 18시 전, 주 2회 등)와 릴리스 MR 담당
- 배포 전 확인 항목(quickstart 시나리오 중 무엇을 돌릴지)
