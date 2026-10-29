# Jenkins controller. 빌드도 이 컨테이너에서 돈다. Android는 노트북 agent가 붙어 있으면 거기서 돈다(infra/jenkins/agent/, 같은 SDK 패키지).
# - JDK 21: 서버 빌드와 Android Gradle 실행에 같이 쓴다.
# - Docker CLI: 호스트 Docker socket으로 Testcontainers와 서버 이미지 빌드·배포를 한다.
# - Android SDK: compileSdk 플랫폼·build-tools·platform-tools.
# - Node.js 22·pnpm: web/ 검사(lint·typecheck·format:check·build). web/Dockerfile과 같은 Node 22를 쓴다.
FROM jenkins/jenkins:lts-jdk21

USER root

RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl gnupg unzip jq \
 && install -m 0755 -d /etc/apt/keyrings \
 && curl -fsSL https://download.docker.com/linux/debian/gpg -o /etc/apt/keyrings/docker.asc \
 && echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/debian $(. /etc/os-release && echo $VERSION_CODENAME) stable" \
    > /etc/apt/sources.list.d/docker.list \
 && apt-get update \
 && apt-get install -y --no-install-recommends docker-ce-cli docker-buildx-plugin docker-compose-plugin \
 && rm -rf /var/lib/apt/lists/*

# pnpm 버전은 web/package.json의 packageManager와 맞춘다.
ARG PNPM_VERSION=11.10.0
RUN curl -fsSL https://deb.nodesource.com/gpgkey/nodesource-repo.gpg.key | gpg --dearmor -o /etc/apt/keyrings/nodesource.gpg \
 && echo "deb [signed-by=/etc/apt/keyrings/nodesource.gpg] https://deb.nodesource.com/node_22.x nodistro main" \
    > /etc/apt/sources.list.d/nodesource.list \
 && apt-get update \
 && apt-get install -y --no-install-recommends nodejs \
 && rm -rf /var/lib/apt/lists/* \
 && npm install -g pnpm@${PNPM_VERSION} \
 && npm cache clean --force

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=/opt/android-sdk
# compileSdk 37은 패키지 이름이 platforms/android-37.0이고 새 cmdline-tools의 android CLI로 받는다.
# compileSdk를 올리면 아래 패키지도 같이 맞춘다. build-tools 36은 AGP가 기본으로 요구해 없으면 빌드 때마다 받는다.
ARG ANDROID_CMDLINE_TOOLS=https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
ARG ANDROID_PACKAGES="platforms/android-37.0 build-tools/37.0.0 build-tools/36.0.0 platform-tools"
RUN mkdir -p ${ANDROID_HOME}/cmdline-tools \
 && curl -fsSL ${ANDROID_CMDLINE_TOOLS} -o /tmp/cmdline-tools.zip \
 && unzip -q /tmp/cmdline-tools.zip -d ${ANDROID_HOME}/cmdline-tools \
 && mv ${ANDROID_HOME}/cmdline-tools/cmdline-tools ${ANDROID_HOME}/cmdline-tools/latest \
 && rm /tmp/cmdline-tools.zip \
 && yes | ${ANDROID_HOME}/cmdline-tools/latest/bin/android --sdk=${ANDROID_HOME} sdk install ${ANDROID_PACKAGES} > /dev/null \
 && chown -R jenkins:jenkins ${ANDROID_HOME}

USER jenkins

COPY --chown=jenkins:jenkins plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli --plugin-file /usr/share/jenkins/ref/plugins.txt
