---
name: mr
description: GitLab MR을 만들거나 MR 설명을 쓸 때 쓴다. 템플릿대로 채운 설명으로 MR을 만들거나 기존 MR의 설명을 채운다.
---

0. 대상 브랜치(기본 `dev`)의 최신을 먼저 합친다: `git fetch origin` → `git merge origin/dev` → 충돌이 있으면 해결하고 테스트 → push. 최신이 빠져 있거나 push하지 않은 커밋이 있으면 스크립트가 막는다.
1. 제목은 `git-naming` skill(`.agents/skills/git-naming/SKILL.md`)대로 만든다. 예: `S001-U1 feat: 이메일 가입 - S15P31E104-104`, spec 밖 작업은 `fix: 설명 - S15P31E104-130`.
2. `.gitlab/merge_request_templates/Default.md`를 복사해 임시 파일(저장소 밖, 예: 시스템 임시 폴더의 `mr-body.md`)에 채운다. 근거는 `git log <대상 브랜치>..HEAD`의 커밋, `git diff <대상 브랜치>...HEAD`, `tasks.md`의 해당 phase다.
   - 개요: 이 MR이 무엇을 왜 하는지 한두 문장.
   - 관련 작업: Jira 키, spec·phase 코드와 `specs/` 경로, 커밋한 태스크 ID.
   - 변경사항: 파일 나열이 아니라 동작 단위 목록.
   - 상세설명(선택): 이렇게 구현한 이유, 검토한 다른 방법, 알고 있는 한계.
   - 화면(선택): UI가 바뀌었으면 스크린샷 자리와 무엇을 찍어야 하는지.
   - 검증: 실제로 실행한 테스트·명령과 결과. 실행하지 않은 것을 했다고 쓰지 않는다.
   - 리뷰 포인트(선택): 확신이 없거나 리뷰어가 봐야 할 곳.
   - 체크리스트: 실제로 한 항목만 `[x]`로 바꾼다.
   - 필수 칸(개요, 관련 작업, 변경사항, 검증, 체크리스트)은 지우지 않는다. 내용이 없으면 "없음"과 이유를 쓴다.
   - 선택 칸(상세설명, 화면, 리뷰 포인트)은 내용이 없으면 헤딩째 지운다.
   - HTML 주석(`<!-- -->`)은 지운다.
3. 확인: `python scripts/gitlab_mr.py --title "<제목>" --body-file <임시 파일> [--target <브랜치>]` — 필수 칸 누락, 빈 칸, 제목 형식을 검사한다.
4. 제목과 설명 전문을 사용자에게 보여 주고 확인받는다. **확인 전에는 `--apply`를 실행하지 않는다.**
5. 브랜치가 원격에 없으면 먼저 push한다. 새 MR은 같은 명령에 `--apply --draft`를 붙여 Draft로 만든다. 이미 열린 MR이 있으면 `--apply`로 제목과 설명만 바꾸고 Draft 여부는 그대로 둔다. Draft MR은 Jenkins 빌드와 자동 리뷰가 돌지 않는다.
   - 해당 phase의 체크박스를 모두 끝내고 로컬 검증을 마쳤으면 `--apply --ready`로 바꾼다. Draft를 풀고 MR에 `/jenkins` 댓글을 남겨 빌드를 건다.
   - ready MR에 push했는데 1분 안에 MR 커밋에 `jenkins/build` 상태가 생기지 않으면 MR에 `/jenkins` 댓글을 남겨 다시 빌드한다.
6. 인증은 저장된 git 자격 증명을 쓴다. 스크립트가 실패하면 출력된 이유를 알려 주고 멈춘다. 자격 증명이나 토큰을 대화로 받거나 출력하지 않는다.
7. 결과로 나온 MR 주소를 알려 주고 임시 파일을 지운다.
8. 머지하기 직전에도 0번을 다시 한다. MR을 올린 사이에 `dev`가 바뀌었으면 GitLab이 머지를 막는다(semi-linear history).
