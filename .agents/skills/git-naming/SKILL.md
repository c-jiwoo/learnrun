---
name: git-naming
description: 브랜치를 만들거나, 커밋 메시지나 MR 제목·본문을 쓰거나, tasks.md 체크박스를 끝냈을 때 쓴다. spec 코드(S001-U1)·Jira 키를 어디서 가져와 어떤 형식으로 쓰는지 알려 준다.
---

1. `docs/conventions/jira.md`에서 `## 문서와 Jira 티켓 매핑`, `## 브랜치 구조와 통합`, `## 이름 규칙`, `## 커밋과 MR` 네 절만 읽는다. 파일 전체를 읽지 않는다.
   - 브랜치는 항상 `git fetch origin` 뒤 `git switch -c <브랜치> origin/dev`로 만든다.
   - push 전에는 `git fetch origin` 뒤 `git merge origin/dev`로 상위 최신을 먼저 합친다. rebase와 force push는 쓰지 않는다. `main`·`dev`에는 직접 push하지 않는다.
   - 릴리스는 `dev → main` MR로 한다. 그 전에는 `origin/main`을 dev에 먼저 merge하고 검증한다. main 머지 뒤에만 배포하며 dev push는 검사만 한다. 릴리스 MR 제목도 기존 label·Jira 키 규칙을 따른다.
2. 코드는 현재 브랜치 이름에서 만든다. `001-signup/u1` → `S001-U1`, `001-signup/p2` → `S001-P2`. phase 브랜치가 아니면 코드 없이 `label: 설명`으로 쓴다. spec 밖 작업의 브랜치는 `{label}/{Jira 키}`(예: `fix/S15P31E104-130`)로 만든다.
3. 커밋: 체크박스 하나를 끝낼 때마다 `S001-U1-T010 label: 설명`으로 커밋하고 `tasks.md`의 그 체크박스를 `[x]`로 바꾼다.
4. MR 제목: `S001-U1 label: 설명 - <Jira 키>`. Jira 키는 작업한 체크박스 줄 끝에 키가 있으면 그 키(완료된 phase의 변경 Task), 없으면 phase 제목 끝 키를 쓴다. spec 밖 작업은 `label: 설명 - <Jira 키>`로 쓴다. 없으면 지어내지 말고 `speckit-jira` skill(`.agents/skills/speckit-jira/SKILL.md`)부터 돌리라고 안내한다. MR 생성과 설명 작성은 `mr` skill(`.agents/skills/mr/SKILL.md`)을 따른다.
5. 커밋 메시지와 브랜치 이름은 `.githooks`가 검사한다. 훅에 막히면 출력된 형식대로 고쳐서 다시 실행한다. `--no-verify`로 우회하지 않는다.
