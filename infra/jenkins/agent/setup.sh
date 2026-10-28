#!/usr/bin/env bash
# 노트북(WSL)에 Jenkins agent를 설치한다. 사용: setup.sh <secret 파일>
# secret은 Jenkins 화면 Nodes > android-laptop에 나오는 값이다. 파일로만 받아 화면·기록에 남기지 않는다.
set -euo pipefail

secret_file=$1
dir=$HOME/jenkins-agent
mkdir -p "$dir/gradle-home" "$HOME/.config/systemd/user"
install -m 600 "$secret_file" "$dir/secret"
cp "$(dirname "$0")/jenkins-agent.service" "$HOME/.config/systemd/user/"
# 로그인 세션이 없어도 user 서비스가 돌게 한다.
sudo loginctl enable-linger "$USER"
systemctl --user daemon-reload
systemctl --user enable --now jenkins-agent
systemctl --user --no-pager status jenkins-agent | head -5
