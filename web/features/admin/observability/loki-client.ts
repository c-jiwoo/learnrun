import "server-only";
import { parseLokiStreams, type LogEntry } from "./logs-query";
import { levelCountQuery, levelSeries, type MetricWindow, type Series } from "./metrics-query";
import { observabilityGet } from "./observability-fetch";

const LOKI_URL = process.env.LOKI_URL || "http://loki:3100";

/** 최신순 로그 줄. 인자는 planLogQuery가 검사하고 만든 값만 받는다. */
export async function queryLogs(plan: {
  query: string;
  startNs: string;
  endNs: string;
  limit: number;
}): Promise<LogEntry[]> {
  const body = await observabilityGet("loki", LOKI_URL, "/loki/api/v1/query_range", {
    query: plan.query,
    start: plan.startNs,
    end: plan.endNs,
    limit: String(plan.limit),
    direction: "backward",
  });
  return parseLokiStreams(body);
}

/** 수준별 로그 수(지표 화면). */
export async function queryLevelCounts(window: MetricWindow): Promise<Series[]> {
  const body = await observabilityGet("loki", LOKI_URL, "/loki/api/v1/query_range", {
    query: levelCountQuery(window.stepS),
    start: String(window.startS),
    end: String(window.endS),
    step: `${window.stepS}s`,
  });
  return levelSeries(body);
}
