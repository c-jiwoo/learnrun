---
name: speckit-jira
description: spec-kit tasks.md를 기준으로 Jira Epic·Story·Task를 만들고 상태를 맞춘다.
---

`scripts/speckit_jira.py`로 사용자가 준 spec 폴더(`specs/NNN-기능명`)의 spec을 Jira에 동기화한다. 규칙은 `docs/conventions/jira.md`를 따른다.

1. spec 폴더를 받지 못했으면 `specs/` 아래 폴더 목록을 보여 주고 고르게 한다.
2. `JIRA_EMAIL`, `JIRA_API_TOKEN`은 레포 루트 `.env.local`에서 읽는다(셸 환경 변수보다 우선). 값이 없으면 `.env.local`에 `KEY=VALUE`로 적는 방법만 안내하고 멈춘다. 토큰을 대화로 받지 않고, 출력하지 않는다.
3. 계획을 본다: `python scripts/speckit_jira.py <spec 폴더>`. 표의 포인트 열이 `?`인 줄이 새로 만들 이슈다.
4. 새 이슈마다 스토리 포인트를 추정한다. phase 체크박스의 작업 시간(구현·테스트·리뷰 반영 포함)을 더해 1시간 = 1점으로 잡고, 한 사람이 일주일에 50점 이상 처리한다고 보고 정한다(`docs/conventions/jira.md`의 `## 이슈를 만들 때 넣는 값`). 완료된 phase의 변경 Task는 phase 코드에 새 체크박스 시간만 더해 넣는다.
5. `--points <코드>=<점수>,...`를 붙여 다시 계획을 본다. 출력된 표와 포인트 합계를 그대로 보여 주고, 반영할지, 포인트를 고칠지, 새 이슈를 활성 스프린트에 넣을지(`--sprint`, 기본은 백로그) 묻는다. 포인트를 고치면 다시 dry-run해서 보여 준다. **확인을 받기 전에는 `--apply`를 실행하지 않는다.**
6. 확인을 받으면 같은 `--points`로 `python scripts/speckit_jira.py <spec 폴더> --apply --points ... [--sprint]`를 실행한다. 담당자(토큰 주인)와 상위 Epic은 스크립트가 넣는다. 스토리 포인트 필드를 못 찾았다고 멈추면 `.env.local`에 `JIRA_STORY_POINTS_FIELD=customfield_xxxxx`를 적는 방법을 안내한다.
7. 결과 출력과 `tasks.md`에 붙은 Jira 키를 보고한다. 커밋은 하지 않는다.

스크립트가 에러로 멈추면 출력을 보여 주고 멈춘다. 만든 이슈의 키는 이미 `tasks.md`에 기록돼 있으니 원인을 고친 뒤 다시 실행하면 이어서 진행된다.
