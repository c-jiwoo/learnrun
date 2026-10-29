# speckit · Jira 연동 규칙

- 작성일: 2026-10-15
- 상태: 초안

## 기본 원칙

- Jira 계층은 `Epic → Story/Task` 2단계만 쓴다. Sub-task는 쓰지 않는다.
- `tasks.md`를 원본으로 삼고 Jira는 `tasks.md`에서 한 방향으로만 맞춘다.
- 동기화는 `/speckit-jira specs/NNN-기능명`으로 한다(`scripts/speckit_jira.py`). 스크립트가 담당자와 상위 Epic을 설정하고, 스토리 포인트는 `--points`로 받는다. 스크립트 출력에는 phase별 브랜치 이름과 MR 제목도 표시한다.

## 작업 시작 전 확인

코드 작업을 시작하기 전에 해당 작업의 Jira 이슈가 있는지 먼저 확인한다. 없으면 spec과 Jira를 먼저 맞춘 뒤 작업한다. Jira 이슈 생성·수정·링크·상태 전환은 항상 사용자 확인을 받은 뒤에만 한다.

| # | 상황 | 판단 근거 | 할 일 |
| --- | --- | --- | --- |
| A | phase 작업이고 Jira 키가 있음 | phase 브랜치이고 `tasks.md`의 phase 제목 끝에 키가 있음 | 바로 작업 |
| B | spec·tasks는 있는데 Jira 키가 없음 | `tasks.md`에 Epic 줄이나 phase 키가 없음 | `/speckit-jira`로 동기화한 뒤 작업 |
| C1 | 새 User Story 추가 | 요청이 `spec.md`의 어떤 User Story에도 해당하지 않음 | `spec.md`에 User Story 추가 → 필요하면 `/speckit-clarify`·`/speckit-plan` → `/speckit-tasks`(기존 Jira 키 유지) → `/speckit-jira`로 새 phase 이슈 생성 → 작업 |
| C2 | 진행 중인 phase의 내용 변경 | 해당 phase 이슈가 Jira에서 완료가 아님 | `spec.md`·`tasks.md`를 고치고 기존 이슈로 작업 |
| C3 | 완료된 phase의 내용 변경 | 해당 phase 이슈가 Jira에서 완료 | 새 체크박스 추가(기존 task 수정이면 `(Txxx 변경)`) → `/speckit-jira` → 변경 Task 생성(원래 이슈와 Relates, 키는 체크박스 줄 끝) → 작업 |
| D | spec이 없는 새 기능 | `specs/`에 해당 기능이 없음 | `/speckit-specify`부터 시작 |
| E | spec 밖 작업(버그, 설정, 문서, 리팩터링) | 어떤 spec·phase와도 연결되지 않음 | Jira 키를 확인하고, 없으면 담당자·스토리 포인트·연결할 Epic과 함께 Task·Bug 이슈 생성을 제안해 확인받은 뒤 만든다 |

- C1·C2·C3 중 어떤 상황인지는 `spec.md`를 고칠 때 판단하고 사용자에게 확인받는다.
- spec 기능에서 생긴 버그는 다음 기준으로 구분한다.

| 상황 | 분류와 처리 |
| --- | --- |
| spec이 틀렸거나 바뀌어야 함 | C2·C3으로 처리 |
| spec은 맞고 구현만 틀림 | E로 처리하고 Jira Bug 이슈를 해당 spec의 Epic 아래에 생성 |

- spec 밖 작업(E)의 브랜치 이름은 아직 훅으로 강제하지 않고 규칙으로만 안내한다.

## 이슈를 만들 때 넣는 값

- 담당자는 Epic을 포함해 항상 이슈 생성자 본인으로 지정한다. 스크립트는 `/rest/api/3/myself`로 토큰 소유자를 확인한다.
- Story·Task·Bug·변경 Task에는 스토리 포인트를 넣고, Epic에는 넣지 않는다. 작업 1시간을 1점으로 계산하고 1 이상의 정수로 입력한다.
- 1인당 주 50점 이상(주 5일 기준 하루 약 10점)을 처리한다고 가정한다. 한 주에 맡을 이슈의 합계가 50점 이상이 되도록 작업 시간을 현실적으로 넉넉하게 잡는다.
- phase 이슈의 포인트는 해당 phase 체크박스의 작업 시간을 합산한다. 구현·테스트·리뷰 수정 시간을 모두 포함한다. 변경 Task는 새로 추가된 체크박스의 작업 시간을 합산한다.
- Epic이 아닌 모든 이슈는 상위(`parent`)에 Epic을 지정한다. spec의 phase Story·Task, 변경 Task와 해당 기능의 Bug는 그 spec의 Epic에 연결한다.
- spec과 무관한 설정·공통 문서·레포 규칙·리팩터링은 하나의 **공통 운영 Epic**에 연결한다. 처음 필요할 때 사용자 확인을 받아 만들고, 아래에 키를 기록한다.

공통 운영 Epic 키: S15P31E104-120 (개발 환경·운영)

## 문서와 Jira 티켓 매핑

| spec-kit 단위 | 코드 | Jira 유형 | 옮길 내용 |
| --- | --- | --- | --- |
| `spec.md`의 기능 하나 | S + spec 번호 3자리 (`S001`) | Epic | `spec.md` 링크와 Success Criteria |
| `tasks.md`의 User Story phase | U + User Story 번호 (`U1`) | Story | 같은 User Story의 Acceptance Scenarios와 P1/P2/P3 우선순위 |
| Setup, Foundational, Polish & Cross-Cutting Concerns phase | P + phase 번호 (`P2`) | Task | phase 제목이 `User Story`로 시작하지 않는 기술 작업 |
| `tasks.md` 체크박스 한 줄 | spec-kit 태스크 ID (`T010`) | 이슈 없음. 예외: 완료된 phase에 추가된 체크박스는 변경 Task | 이슈 대신 커밋 하나로 기록 |

Jira Task = U가 아닌 phase = P다.

코드의 `T010`은 Jira Task가 아니라 spec-kit 체크박스 ID다. phase 코드에 T를 쓰면 `S001-T2-T003`처럼 헷갈리므로 P를 쓴다. User Story 우선순위 `P1`~`P3`과도 글자가 같으므로, phase 코드는 항상 `S001-P2`처럼 spec 코드를 붙여 쓴다. 태스크 ID는 spec마다 T001부터 다시 시작하므로 커밋에는 spec 코드를 함께 넣는다.

## Jira 키 기록과 중복 방지

- 이슈를 만들면 Epic 키는 `tasks.md` 맨 위에, phase 키는 phase 제목 끝에 적는다.
- 다시 동기화할 때 키가 이미 있으면 이슈를 새로 만들지 않는다.
- `/speckit-tasks`를 다시 실행해도 기록한 Jira 키를 유지한다. 키가 사라지면 다음 동기화에서 중복 이슈가 생길 수 있다.
- 완료된 phase에 작업을 추가하거나 완료된 task를 고칠 때는 phase 이슈를 다시 열거나 새 Story를 만들지 않고 변경 Task를 하나 만든다. 상위는 같은 Epic으로 두고 원래 phase 이슈와 Relates로 연결한다. 원래 이슈는 완료 상태로 둔다.
- 변경 Task 제목은 `S001-U1 변경: {첫 체크박스 설명}`으로 짓고, 체크박스가 여러 개면 ` 외 N건`을 붙인다. Setup·Foundational·Polish 같은 P phase에도 같은 규칙을 적용한다.
- 완료된 체크박스는 `[ ]`로 되돌리지 않는다. 변경 내용은 새 체크박스로 추가하고, 기존 task를 고치면 끝에 `(T010 변경)`처럼 원래 태스크 ID를 적는다.
- 변경 Task 키는 phase 제목이 아니라 새 체크박스 줄 끝에 적는다. 한 번의 `/speckit-jira` 실행에서 같은 phase에 추가된 체크박스는 변경 Task 하나로 묶고 각 줄에 같은 키를 기록한다.
- 체크박스마다 이슈를 만들지 않는 규칙의 유일한 예외는 완료된 phase 뒤에 추가된 변경이다.

```markdown
## Phase 3: User Story 1 - 이메일 가입 (Priority: P1) (S15P31E104-104)
- [x] T010 [US1] User 모델 생성
- [x] T011 [US1] 회원가입 API
- [ ] T031 [US1] 비밀번호 규칙 필드 추가 (T010 변경) (S15P31E104-140)
```

| phase | 처리 |
| --- | --- |
| `S001-P2`(Task 103 완료) | 변경 Task를 만들고 Task 103과 Relates로 연결 |

## 브랜치 구조와 통합

브랜치 구조는 `main ← dev ← 작업 브랜치`다. `001-signup/spec`, `001-signup/u1`, `fix/S15P31E104-130` 같은 작업 브랜치의 상위는 `dev`이고, `dev`의 상위는 `main`이다. GitLab 기본 브랜치는 `dev`로 둔다.

**위로 통합하기 전에는 항상 통합할 상위 브랜치의 최신 이력을 먼저 받아 내 브랜치에 합친 뒤 통합한다.** 충돌은 항상 내 브랜치에서 해결하고, 상위 브랜치에는 충돌을 해결하고 검증한 상태로만 합친다.

| 통합 동작 | 상위 브랜치 | 그 전에 할 일 |
| --- | --- | --- |
| 작업 브랜치 만들기 | `dev` | `git fetch origin` → `git switch -c <브랜치> origin/dev` |
| push, MR 만들기, MR 머지 | `dev` | `git fetch origin` → `git merge origin/dev` → 충돌 해결·테스트 → 통합 |
| `dev` → `main` | `main` | `git fetch origin` → `origin/main`을 `dev` 쪽에 먼저 합친 상태로 MR |

브랜치를 합칠 때는 `git merge`를 쓰고 rebase는 쓰지 않는다. 이력을 다시 쓰지 않으므로 force push도 필요 없다.

`main`과 `dev`의 이력은 다시 쓰지 않는다. 직접 push, force push, rebase, reset 후 push는 모두 금지하며, MR 머지로만 변경을 반영한다.

강제 장치는 다음과 같다.

- GitLab 보호 브랜치에서 `main`·`dev` 직접 push와 force push를 막는다.
- GitLab merge method는 "Merge commit"이다. MR 빌드(Jenkins)가 최신 `dev`를 workspace에서 합쳐 검사하므로, MR을 올린 뒤 `dev`가 바뀌어도 충돌이 없으면 다시 합치지 않고 머지한다. 빌드 뒤 들어온 변경과의 조합은 머지 후 `dev` push 빌드가 확인한다. 배포는 `dev` → `main` 릴리스 MR을 머지할 때만 한다(`docs/architecture/release-deploy-plan.md`).
- `.githooks/pre-push`는 `main`·`dev` 직접 push와 `origin/dev`보다 뒤처진 작업 브랜치의 push를 막는다.
- `scripts/gitlab_mr.py`는 MR을 만들기 전에 대상 브랜치의 최신 이력이 내 브랜치에 들어 있는지 검사한다.

## 이름 규칙

브랜치는 `{어디에 속하나}/{무엇으로 추적하나}` 형식을 쓴다. spec 작업은 `tasks.md`에 정의되어 있으므로 spec 폴더와 phase 코드로, spec 밖 작업은 Jira에만 있으므로 작업 종류와 Jira 키로 이름을 짓는다. 모든 MR 제목은 Jira 키로 끝낸다.

| 대상 | 형식 | 예시 |
| --- | --- | --- |
| 브랜치 | `{spec 폴더명}/{u번호 \| p번호 \| spec}` | `001-signup/u1`, `001-signup/p2`, `001-signup/spec` |
| MR 제목 | `S{spec 번호}-{U\|P}{번호} {label}: {설명} - {Jira 키}` | `S001-U1 feat: 이메일 가입 - S15P31E104-104` |
| 커밋 | `S{spec 번호}-{U\|P}{번호}-{태스크 ID} {label}: {설명}` | `S001-U1-T010 feat: User 모델 생성` |
| spec 밖 브랜치 | `{label}/{Jira 키}` | `fix/S15P31E104-130` |
| spec 밖 MR 제목 | `{label}: {설명} - {Jira 키}` | `fix: 로그인 오류 수정 - S15P31E104-130` |
| spec 밖 커밋 | `{label}: {설명}` | `fix: 로그인 오류 수정` |

- phase 브랜치가 아닌 곳(`001-signup/spec`, `dev` 등)에서는 코드 없이 `label: 설명`으로 커밋한다.
- 커밋 메시지는 `.githooks/commit-msg`가, spec 브랜치 이름은 `.githooks/pre-push`가 검사한다. 저장소를 받은 뒤 한 번 `git config core.hooksPath .githooks`를 실행한다. Windows에서 훅 파일을 복사해 넣었다면 `git update-index --chmod=+x .githooks/*`로 실행 권한을 넣고 커밋한다. Mac·Linux에서는 실행 권한이 없으면 git이 훅을 건너뛴다. Claude Code는 세션을 시작할 때 자동으로 설정한다.
- `.githooks/pre-push`는 phase 브랜치를 push할 때 push하는 커밋의 `tasks.md`에서 해당 phase 제목에 Jira 키가 없으면 막는다.
- 지금 작업의 코드는 브랜치 이름에서 읽는다. `001-signup/u1` → `S001-U1`, `001-signup/p2` → `S001-P2`
- MR 제목의 Jira 키는 작업하는 체크박스 줄 끝에 키가 있으면 그 키를 쓰고, 없으면 phase 제목 끝의 키를 쓴다.
- label은 Conventional Commits 타입인 `feat`, `fix`, `chore`, `refactor`, `test`, `docs`를 쓴다.
- 커밋에는 Jira 키를 넣지 않는다. 커밋과 Jira 이슈는 1:1이 아니며, MR 제목의 Jira 키로 GitLab Jira 연동이 MR과 그 안의 커밋을 이슈에 연결한다.
- phase 하나를 MR 여러 개로 나누면 같은 코드와 Jira 키를 쓰고 설명만 다르게 적는다.
- MR은 squash 머지하지 않는다. squash하면 체크박스별 커밋 이력이 사라진다.

## 브랜치 주의 사항

- 설치한 spec-kit(0.16.5)의 `/speckit-specify`는 git 브랜치를 만들지 않는다. `specs/001-signup` 폴더만 만들고, 지금 작업 중인 spec 폴더를 `.specify/feature.json`에 기록한다.
- spec 브랜치는 직접 만든다. `/speckit-specify` 직후 `git fetch origin` → `git switch -c 001-signup/spec origin/dev`. 아직 커밋하지 않은 spec 파일은 새 브랜치로 그대로 따라온다.
- 폴더 이름 그대로인 `001-signup` 브랜치는 만들지 않는다. 있으면 `refs/heads/001-signup exists` 오류가 나서 `001-signup/u1`을 만들 수 없다. 이미 만들었다면 원격에 올리기 전에 `git branch -m 001-signup 001-signup/spec`으로 바꾼다.
- `.specify/feature.json`은 gitignore 대상이라 체크아웃·워크트리마다 따로 있다. 새로 받은 저장소나 다른 워크트리, 또는 다른 spec으로 옮겨 갔을 때 `/speckit-plan`·`/speckit-tasks`·`/speckit-implement`가 엉뚱한 폴더를 보거나 폴더를 못 찾으면 `SPECIFY_FEATURE_DIRECTORY=specs/001-signup`을 설정하고 실행한다. 한 번 실행하면 `feature.json`에 저장된다.

## 커밋과 MR

- 체크박스 하나를 독립적으로 커밋할 수 있는 크기로 나누고, 체크박스마다 커밋 하나를 올린다.
- 체크박스 하나를 끝내면 바로 커밋하고 `tasks.md`에 `[x]`를 표시한다.
- 여러 커밋을 phase 단위로 묶어 MR을 올린다. MR 하나는 Story 또는 Task 이슈 하나에 대응한다.
- MR은 Draft로 열고, 체크박스와 로컬 검증을 마치면 ready로 바꾼다. Jenkins는 Draft MR을 빌드하지 않는다. 다시 빌드하려면 MR에 `/jenkins` 댓글을 남긴다(`mr` skill).

## 상태 전환

- phase의 첫 체크박스를 시작하면 phase 이슈를 In Progress로 바꾼다.
- phase의 체크박스가 모두 `[x]`가 되면 Done으로 바꾼다.
- 일부만 끝났으면 Done으로 바꾸지 않는다.
- 완료된 Jira 이슈는 다른 상태로 되돌리지 않는다. 다시 할 일이 생기면 C3처럼 변경 Task를 만든다. 지난 스프린트 집계와 이력을 지키기 위해서다.
- 변경 Task는 키가 붙은 체크박스 중 하나라도 `[x]`면 In Progress, 모두 `[x]`면 Done으로 바꾼다.

## 의존 관계

- Foundational phase가 끝나야 User Story 작업을 시작한다.
- Foundational Task에서 각 Story로 `blocks` 링크를 건다.

## tasks 템플릿 규칙

- `.specify/templates/tasks-template.md`에 체크박스 하나가 독립적으로 커밋할 수 있는 크기가 되도록 나누는 규칙을 넣는다.
- spec-kit이 실패하는 테스트 작성과 구현을 별도 태스크로 만들 때 두 태스크를 묶을지는 팀에서 정한다. 테스트만 먼저 커밋하면 CI가 실패할 수 있다.

출처: spec-kit의 `templates/tasks-template.md`, `templates/commands/tasks.md`와 프로젝트의 `.specify/templates/`.

## 전체 구조 예시

```text
Epic (spec.md)              S001       S15P31E104-118
├─ Task  Setup              S001-P1    S15P31E104-119
├─ Task  Foundational       S001-P2    S15P31E104-120  ── blocks ──> 각 Story
├─ Story US1 회원가입 (P1)  S001-U1    S15P31E104-121
│    커밋: S001-U1-T010 feat: User 모델 생성
│    커밋: S001-U1-T011 feat: 회원가입 API 추가
├─ Story US2 ... (P2)       S001-U2    S15P31E104-122
└─ Task  Polish             S001-P5    S15P31E104-125
```
