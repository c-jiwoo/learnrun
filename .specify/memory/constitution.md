<!--
Sync Impact Report
- Version change: 1.0.0 → 1.0.1 (PATCH, 2026-11-16)
- Modified sections:
  - 추가 제약: 규칙 원본을 `AGENTS.md`(공통 개발 지침)와 `.agents/skills/`, `docs/conventions/*.md`로
    고쳤다. `CLAUDE.md`는 `AGENTS.md`를 불러오고 Claude Code 전용 내용만 더하는 진입점이다.
  - 원칙 I: 리뷰어 질문의 규칙 문서를 `AGENTS.md`·`docs/`로 고쳤다.
  - Governance: 런타임 개발 지침을 담는 문서를 `AGENTS.md`로 고쳤다.
- Removed sections: none
- Templates: 수정 없음. plan-template.md의 Constitution Check 게이트가 이 문서를 런타임에 읽는다.
- Follow-up TODOs:
  - (해결, 2026-11-16) AGENTS.md, CLAUDE.md, docs/가 `dev`에 들어와 원칙 I의 대상 파일이 모두 있다.
  - docs/conventions/jira.md 는 "상태: 초안"이다. 확정되면 원칙 II~IV와 대조해 PATCH 개정한다.

이전 보고(1.0.0, 2026-10-16)
- Version change: (unfilled template, no version) → 1.0.0
- Modified principles: I~V 신설(세션 시작 시 컨텍스트 확인, 스펙과 Jira가 먼저다, 브랜치·통합 규칙,
  이름 규칙과 커밋 단위, 한국 개발자의 글)
- Added sections: 추가 제약 (문서 위치 · 도구), 개발 워크플로
-->

# 런런 (Learn Run) Constitution

## Core Principles

### I. 세션 시작 시 컨텍스트 확인 (NON-NEGOTIABLE)

- 사람이든 AI 에이전트든, 세션을 시작하면 코드·문서·Jira를 건드리기 전에 다음을 **반드시**
  읽는다.
  1. 레포 루트의 `AGENTS.md`
  2. 레포 루트의 `CLAUDE.md`
  3. `docs/` 디렉터리 — 최소한 `docs/conventions/` 아래 전부
- `AGENTS.md`가 Cushion 라이브러리를 가리키면 `doc_outline`으로 그 라이브러리의 문서 목차까지
  확인한다. 문서를 통째로 읽지 않고 작업에 필요한 섹션만 가져온다.
- 셋 중 하나라도 없으면 "없다"고 명시하고 진행한다. 없다고 해서 임의로 만들지 않으며, 다른
  브랜치(`origin/test/project-template` 등)에 있으면 그 사실을 사용자에게 알린다.
- 이 확인을 건너뛰고 한 작업은 규칙 위반으로 본다. 리뷰어는 MR이 `AGENTS.md`·`docs/` 규칙과
  어긋나면 "세션 시작 확인을 했는가"부터 묻는다.

근거: 이 레포의 규칙은 코드가 아니라 `AGENTS.md`·`CLAUDE.md`·`docs/`에 있다. 읽지 않고
시작한 세션은 브랜치 규칙·Jira 규칙·글쓰기 규칙을 모두 어긴 결과물을 만든다.

### II. 스펙과 Jira가 먼저다

- 코드 작업은 Jira 이슈에서 시작한다. phase 작업이면 `tasks.md`의 phase 제목 끝 키, spec 밖
  작업이면 사용자에게 받은 Jira 키가 있어야 한다.
- 키가 없거나 spec과 요청이 다르면 코드를 고치지 않는다. `docs/conventions/jira.md`의
  `## 작업 시작 전 확인`에서 상황(A~E)을 찾아 그 순서대로 spec과 Jira를 먼저 맞춘다.
- `tasks.md`가 원본이고 Jira는 `tasks.md`에서 한 방향으로만 맞춘다. 동기화는 `/speckit-jira`로
  한다.
- Jira에 쓰는 일(이슈 생성·수정·링크·상태 전환)은 사용자 확인을 받은 뒤에만 한다. 완료된
  Jira 이슈는 다른 상태로 되돌리지 않는다.
- `tasks.md`의 Epic 키와 phase 제목 끝 Jira 키는 지우지 않는다. `/speckit-tasks`를 다시 실행해도
  유지한다.

근거: spec·tasks·Jira가 어긋나면 같은 일을 두 번 하거나 중복 이슈가 생긴다. 원본을 하나로 두고
한 방향으로만 흘려야 이력이 지켜진다.

### III. 브랜치·통합 규칙

- 브랜치 구조는 `main ← dev ← 작업 브랜치`다. 작업 브랜치는 항상 `origin/dev` 최신에서 만든다.
- 위로 통합(push, MR 생성, MR 머지)하기 전에는 항상 `git fetch origin` 뒤 상위 브랜치 최신을
  `git merge`로 내 브랜치에 먼저 합친다. 충돌은 내 브랜치에서 해결하고 검증한 상태로만 올린다.
- `git merge`만 쓴다. rebase, force push, reset 후 push는 쓰지 않는다.
- `main`·`dev`에는 직접 push하지 않는다. 변경은 MR 머지로만 반영한다.
- MR은 squash 머지하지 않는다. 체크박스별 커밋 이력이 사라지기 때문이다.
- 강제 장치(`.githooks/pre-push`, `.githooks/commit-msg`, GitLab 보호 브랜치, `scripts/gitlab_mr.py`
  검사)를 우회하지 않는다. 저장소를 받은 뒤 `git config core.hooksPath .githooks`를 한 번
  실행한다.

근거: 이력을 다시 쓰지 않아야 여러 사람이 같은 브랜치 위에서 안전하게 일한다. 상위 최신을
먼저 받는 규칙이 있어야 머지 충돌이 상위 브랜치가 아니라 내 브랜치에서 터진다.

### IV. 이름 규칙과 커밋 단위

- 이름은 `docs/conventions/jira.md`의 `## 이름 규칙` 표를 따른다. 요약:
  - spec 브랜치 `{spec 폴더명}/{u번호 | p번호 | spec}` — 예 `001-signup/u1`
  - spec 밖 브랜치 `{label}/{Jira 키}` — 예 `fix/S15P31E104-130`
  - MR 제목은 Jira 키로 끝낸다 — 예 `S001-U1 feat: 이메일 가입 - S15P31E104-104`
  - 커밋 `S{spec 번호}-{U|P}{번호}-{태스크 ID} {label}: {설명}` — 예
    `S001-U1-T010 feat: User 모델 생성`
  - label은 `feat`, `fix`, `chore`, `refactor`, `test`, `docs`만 쓴다.
- 커밋에는 Jira 키를 넣지 않는다. 연결은 MR 제목의 키로 한다.
- `tasks.md` 체크박스 하나는 독립적으로 커밋할 수 있는 크기여야 하고, 체크박스마다 커밋 하나를
  올린다. 체크박스를 끝내면 바로 커밋하고 `[x]`를 표시한다.
- MR 하나는 phase 하나(Story 또는 Task 이슈 하나)에 대응한다.
- 완료된 체크박스는 `[ ]`로 되돌리지 않는다. 변경은 새 체크박스로 추가하고 `(T010 변경)`처럼
  원래 태스크 ID를 적는다.

근거: 브랜치 이름에서 지금 작업의 코드(`S001-U1`)를 읽고, 커밋 이력이 체크박스와 1:1로
대응해야 어디까지 했는지 코드와 Jira 양쪽에서 같은 답이 나온다.

### V. 한국 개발자의 글

- spec, 문서, 주석, MR 설명은 한국 개발자가 기술 문서와 코드 리뷰에서 실제로 쓰는 용어와
  문장으로 쓴다. 번역투와 교과서식 표현을 쓰지 않는다.
- MR 설명의 필수 칸은 비어도 지우지 않고 "없음"과 이유를 쓴다. 선택 칸은 내용이 없으면
  헤딩째 지운다.
- 커밋 본문은 필수가 아니다. 설명은 MR에 모은다.
- Codex 플러그인이 있으면 spec·문서·주석·MR 설명 작성을 `codex:codex-rescue` 에이전트에
  맡기고, 없으면 직접 쓴다.

근거: 읽는 사람이 팀원이다. 팀원이 쓰는 말로 써야 리뷰에서 걸리지 않고 그대로 통과한다.

## 추가 제약 (문서 위치 · 도구)

- 규칙의 원본은 `AGENTS.md`(모든 코딩 에이전트가 따르는 개발 지침)와 `.agents/skills/`,
  `docs/conventions/*.md`다. `CLAUDE.md`는 `AGENTS.md`를 불러오고 Claude Code 전용 내용만 더하는
  진입점이다. 이 헌법은 그중 바뀌지 않아야 할 핵심만 적는다. 세부 절차가 헌법과 어긋나면 헌법이 이긴다. 헌법을 바꾸고 싶으면 개정한다.
- 에이전트가 쓰는 도구·라이브러리(예: Cushion 라이브러리 slug) 연결 정보도 `AGENTS.md`에 둔다.
  `/cushion-use`로 라이브러리를 정하면 `AGENTS.md`에 기록한다.
- 프로젝트 스펙·ADR·런북·회의록이 Cushion에 있으면 레포에 복사본을 만들지 않는다. `doc_outline`
  → `doc_get(heading)` 순서로 필요한 섹션만 읽고, 고칠 때는 `base_sha`를 반드시 넘긴다.
- spec-kit 산출물(`specs/NNN-기능명/spec.md`, `plan.md`, `tasks.md`)은 레포에 둔다.
- Jira 프로젝트 키는 `S15P31E104`, 원격은 `lab.ssafy.com/s15-final/S15P31E104`(GitLab)다.
  GitLab 기본 브랜치는 `dev`다.

## 개발 워크플로

1. 세션 시작 — 원칙 I 수행. `AGENTS.md`, `CLAUDE.md`, `docs/`를 읽고 없는 파일은 알린다.
2. 작업 확인 — 원칙 II의 상황(A~E)을 판정한다. spec이 없으면 `/speckit-specify`부터,
   spec·tasks는 있는데 Jira 키가 없으면 `/speckit-jira`부터 시작한다.
3. 브랜치 — `git fetch origin` → `git switch -c <브랜치> origin/dev`. 이름은 원칙 IV.
4. 구현 — 체크박스 하나 = 커밋 하나. 끝낸 체크박스는 바로 `[x]`. phase 첫 체크박스를 시작할 때
   Jira 이슈를 In Progress로, 모두 `[x]`면 Done으로 바꾼다(사용자 확인 후).
5. 통합 — `git fetch origin` → `git merge origin/dev` → 충돌 해결·테스트 → push → MR.
   MR 제목은 Jira 키로 끝낸다. MR 설명은 `mr` skill을 따른다.
6. 리뷰 게이트 — 리뷰어는 다음을 확인한다. 하나라도 어긋나면 머지하지 않는다.
   - 브랜치·커밋·MR 제목이 원칙 IV를 따르는가
   - 상위 브랜치 최신이 들어 있는가(원칙 III)
   - `tasks.md`의 Jira 키가 유지되는가(원칙 II)
   - `plan.md`의 Constitution Check가 통과했는가
7. Foundational phase가 끝나야 User Story 작업을 시작한다.

## Governance

- 이 헌법은 `AGENTS.md`, `CLAUDE.md`, `docs/conventions/*.md`, spec, plan, 코드보다 우선한다. 위반 MR은
  머지하지 않는다. "임시" 우회는 없다. 필요하면 개정 MR을 올린다.
- 개정은 `dev`로 올리는 MR로 한다. MR 리뷰에서 팀원 합의를 받고, 본문에 무엇을 왜 바꾸는지
  적는다. 개정 MR은 `docs` label을 쓴다.
- 버전은 시맨틱 버저닝으로 올린다.
  - MAJOR: 원칙 제거, 원칙 재정의, 호환되지 않는 거버넌스 변경
  - MINOR: 원칙·절 추가, 기존 지침의 실질적 확장
  - PATCH: 문구·오타·비의미적 정리
- 개정하면 이 문서 하단의 버전·날짜를 갱신하고, 영향받는 spec의 `plan.md` Constitution Check를
  다시 돈다.
- `plan.md`의 Complexity Tracking 표는 헌법 위반을 정당화하는 데 쓰지 않는다. 헌법 위반이면
  비어 있어야 하고, 위반이 필요하면 헌법을 먼저 개정한다.
- 컴플라이언스 확인 시점은 두 곳이다. 세션 시작(원칙 I)과 MR 리뷰 게이트(개발 워크플로 6).
- 런타임 개발 지침은 `AGENTS.md`가 담는다(`CLAUDE.md`는 진입점). 헌법과 `AGENTS.md`가 어긋나면
  헌법 개정 또는 `AGENTS.md` 수정 중 하나를 같은 MR에서 끝낸다.

**Version**: 1.0.1 | **Ratified**: 2026-10-16 | **Last Amended**: 2026-11-16
