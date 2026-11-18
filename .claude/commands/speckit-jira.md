---
description: spec-kit tasks.md를 기준으로 Jira Epic·Story·Task를 만들고 상태를 맞춘다.
argument-hint: specs/NNN-기능명 [--sprint]
---

`.agents/skills/speckit-jira/SKILL.md`를 읽고 그대로 따른다. spec 폴더와 `--sprint` 여부는 `$ARGUMENTS`에서 가져온다. 이 파일은 Claude Code의 `/speckit-jira` 진입점이고, 내용은 `.agents/skills/`에 있는 원본만 고친다.
