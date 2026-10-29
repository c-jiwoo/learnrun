import "server-only";
import {
  alertStates,
  matrixToSeries,
  type AlertState,
  type MetricPanel,
  type MetricWindow,
  type Series,
} from "./metrics-query";
import { observabilityGet } from "./observability-fetch";

const PROMETHEUS_URL = process.env.PROMETHEUS_URL || "http://prometheus:9090";

/** 패널 하나의 계열들. 식마다 따로 조회한다. */
export async function queryPanel(panel: MetricPanel, window: MetricWindow): Promise<Series[]> {
  const results = await Promise.all(
    panel.series.map(async ({ label, expr }) => {
      const body = await observabilityGet("prometheus", PROMETHEUS_URL, "/api/v1/query_range", {
        query: expr,
        start: String(window.startS),
        end: String(window.endS),
        step: String(window.stepS),
      });
      return matrixToSeries(body, label);
    }),
  );
  return results.flat();
}

/** 알림 규칙 세 개의 지금 상태(infra/observability/prometheus/rules/alerts.yml). */
export async function queryAlertStates(): Promise<AlertState[]> {
  const body = await observabilityGet("prometheus", PROMETHEUS_URL, "/api/v1/rules", {
    type: "alert",
  });
  return alertStates(body);
}
