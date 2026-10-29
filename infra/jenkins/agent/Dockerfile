# 노트북 Android 빌드 agent. EC2 Jenkins 이미지(infra/jenkins/Dockerfile)와 같은 JDK 21·Android SDK 패키지를 쓴다.
# compileSdk를 올리면 두 Dockerfile의 ANDROID_PACKAGES를 같이 맞춘다. build-tools 36은 AGP가 기본으로 요구해 없으면 빌드 때마다 받는다.
FROM jenkins/inbound-agent:latest-jdk21
# 이 이미지의 RUN 셸은 pipefail이라 `yes |`가 SIGPIPE(141)로 실패한다. 그래서 `{ yes || true; }`로 감싼다.

USER root
RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip curl \
 && rm -rf /var/lib/apt/lists/*

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=/opt/android-sdk
ARG ANDROID_CMDLINE_TOOLS=https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
ARG ANDROID_PACKAGES="platforms/android-37.0 build-tools/37.0.0 build-tools/36.0.0 platform-tools"
RUN mkdir -p ${ANDROID_HOME}/cmdline-tools \
 && curl -fsSL ${ANDROID_CMDLINE_TOOLS} -o /tmp/cmdline-tools.zip \
 && unzip -q /tmp/cmdline-tools.zip -d ${ANDROID_HOME}/cmdline-tools \
 && mv ${ANDROID_HOME}/cmdline-tools/cmdline-tools ${ANDROID_HOME}/cmdline-tools/latest \
 && rm /tmp/cmdline-tools.zip \
 && { yes || true; } | ${ANDROID_HOME}/cmdline-tools/latest/bin/android --sdk=${ANDROID_HOME} sdk install ${ANDROID_PACKAGES} > /dev/null \
 && chown -R jenkins:jenkins ${ANDROID_HOME}

# 볼륨을 붙일 폴더를 jenkins 소유로 미리 만든다. 없으면 Docker가 root 소유로 만들어 Gradle이 캐시를 못 쓴다.
RUN mkdir -p /home/jenkins/.gradle /home/jenkins/agent && chown jenkins:jenkins /home/jenkins/.gradle /home/jenkins/agent

USER jenkins
