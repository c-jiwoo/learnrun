@AGENTS.md

# Claude Code 전용

- 공통 규칙은 위에서 불러온 `AGENTS.md`에 있다. 규칙을 바꿀 때는 `AGENTS.md`와 `.agents/skills/`를 고치고, `.claude/skills/git-naming`, `.claude/skills/mr`, `.claude/commands/speckit-jira.md`는 원본을 가리키는 진입점으로만 둔다.
- `.claude/settings.json`이 rebase·force push를 deny 목록으로 막고, SessionStart 훅에서 `git config core.hooksPath .githooks`를 실행한다. `main`·`dev` 직접 push는 pre-push 훅이 막는다.
- spec, 문서, 주석, MR 설명은 Codex 플러그인이 있으면 `codex:codex-rescue` 에이전트에 맡기고, 없으면 직접 쓴다.
