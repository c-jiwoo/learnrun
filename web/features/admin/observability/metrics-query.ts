// 어드민 지표 화면의 기간·조회문·결과 변환(016 research R13, contracts/observability.md).
// 조회문은 Grafana 대시보드(infra/observability/grafana/dashboards/*.json)와 같은 식이고 운영자 입력은 기간뿐이다.
// 외부 패키지를 import하지 않는 순수 함수만 둔다(node:test로 바로 돈다).

export const METRIC_RANGES = ["1h", "6h", "24h", "7d"] as const;
export type MetricRange = (typeof METRIC_RANGES)[number];

const RANGE_SECONDS: Record<MetricRange, number> = {
  "1h": 3600,
  "6h": 6 * 3600,
  "24h": 24 * 3600,
  "7d": 7 * 24 * 3600,
};
/** Prometheus scrape 간격과 같다. */
const MIN_STEP_SECONDS = 30;
const TARGET_POINTS = 120;

export function parseMetricRange(params: Record<string, string | string[] | undefined>) {
  const raw = params.range;
  const value = Array.isArray(raw) ? raw[0] : raw;
  return METRIC_RANGES.find((range) => range === value) ?? "24h";
}

export type MetricWindow = { startS: number; endS: number; stepS: number };

/** 기간을 약 120칸으로 나눈 step(30초 단위로 올림)과, step 단위로 내린 끝 시각. */
export function metricWindow(range: MetricRange, nowMs: number): MetricWindow {
  const seconds = RANGE_SECONDS[range];
  const stepS = Math.max(
    MIN_STEP_SECONDS,
    Math.ceil(seconds / TARGET_POINTS / MIN_STEP_SECONDS) * MIN_STEP_SECONDS,
  );
  const endS = Math.floor(nowMs / 1000 / stepS) * stepS;
  return { startS: endS - seconds, endS, stepS };
}

export type MetricUnit = "perMinute" | "ratio" | "seconds" | "count" | "bytes";

export type MetricPanel = {
  key: string;
  group: "api" | "host" | "db";
  title: string;
  unit: MetricUnit;
  series: { label: string; expr: string }[];
};

const API = 'job="learnrun-server", uri!~"/actuator.*"';
const quantile = (q: number) =>
  `histogram_quantile(${q}, sum by (le) (rate(http_server_requests_seconds_bucket{${API}}[5m])))`;

/** Grafana 대시보드 API·Host·PostgreSQL의 핵심 패널. */
export const METRIC_PANELS: MetricPanel[] = [
  {
    key: "requests",
    group: "api",
    title: "요청/분",
    unit: "perMinute",
    series: [
      { label: "요청", expr: `sum(rate(http_server_requests_seconds_count{${API}}[5m])) * 60` },
    ],
  },
  {
    key: "errors",
    group: "api",
    title: "5xx 비율",
    unit: "ratio",
    series: [
      {
        label: "5xx",
        expr: `sum(rate(http_server_requests_seconds_count{${API}, status=~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count{${API}}[5m]))`,
      },
    ],
  },
  {
    key: "latency",
    group: "api",
    title: "응답 시간",
    unit: "seconds",
    series: [
      { label: "p50", expr: quantile(0.5) },
      { label: "p95", expr: quantile(0.95) },
    ],
  },
  {
    key: "cpu",
    group: "host",
    title: "CPU 사용률",
    unit: "ratio",
    series: [{ label: "CPU", expr: '1 - avg(rate(node_cpu_seconds_total{mode="idle"}[5m]))' }],
  },
  {
    key: "memory",
    group: "host",
    title: "메모리 사용률",
    unit: "ratio",
    series: [
      {
        label: "메모리",
        expr: "1 - node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes",
      },
    ],
  },
  {
    key: "disk",
    group: "host",
    title: "디스크 사용률(/)",
    unit: "ratio",
    series: [
      {
        label: "디스크",
        expr: '1 - node_filesystem_avail_bytes{mountpoint="/"} / node_filesystem_size_bytes{mountpoint="/"}',
      },
    ],
  },
  {
    key: "connections",
    group: "db",
    title: "DB 연결 수",
    unit: "count",
    series: [{ label: "연결", expr: 'sum(pg_stat_activity_count{datname="learnrun"})' }],
  },
  {
    key: "dbSize",
    group: "db",
    title: "DB 크기",
    unit: "bytes",
    series: [{ label: "크기", expr: 'pg_database_size_bytes{datname="learnrun"}' }],
  },
];

export type Point = { t: number; v: number | null };
export type Series = { label: string; points: Point[]; last: number | undefined };

type MatrixItem = { metric?: Record<string, string>; values?: unknown };

function matrixItems(body: unknown): MatrixItem[] {
  const value = body as { status?: string; data?: { result?: unknown } } | null;
  if (value?.status !== "success" || !Array.isArray(value.data?.result)) {
    throw new Error("unexpected query response");
  }
  return value.data.result as MatrixItem[];
}

function toSeries(label: string, values: unknown): Series {
  const points: Point[] = [];
  if (Array.isArray(values)) {
    for (const pair of values) {
      if (!Array.isArray(pair) || typeof pair[0] !== "number") continue;
      const number = Number(pair[1]);
      points.push({ t: pair[0] * 1000, v: Number.isFinite(number) ? number : null });
    }
  }
  const last = [...points].reverse().find((point) => point.v !== null)?.v ?? undefined;
  return { label, points, last };
}

/** Prometheus·Loki matrix 응답을 계열로. 결과가 여럿이면 같은 이름을 붙인다. */
export function matrixToSeries(body: unknown, label: string): Series[] {
  return matrixItems(body).map((item) => toSeries(label, item.values));
}

const LEVEL_ORDER = ["ERROR", "WARN", "INFO", "DEBUG", "TRACE"];
const OTHER_LEVEL = "기타";

/** 수준별 로그 수(Grafana Logs 대시보드). step 칸마다 센다. */
export function levelCountQuery(stepS: number): string {
  return `sum by (level) (count_over_time({service="server"}[${stepS}s]))`;
}

export function levelSeries(body: unknown): Series[] {
  const series = matrixItems(body).map((item) =>
    toSeries(item.metric?.level || OTHER_LEVEL, item.values),
  );
  const rank = (label: string) => {
    const index = LEVEL_ORDER.indexOf(label);
    return index === -1 ? LEVEL_ORDER.length : index;
  };
  return series.sort((a, b) => rank(a.label) - rank(b.label));
}

/** infra/observability/prometheus/rules/alerts.yml의 규칙(Grafana rules.yaml과 같은 조건). */
export const ALERT_RULES = [
  { name: "LearnrunServerDown", title: "API 서버 응답 없음" },
  { name: "Learnrun5xxRatio", title: "5xx 비율 5% 초과" },
  { name: "LearnrunDisk85", title: "디스크 85% 이상" },
] as const;

export type AlertState = {
  name: string;
  title: string;
  state: "ok" | "pending" | "firing" | "missing";
  /** 대기·발생이면 가장 이른 activeAt. */
  activeAt?: string;
};

type Rule = { name?: string; state?: string; alerts?: { activeAt?: string }[] };

export function alertStates(body: unknown): AlertState[] {
  const value = body as { status?: string; data?: { groups?: unknown } } | null;
  if (value?.status !== "success" || !Array.isArray(value.data?.groups)) {
    throw new Error("unexpected rules response");
  }
  const rules = new Map<string, Rule>();
  for (const group of value.data.groups as { rules?: Rule[] }[]) {
    for (const rule of group.rules ?? []) if (rule.name) rules.set(rule.name, rule);
  }
  return ALERT_RULES.map(({ name, title }) => {
    const rule = rules.get(name);
    if (!rule) return { name, title, state: "missing" };
    const state = rule.state === "firing" ? "firing" : rule.state === "pending" ? "pending" : "ok";
    const activeAt = (rule.alerts ?? [])
      .map((alert) => alert.activeAt)
      .filter((at): at is string => typeof at === "string")
      .sort()[0];
    return state === "ok" ? { name, title, state } : { name, title, state, activeAt };
  });
}

export function formatMetricValue(value: number | undefined, unit: MetricUnit): string {
  if (value === undefined) return "-";
  switch (unit) {
    case "ratio":
      return `${(value * 100).toFixed(1)}%`;
    case "seconds":
      return value < 1 ? `${Math.round(value * 1000)}ms` : `${value.toFixed(2)}s`;
    case "perMinute":
      return `${value.toFixed(1)}/분`;
    case "bytes": {
      const gb = value / 1024 ** 3;
      return gb >= 1 ? `${gb.toFixed(1)}GB` : `${(value / 1024 ** 2).toFixed(1)}MB`;
    }
    case "count":
      return Math.round(value).toLocaleString("ko-KR");
  }
}
