package com.learnrun.feedback.port;

/** 템플릿 버전마다 정해진 응답 JSON 모양(018 contracts/feedback-provider.md 1.1.0). parser가 이 값으로 읽는 방법을 고른다. */
public enum ResponseFormat {
  /** feedback-v1(010): {@code {sentences, nextAction}}. */
  JSON_SENTENCES,
  /** report-v1(018 러닝 리포트): {@code {sections: {good, shortfall, next}, nextAction}}. */
  JSON_SECTIONS,
  /** weekly-v1(018 주간 리포트): {@code {summary, picks: {best, worst}, trends, plan}}. */
  JSON_WEEKLY
}
