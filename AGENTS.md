# 개발 지침

모든 코딩 에이전트(Claude Code, Codex, Cursor, Gemini 등)가 따르는 공통 규칙이다. `CLAUDE.md`는 이 파일을 불러오고 Claude Code 전용 내용만 더한다. 규칙을 바꿀 때는 이 파일과 `.agents/skills/`를 고친다.

## 세션을 시작할 때

- 코드·문서·Jira를 건드리기 전에 이 파일과 `docs/conventions/` 아래 문서를 읽는다(`.specify/memory/constitution.md` 원칙 I).
- 화면 작업이면 `DESIGN.md`도 읽는다.
- `git config core.hooksPath`가 `.githooks`인지 확인하고, 아니면 `git config core.hooksPath .githooks`로 맞춘다. 커밋 메시지·브랜치 이름·push 검사가 이 훅에 있다.

## 코드 작업을 시작할 때

- 먼저 이 작업의 Jira 이슈를 확인한다. phase 작업이면 `tasks.md`의 phase 제목 끝 키, spec 밖 작업이면 사용자에게 받은 Jira 키다.
- 키가 없거나 spec과 요청이 다르면 바로 코드를 고치지 말고 `docs/conventions/jira.md`의 `## 작업 시작 전 확인`에서 상황(A~E)을 찾아 그 순서대로 spec과 Jira를 먼저 맞춘다.
- Jira에 쓰는 일은 사용자 확인을 받은 뒤에만 한다. 완료된 Jira 이슈는 되돌리지 않는다.
- Jira 이슈를 만들 때는 생성자 본인을 담당자로 지정하고, Epic이 아닌 이슈에는 스토리 포인트와 상위 Epic을 넣는다. 자세한 규칙은 `docs/conventions/jira.md`를 따른다.
- 브랜치는 `origin/dev` 최신에서 만들고, 위로 통합(push, MR, 머지)하기 전에는 항상 상위 브랜치 최신을 먼저 `git merge`로 합친다.
- 배포는 `dev → main` 릴리스 MR을 머지할 때 한다. dev push는 검사만 한다. 릴리스 전 `origin/main`을 dev에 먼저 merge하고 검증한다. main·dev 직접 push 금지는 그대로 적용한다.

## 하지 않는 것

- `git rebase`
- `git push --force`, `git push -f`
- `--no-verify`로 훅 우회
- `main`·`dev`에 직접 push

## 화면(UI)을 만들거나 고칠 때

- 구현 전에 `docs/design/screens.md`에서 화면의 Figma 노드를 찾아 Figma MCP(`get_design_context`, `get_screenshot`)로 연다.
- 공용 UI는 `core/designsystem` 컴포넌트를 먼저 쓴다. 없으면 designsystem에 추가하고 상태별 `@Preview`를 붙인 뒤 쓴다(`DESIGN.md`의 공용 UI 우선).
- 레포 루트 `DESIGN.md`의 색·타이포그래피·간격·반경 토큰을 따른다. 색·글자·간격·반경·그림자는 `LearnRunTheme` 토큰으로만 쓰고, 화면 코드에 hex 색이나 크기 숫자를 직접 쓰지 않는다.
- 필요한 값이 `DESIGN.md`에 없으면 임의로 만들지 말고 `DESIGN.md`에 먼저 추가한 뒤 쓴다.
- 디오라마 시안은 확정됐다. 화면 구성은 spec과 시안을 함께 따르되 다르면 spec을 우선하고, 다른 점은 `docs/design/screens.md`에 적는다.

## 브랜치·커밋·MR을 만들 때

- `git-naming` skill(`.agents/skills/git-naming/SKILL.md`)을 따른다.

## MR을 만들거나 MR 설명을 쓸 때

- `mr` skill(`.agents/skills/mr/SKILL.md`)을 따른다. 필수 칸은 비어도 지우지 않고 "없음"과 이유를 쓰며, 선택 칸은 내용이 없으면 헤딩째 지운다.
- 커밋 본문은 필수가 아니다. 설명은 MR에 모은다.

## spec을 Jira에 올리거나 Jira 상태를 맞출 때

- `speckit-jira` skill(`.agents/skills/speckit-jira/SKILL.md`)을 쓴다. 규칙은 `docs/conventions/jira.md`에 있다.
- `tasks.md`의 phase 제목 끝 Jira 키(`(S15P31E104-104)`)는 지우지 않는다.

## 텍스트를 쓰거나 고칠 때

- 번역투나 교과서식 표현을 피하고, 한국 개발자가 기술 문서와 코드 리뷰에서 실제로 쓰는 용어와 문장으로 쓴다.

## skill 목록

skill을 자동으로 불러오지 못하는 에이전트는 상황에 맞는 `SKILL.md`를 직접 열어 그대로 따른다.

레포 규칙 skill (`.agents/skills/`)

| skill | 쓰는 때 |
| --- | --- |
| `git-naming` | 브랜치·커밋 메시지·MR 제목을 만들 때, tasks.md 체크박스를 끝냈을 때 |
| `mr` | GitLab MR을 만들거나 MR 설명을 쓸 때 |
| `speckit-jira` | spec의 tasks.md를 Jira Epic·Story·Task로 올리거나 상태를 맞출 때 |

spec-kit 워크플로 (`.claude/skills/speckit-*/SKILL.md`)

| skill | 쓰는 때 |
| --- | --- |
| `speckit-constitution` | 프로젝트 원칙(constitution) 작성·개정 |
| `speckit-specify` | 기능 설명으로 spec.md 작성·수정 |
| `speckit-clarify` | spec의 모호한 부분을 질문으로 좁히기 |
| `speckit-plan` | spec으로 plan.md 등 설계 산출물 작성 |
| `speckit-tasks` | plan으로 tasks.md 작성 |
| `speckit-checklist` | 요구사항 품질 체크리스트 작성 |
| `speckit-analyze` | spec·plan·tasks 사이 일관성 점검(읽기 전용) |
| `speckit-implement` | tasks.md 순서대로 구현 |
| `speckit-converge` | 구현 결과와 spec을 대조해 남은 작업을 tasks.md에 추가 |
| `speckit-taskstoissues` | tasks를 GitHub 이슈로 변환 |

- spec-kit이 생성한 파일이라 손으로 고치거나 복사하지 않는다. 해시가 `.specify/integrations/claude.manifest.json`에 기록돼 있다.
- 이 파일들 안의 `$ARGUMENTS`는 사용자가 준 요청 내용이고, `/speckit-xxx`는 `speckit-xxx` skill을 뜻한다.
- 특정 에이전트용 파일이 따로 필요하면 `specify` CLI로 그 에이전트 integration을 추가한다.
