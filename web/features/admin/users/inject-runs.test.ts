import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  defaultStartLocal,
  formatPace,
  injectRunsMessage,
  parseInjectRuns,
} from "./inject-runs.ts";

const NOW = Date.UTC(2026, 10, 16, 3, 0, 0); // 2026-11-16 12:00 KST

const valid = {
  latestStartedAt: "2026-11-16T07:00",
  distanceKm: "5",
  durationMinutes: "30",
  count: "3",
  intervalDays: "1",
  aiFeedback: "false",
  reason: "QA 기록 확인",
};

describe("parseInjectRuns", () => {
  it("한국 시간 시작 시각을 UTC ISO로 바꾼다", () => {
    const result = parseInjectRuns(valid, NOW);
    assert.ok("body" in result);
    assert.deepEqual(result.body, {
      latestStartedAt: "2026-11-15T22:00:00.000Z",
      distanceKm: 5,
      durationMinutes: 30,
      count: 3,
      intervalDays: 1,
      aiFeedback: false,
      reason: "QA 기록 확인",
      completeFirstAssessmentIfMissing: true,
    });
  });

  it("첫 측정 완료는 기본으로 켜고 끄면 false로 보낸다", () => {
    const off = parseInjectRuns({ ...valid, completeFirstAssessmentIfMissing: "false" }, NOW);
    assert.ok("body" in off && off.body.completeFirstAssessmentIfMissing === false);
    const on = parseInjectRuns({ ...valid, completeFirstAssessmentIfMissing: "true" }, NOW);
    assert.ok("body" in on && on.body.completeFirstAssessmentIfMissing);
  });

  it("AI 피드백 선택을 그대로 보낸다", () => {
    const result = parseInjectRuns({ ...valid, aiFeedback: "true" }, NOW);
    assert.ok("body" in result && result.body.aiFeedback);
  });

  it("범위 밖 값은 이유를 돌려준다", () => {
    assert.ok("error" in parseInjectRuns({ ...valid, distanceKm: "50" }, NOW));
    assert.ok("error" in parseInjectRuns({ ...valid, durationMinutes: "1.5" }, NOW));
    assert.ok("error" in parseInjectRuns({ ...valid, count: "21" }, NOW));
    assert.ok("error" in parseInjectRuns({ ...valid, intervalDays: "0" }, NOW));
    assert.ok("error" in parseInjectRuns({ ...valid, latestStartedAt: "" }, NOW));
  });

  it("페이스가 1km 2분 30초보다 빠르면 막는다", () => {
    const result = parseInjectRuns({ ...valid, distanceKm: "10", durationMinutes: "20" }, NOW);
    assert.ok("error" in result && result.error.includes("페이스"));
  });

  it("지금 뒤에 끝나는 기록은 막는다", () => {
    const result = parseInjectRuns({ ...valid, latestStartedAt: "2026-11-16T11:45" }, NOW);
    assert.ok("error" in result);
  });
});

describe("defaultStartLocal·formatPace", () => {
  it("기본 시작 시각은 3시간 전 한국 시간이다", () => {
    assert.equal(defaultStartLocal(NOW), "2026-11-16T09:00");
  });

  it("페이스를 분·초로 보인다", () => {
    assert.equal(formatPace(5, 30), "6분 0초");
    assert.equal(formatPace(5, 27.5), "5분 30초");
    assert.equal(formatPace(0, 30), null);
  });
});

describe("injectRunsMessage", () => {
  it("이미 스테이지가 있으면 넣은 개수만 알린다", () => {
    const message = injectRunsMessage({
      runIds: ["a", "b"],
      milestoneKeys: ["EIFFEL_TOWER"],
      firstAssessment: null,
    });
    assert.equal(
      message,
      "러닝 기록 2개를 넣었어요. 거리 이정표 1개도 만들었어요. 앱에서 기록 탭을 새로고침하거나 다시 열면 보여요.",
    );
  });

  it("첫 측정을 마쳤으면 여정과 다시 로그인 안내를 함께 알린다", () => {
    const message = injectRunsMessage({
      runIds: ["a"],
      milestoneKeys: [],
      firstAssessment: {
        runId: "r",
        measuredAt: "2026-11-15T22:00:00Z",
        axis: "DURATION",
        journeyKind: "EXTEND",
        firstStageGoal: { durationMs: 2_100_000, distanceMeters: 4150 },
        journeyGoal: { durationMs: 2_100_000, distanceMeters: 7000 },
        maxStageNumber: 17,
      },
    });
    assert.equal(
      message,
      "실력 측정을 마치고 늘리기 여정(1단계 35분 동안 4.15km, 여정 목표 35분 동안 7km, 17단계)을 만든 뒤 " +
        "러닝 기록 1개를 넣었어요. 앱에서 로그아웃한 뒤 다시 로그인하면 스테이지 홈과 기록이 보여요.",
    );
  });
});
