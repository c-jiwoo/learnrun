import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { defaultStartLocal, formatPace, parseInjectRuns } from "./inject-runs.ts";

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
    });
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
