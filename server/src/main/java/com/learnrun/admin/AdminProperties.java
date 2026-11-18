package com.learnrun.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.admin.*} 설정. 어드민 시스템 정보 화면(spec FR-020)에 그대로 보인다.
 *
 * @param grafanaUrl tailnet 안 Grafana 주소.
 * @param jenkinsUrl tailnet 안 Jenkins 주소.
 * @param buildCommit 배포된 서버 이미지의 커밋. 이미지 빌드 때 {@code LEARNRUN_BUILD_COMMIT}으로 넣는다(research R9).
 * @param qaRunsEnabled 운영자 러닝 기록 넣기(QA용)를 받을지. 꺼져 있으면 403이다.
 */
@ConfigurationProperties("learnrun.admin")
public record AdminProperties(
    @DefaultValue("http://k15e104:3001") String grafanaUrl,
    @DefaultValue("http://k15e104:8081/jenkins/") String jenkinsUrl,
    @DefaultValue("unknown") String buildCommit,
    @DefaultValue("false") boolean qaRunsEnabled) {}
