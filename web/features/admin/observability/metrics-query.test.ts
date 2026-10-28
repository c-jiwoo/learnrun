import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  ALERT_RULES,
  METRIC_PANELS,
  alertStates,
  formatMetricValue,
  levelCountQuery,
  levelSeries,
  matrixToSeries,
  metricWindow,
  parseMetricRange,
} from "./metrics-query.ts";

const NOW = Date.UTC(2026, 9, 28, 3, 0, 0);

describe("parseMetricRange·metricWindow", () => {
  it("기본 24시간, 허용 목록 밖은 기본값", () => {
    assert.equal(parseMetricRange({}), "24h");
    assert.equal(parseMetricRange({ range: "30d" }), "24h");
    assert.equal(parseMetricRange({ range: ["7d"] }), "7d");
  });

  it("step은 약 120칸, 30초 단위로 올리고 최소 30초", () => {
    assert.deepEqual(metricWindow("1h", NOW), {
      startS: NOW / 1000 - 3600,
      endS: NOW / 1000,
      stepS: 30,
    });
    assert.equal(metricWindow("6h", NOW).stepS, 180);
    assert.equal(metricWindow("24h", NOW).stepS, 720);
    assert.equal(metricWindow("7d", NOW).stepS, 5040);
  });

  it("끝 시각은 step 단위로 내려 같은 기간 조회가 캐시와 차트에서 흔들리지 않는다", () => {
    const window = metricWindow("1h", NOW + 12_345);
    assert.equal(window.endS % window.stepS, 0);
  });
});

describe("METRIC_PANELS", () => {
  it("Grafana 대시보드와 같은 식을 쓴다", () => {
    const exprs = METRIC_PANELS.flatMap((panel) => panel.series.map((series) => series.expr));
    assert.ok(
      exprs.includes(
        'sum(rate(http_server_requests_seconds_count{job="learnrun-server", uri!~"/actuator.*"}[5m])) * 60',
      ),
    );
    assert.ok(exprs.includes('pg_database_size_bytes{datname="learnrun"}'));
    assert.ok(exprs.includes('1 - avg(rate(node_cpu_seconds_total{mode="idle"}[5m]))'));
  });

  it("패널 key는 겹치지 않는다", () => {
    const keys = METRIC_PANELS.map((panel) => panel.key);
    assert.equal(new Set(keys).size, keys.length);
  });
});

describe("matrixToSeries", () => {
  const body = {
    status: "success",
    data: {
      resultType: "matrix",
      result: [
        {
          metric: {},
          values: [
            [1000, "1.5"],
            [1030, "NaN"],
            [1060, "+Inf"],
            [1090, "2"],
          ],
        },
      ],
    },
  };

  it("값을 숫자로, NaN·Inf는 빈 점으로, 마지막 값", () => {
    const [series] = matrixToSeries(body, "요청");
    assert.equal(series.label, "요청");
    assert.deepEqual(series.points, [
      { t: 1_000_000, v: 1.5 },
      { t: 1_030_000, v: null },
      { t: 1_060_000, v: null },
      { t: 1_090_000, v: 2 },
    ]);
    assert.equal(series.last, 2);
  });

  it("결과가 없으면 빈 목록, 모양이 다르면 오류", () => {
    assert.deepEqual(matrixToSeries({ status: "success", data: { result: [] } }, "x"), []);
    assert.throws(() => matrixToSeries({ status: "error" }, "x"));
  });
});

describe("levelSeries", () => {
  it("level 라벨로 나누고 ERROR·WARN·INFO 순서로", () => {
    const body = {
      status: "success",
      data: {
        resultType: "matrix",
        result: [
          { metric: { level: "INFO" }, values: [[1000, "10"]] },
          { metric: { level: "ERROR" }, values: [[1000, "1"]] },
          { metric: {}, values: [[1000, "3"]] },
        ],
      },
    };
    assert.deepEqual(
      levelSeries(body).map((series) => [series.label, series.last]),
      [
        ["ERROR", 1],
        ["INFO", 10],
        ["기타", 3],
      ],
    );
  });

  it("조회문은 server 수준별 건수", () => {
    assert.equal(
      levelCountQuery(720),
      'sum by (level) (count_over_time({service="server"}[720s]))',
    );
  });
});

describe("alertStates", () => {
  const rule = (name: string, state: string, alerts: { activeAt: string }[] = []) => ({
    name,
    type: "alerting",
    state,
    alerts,
  });

  it("세 규칙을 정해진 순서로, 상태를 화면 값으로", () => {
    const body = {
      status: "success",
      data: {
        groups: [
          {
            name: "learnrun",
            rules: [
              rule("LearnrunDisk85", "inactive"),
              rule("LearnrunServerDown", "firing", [
                { activeAt: "2026-10-28T02:50:00Z" },
                { activeAt: "2026-10-28T02:40:00Z" },
              ]),
            ],
          },
          { name: "other", rules: [rule("Learnrun5xxRatio", "pending")] },
        ],
      },
    };
    const states = alertStates(body);
    assert.deepEqual(
      states.map((state) => state.name),
      ALERT_RULES.map((rule) => rule.name),
    );
    assert.deepEqual(
      states.map((state) => state.state),
      ["firing", "pending", "ok"],
    );
    assert.equal(states[0].activeAt, "2026-10-28T02:40:00Z");
  });

  it("없는 규칙은 missing", () => {
    const states = alertStates({ status: "success", data: { groups: [] } });
    assert.ok(states.every((state) => state.state === "missing"));
  });

  it("status가 success가 아니면 오류", () => {
    assert.throws(() => alertStates({ status: "error", error: "x" }));
  });
});

describe("formatMetricValue", () => {
  it("단위별 표기", () => {
    assert.equal(formatMetricValue(0.0523, "ratio"), "5.2%");
    assert.equal(formatMetricValue(0.1234, "seconds"), "123ms");
    assert.equal(formatMetricValue(1.5, "seconds"), "1.50s");
    assert.equal(formatMetricValue(12.345, "perMinute"), "12.3/분");
    assert.equal(formatMetricValue(1536 * 1024 * 1024, "bytes"), "1.5GB");
    assert.equal(formatMetricValue(12 * 1024 * 1024, "bytes"), "12.0MB");
    assert.equal(formatMetricValue(7, "count"), "7");
    assert.equal(formatMetricValue(undefined, "count"), "-");
  });
});
