# Android 빌드용 노트북 agent

9~18시 Android 빌드를 빠르게 하려고 Android 단계는 노트북 agent `android-laptop`(라벨 `android`)에서 돈다. 노트북이 꺼져 있으면 Jenkinsfile이 EC2에서 `--max-workers=2`·Kotlin in-process로 대신 빌드한다(`docs/troubleshooting/2026-10-28-jenkins-android-oom.md`). 계획: `docs/architecture/android-ci-laptop-agent-plan.md`.

- 노트북: Galaxy Book(Core Ultra 9 185H, RAM 64GB), WSL `Ubuntu-24.04`, JDK 21, Android SDK `~/Android/Sdk`
- 접속: 노트북이 tailnet으로 `http://100.117.255.125:8081/jenkins/`에 WebSocket으로 붙는다. EC2 포트를 새로 열지 않는다.
- 작업 폴더 `~/jenkins-agent`, Gradle 홈 `~/jenkins-agent/gradle-home`(개발용 `~/.gradle`과 나눔)

## 설치

1. EC2에서 `git pull` 뒤 casc를 다시 읽는다(`infra/README.md`의 casc 반영). Jenkins에 `android-laptop` 노드가 생긴다.
2. Jenkins 화면 Nodes > `android-laptop`에서 secret 값을 파일로 저장한다(예: `~/agent-secret`). 대화·커밋에 남기지 않는다.
3. WSL에서 `infra/jenkins/agent/setup.sh ~/agent-secret` 뒤 `rm ~/agent-secret`.
4. Jenkins 화면에서 노드가 online인지 본다.

## 노트북이 꺼지지 않게

- WSL은 열린 터미널이 없으면 VM을 내린다. `C:\Users\<사용자>\.wslconfig`에 아래를 두고 `wsl --shutdown` 뒤 다시 연다.
  ```
  [wsl2]
  vmIdleTimeout=-1
  ```
- Windows 로그인 때 WSL이 뜨게 작업 스케줄러에 `wsl.exe -d Ubuntu-24.04 --exec /bin/sleep infinity`(로그온 시, 숨김)를 등록한다. 그러면 systemd가 agent를 띄운다.
- 전원 연결 시 절전 안 함, 덮개를 닫아도 아무것도 안 함으로 둔다.

## 확인·문제

- 상태: `systemctl --user status jenkins-agent`, 로그: `journalctl --user -u jenkins-agent -f`
- 빌드 로그 첫머리에 `Android는 android-laptop에서 빌드한다.`가 나오면 노트북에서 돈 것이다. `노트북 agent가 없어 이 서버에서 Android를 빌드한다.`면 EC2에서 돈 것이다.
- 노트북을 오래 쓰지 않을 때는 `systemctl --user stop jenkins-agent`. EC2가 대신 빌드한다.
