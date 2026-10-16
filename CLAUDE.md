# 개발 지침

## 코드 작업을 시작할 때

- 먼저 이 작업의 Jira 이슈를 확인한다. phase 작업이면 `tasks.md`의 phase 제목 끝 키, spec 밖 작업이면 사용자에게 받은 Jira 키다.
- 키가 없거나 spec과 요청이 다르면 바로 코드를 고치지 말고 `docs/conventions/jira.md`의 `## 작업 시작 전 확인`에서 상황(A~E)을 찾아 그 순서대로 spec과 Jira를 먼저 맞춘다.
- Jira에 쓰는 일은 사용자 확인을 받은 뒤에만 한다. 완료된 Jira 이슈는 되돌리지 않는다.
- 브랜치는 `origin/dev` 최신에서 만들고, 위로 통합(push, MR, 머지)하기 전에는 항상 상위 브랜치 최신을 먼저 `git merge`로 합친다. rebase·force push는 쓰지 않는다.

## 브랜치·커밋·MR을 만들 때

- `git-naming` skill을 따른다.

## MR을 만들거나 MR 설명을 쓸 때

- `mr` skill을 따른다. 필수 칸은 비어도 지우지 않고 "없음"과 이유를 쓰며, 선택 칸은 내용이 없으면 헤딩째 지운다.
- 커밋 본문은 필수가 아니다. 설명은 MR에 모은다.

## spec을 Jira에 올리거나 Jira 상태를 맞출 때

- `/speckit-jira`를 쓴다. 규칙은 `docs/conventions/jira.md`에 있다.
- `tasks.md`의 phase 제목 끝 Jira 키(`(S15P31E104-104)`)는 지우지 않는다.

## 텍스트를 쓰거나 고칠 때

- spec, 문서, 주석, MR 설명은 Codex 플러그인이 있으면 `codex:codex-rescue` 에이전트에 맡기고, 없으면 직접 쓴다.
- 번역투나 교과서식 표현을 피하고, 한국 개발자가 기술 문서와 코드 리뷰에서 실제로 쓰는 용어와 문장으로 쓴다.
