# 배포 시점 통제 계획 (2026-10-28 결정, Jenkins 변경 준비됨)

서버는 EC2 한 대뿐이고, 그 서버가 개발 서버이면서 `learn-run.run`으로 공개돼 있다. 지금은 dev에 머지될 때마다 Jenkins가 자동 배포한다. 서버를 나누기 전까지 **배포 시점만 사람이 정하도록** 바꾼다(001 T190).

2026-10-29: Jenkinsfile·casc 변경을 `001-foundation/p1`에 올렸다. 머지·casc 다시 읽기·GitLab webhook 설정 전까지는 지금처럼 dev 머지마다 배포된다. 아래 "적용 내용"에 계획과 다르게 한 점을 적었다.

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
3. Jenkinsfile·casc 변경 MR → 머지 → EC2에서 casc 다시 읽기. GitLab webhook의 Push events 브랜치 필터가 `dev`만이면 `main`을 더한다(`infra/README.md` GitLab 연결). Jenkinsfile은 dev에서 읽으므로 머지 즉시 dev push는 배포를 멈춘다.
4. dev push 빌드가 배포하지 않는지, main 머지가 배포하는지 한 번씩 확인한다.
5. EC2를 하나 더 받을 수 있으면 2안으로 넘어간다(개발 서버 `dev.learn-run.run`, 운영 `learn-run.run`).

## 적용 내용 (T190)

| 항목 | 바꾼 것 |
| --- | --- |
| 배포 | Jenkinsfile `배포` 단계(옛 `개발 서버 배포`)는 `main` push이고 `server/`·`shared/`가 바뀌었을 때만 돈다. dev push는 배포하지 않는다 |
| 트리거 | casc `includeBranchesSpec('dev,main')`. 릴리스 MR(dev → main)·hotfix MR도 MR 빌드가 돌고, main 머지가 push 빌드(배포)를 일으킨다 |
| 성공 기록 | push 빌드의 "마지막으로 성공한 커밋"을 브랜치별로 둔다(`learnrun-built/dev`, `learnrun-built/main`). dev 기록은 그대로 이어 쓴다 |
| 배포 겹침 | `flock`과 `/var/jenkins_home/learnrun-deployed`의 "더 새 커밋이 이미 배포됐으면 건너뜀"은 그대로 |
| 알림 | 성공 알림 문구 "개발 서버 배포 완료" → "배포 완료(<태그 또는 커밋 8자리>)" |

계획과 다르게 한 점:

- **dev push도 serverDebug APK를 남긴다.** 계획은 "dev push는 검사만"이었지만, 팀원이 실기기에서 dev 최신을 받아 보는 데 쓰고 공개 서버 배포와는 상관이 없어서 남겼다. main push도 같은 APK를 남긴다(릴리스 시점 APK).
- **알림 이름은 태그가 이미 달린 경우에만 태그다.** 태그는 머지 뒤 사람이 달기 때문에 대개 빌드가 시작될 때는 없다. 그때는 커밋 앞 8자리를 쓴다.
- **문서 4번 중 브랜치 규칙(`AGENTS.md`·git-naming skill의 `release`·`hotfix`)은 이번에 고치지 않았다.** hotfix 브랜치는 `origin/main`에서 만드는데, `.githooks/pre-push`가 모든 작업 브랜치에 `origin/dev` 최신을 요구해서 지금 훅으로는 push가 막힌다. 훅과 규칙을 같이 바꿔야 해서 따로 한다. 릴리스 MR은 소스가 `dev`라 지금 규칙으로도 만들 수 있다.

### 되돌리기

계획의 `deploy.sh <이전 태그 커밋>`은 그 커밋 이미지(`learnrun-server:<commit>`)가 서버에 남아 있을 때만 된다. `deploy.sh`는 배포가 끝나면 `current`·`previous`·방금 올린 tag만 남기고 지운다.

1. 바로 전 버전으로: `previous`를 다른 tag로 붙여 배포한다. `deploy.sh previous`는 안 된다(스크립트가 먼저 `current`를 `previous`로 덮어써서 그대로 남는다).
   ```bash
   cd /home/ubuntu/workspace/S15P31E104/infra/dev-server
   docker tag learnrun-server:previous learnrun-server:rollback && ./deploy.sh rollback
   ```
2. 그보다 앞 버전이나 이미지가 없을 때: main에서 hotfix MR로 문제 커밋을 revert해 머지한다. 새 main 커밋이라 Jenkins가 보통 배포처럼 올린다.
3. 1번으로 손으로 되돌렸으면 Jenkins의 배포 기록을 지운다. 그대로 두면 `learnrun-deployed`가 되돌리기 전 커밋을 가리켜, 그 커밋 이하를 다시 빌드할 때 "더 새 커밋이 이미 배포됨"으로 판단해 배포를 건너뛴다.
   ```bash
   docker exec jenkins rm -f /var/jenkins_home/learnrun-deployed
   ```

DB 마이그레이션은 어느 쪽이든 되돌아가지 않는다.

## 적용 뒤 기록

| 확인 | Jenkins 빌드 | 결과 |
| --- | --- | --- |
| dev push가 배포하지 않음 |  |  |
| main 머지가 배포함 |  |  |

## 정할 것

- 릴리스 주기(매일 18시 전, 주 2회 등)와 릴리스 MR 담당
- 배포 전 확인 항목(quickstart 시나리오 중 무엇을 돌릴지)
