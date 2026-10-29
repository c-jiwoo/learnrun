# Android 빌드용 노트북 agent (Docker)

9~18시 Android 빌드를 빠르게 하려고 Android 단계는 노트북 agent `android-laptop`(라벨 `android`)에서 돈다. 노트북이 꺼져 있으면 Jenkinsfile이 EC2에서 `--max-workers=2`·Kotlin in-process로 대신 빌드한다(`docs/troubleshooting/2026-10-28-jenkins-android-oom.md`). 계획: `docs/architecture/android-ci-laptop-agent-plan.md`.

- 노트북: Galaxy Book(Core Ultra 9 185H, RAM 64GB), Docker Desktop(WSL2)
- 이미지: `jenkins/inbound-agent:latest-jdk21` + EC2 Jenkins와 같은 Android SDK 패키지(`Dockerfile`). 노트북 개발 환경과 섞이지 않는다.
- 메모리 한도 16GB. 작업 폴더와 Gradle 캐시는 볼륨(`agent-work`, `gradle-cache`)이라 다시 만들어도 남는다.
- `gradle-cache` 볼륨은 agent 컨테이너만 쓴다. 빌드 시간을 재려고 같은 이미지로 컨테이너를 따로 띄울 때 이 볼륨을 붙이면, 컨테이너끼리 Gradle 캐시 잠금을 풀지 못해 Jenkins 빌드가 `Gradle could not start your build`(`FileWatchingFilter`, `journal-1.lock` 대기 시간 초과)로 실패한다(2026-10-29 #401~#414). 그래서 예전 `gradle-home`에서 이 이름으로 바꿨다. 측정용 컨테이너에는 `-v learnrun-measure-gradle:/home/jenkins/.gradle`처럼 다른 볼륨을 붙인다.
- 접속: 컨테이너가 tailnet으로 `http://100.117.255.125:8081/jenkins/`에 WebSocket으로 붙는다. 노트북 Tailscale이 켜져 있어야 한다. EC2 포트를 새로 열지 않는다.

## 띄우기

1. EC2에서 `git pull` 뒤 casc를 다시 읽는다(`infra/README.md`의 casc 반영). Jenkins에 `android-laptop` 노드가 생긴다.
2. Jenkins 화면 Nodes > `android-laptop`의 secret을 `agent.env`에 넣는다(`cp agent.env.example agent.env`). 대화·커밋에 남기지 않는다.
3. 이 폴더에서 `docker compose up -d --build`. Jenkins 화면에서 노드가 online인지 본다.

WSL에 Docker 통합을 켜지 않았으면 `docker` 대신 `docker.exe`(Docker Desktop `resources/bin`)를 쓴다.

## 켜 두기

- Docker Desktop 설정 "Start Docker Desktop when you sign in"을 켠다. 컨테이너는 `restart: unless-stopped`라 Docker가 뜨면 같이 뜬다.
- 전원 연결 시 절전 안 함, 덮개를 닫아도 동작 유지.
- 노트북을 빌드에 쓰지 않을 때는 `docker compose stop`. EC2가 대신 빌드한다.

## 확인·문제

- 로그: `docker compose logs -f`
- 빌드 로그 첫머리에 `Android는 android-laptop에서 빌드한다.`가 나오면 노트북에서 돈 것이다. `노트북 agent가 없어 EC2에서 Android를 빌드한다.`면 EC2에서 돈 것이다.
- 처음 한 번은 Gradle 캐시가 비어 의존성을 받느라 느리다.
