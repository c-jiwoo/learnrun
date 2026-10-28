# 개발 서버 이미지. ./gradlew bootJar 결과를 그대로 담는다(Jenkinsfile 배포 단계).
FROM eclipse-temurin:21-jre

RUN useradd --system --uid 10001 learnrun
WORKDIR /app
COPY build/libs/learnrun-server-0.0.1-SNAPSHOT.jar app.jar

# 016 어드민 시스템 정보의 배포 커밋. Jenkinsfile 배포 단계가 --build-arg로 넘긴다.
ARG GIT_COMMIT=unknown
ENV LEARNRUN_BUILD_COMMIT=${GIT_COMMIT}

USER learnrun
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
