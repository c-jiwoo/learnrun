import { Suspense, type ReactNode } from "react";
import {
  Badge,
  Button,
  CATEGORICAL_TONES,
  Card,
  ErrorState,
  LineChart,
  LoadingState,
  PageHeader,
  SelectField,
  type BadgeTone,
  type ChartSeries,
  type ChartTone,
} from "@/components/ui";
import { formatChartTime, formatDateTime } from "../format";
import {
  ObservabilityError,
  queryAlertStates,
  queryLevelCounts,
  queryPanel,
  requireOperator,
} from "../observability";
import {
  METRIC_PANELS,
  formatMetricValue,
  metricWindow,
  parseMetricRange,
  type AlertState,
  type MetricPanel,
  type MetricRange,
  type MetricWindow,
  type Series,
} from "../observability/metrics-query";

type SearchParams = Record<string, string | string[] | undefined>;

const RANGE_OPTIONS: { value: MetricRange; label: string }[] = [
  { value: "1h", label: "최근 1시간" },
  { value: "6h", label: "최근 6시간" },
  { value: "24h", label: "최근 24시간" },
  { value: "7d", label: "최근 7일" },
];

const GROUPS: { key: MetricPanel["group"]; title: string; columns: string }[] = [
  { key: "api", title: "API", columns: "grid-cols-3" },
  { key: "host", title: "서버", columns: "grid-cols-3" },
  { key: "db", title: "PostgreSQL", columns: "grid-cols-2" },
];

const ALERT_BADGES: Record<AlertState["state"], { label: string; tone: BadgeTone }> = {
  ok: { label: "정상", tone: "success" },
  pending: { label: "대기", tone: "warning" },
  firing: { label: "발생", tone: "danger" },
  missing: { label: "규칙 없음", tone: "neutral" },
};

const LEVEL_TONES: Record<string, ChartTone> = { ERROR: "error", WARN: "warn", INFO: "info" };

/** 사용률(CPU·메모리·디스크)은 0~100%로 고정해 기간을 바꿔도 높이를 비교할 수 있게 한다. */
const FULL_SCALE = new Set(["cpu", "memory", "disk"]);

type Settled<T> = { ok: true; value: T } | { ok: false; error: unknown };

async function settle<T>(promise: Promise<T>): Promise<Settled<T>> {
  try {
    return { ok: true, value: await promise };
  } catch (error) {
    // 패널 하나의 실패(연결·응답 모양)가 화면 전체를 막지 않게 그 패널만 실패로 둔다.
    return { ok: false, error };
  }
}

const unavailable = (result: Settled<unknown>) =>
  !result.ok && result.error instanceof ObservabilityError && result.error.kind === "unavailable";

function stepLabel(stepS: number) {
  return stepS >= 60 ? `${Math.round(stepS / 60)}분` : `${stepS}초`;
}

function Failed() {
  return (
    <p className="flex h-admin-chart items-center justify-center text-body-small text-caution-text">
      불러오지 못했어요
    </p>
  );
}

function PanelCard({
  title,
  value,
  description,
  children,
}: {
  title: string;
  value?: string;
  description?: string;
  children: ReactNode;
}) {
  return (
    <Card className="flex flex-col gap-md">
      <div className="flex items-start justify-between gap-md">
        <div className="flex flex-col gap-xxs">
          <h3 className="text-label text-text-secondary">{title}</h3>
          {description ? <p className="text-caption text-text-disabled">{description}</p> : null}
        </div>
        {value ? (
          <p className="font-number text-title text-text-primary tabular-nums">{value}</p>
        ) : null}
      </div>
      {children}
    </Card>
  );
}

function MetricPanelCard({ panel, result }: { panel: MetricPanel; result: Settled<Series[]> }) {
  if (!result.ok) {
    return (
      <PanelCard title={panel.title}>
        <Failed />
      </PanelCard>
    );
  }
  const series: ChartSeries[] = result.value.map((item, index) => ({
    ...item,
    tone: CATEGORICAL_TONES[index] ?? "muted",
  }));
  const format = (value: number) => formatMetricValue(value, panel.unit);
  // 계열이 하나면 제목 옆에 지금 값을 크게, 여럿이면 범례에 계열별 지금 값을 둔다.
  const value =
    series.length === 1 && series[0].last !== undefined ? format(series[0].last) : undefined;
  return (
    <PanelCard title={panel.title} value={value}>
      <LineChart
        title={panel.title}
        series={series}
        formatValue={format}
        formatTime={formatChartTime}
        yMax={FULL_SCALE.has(panel.key) ? 1 : undefined}
      />
    </PanelCard>
  );
}

function AlertCards({ result }: { result: Settled<AlertState[]> }) {
  if (!result.ok) {
    return <ErrorState message="알림 상태를 불러오지 못했어요." />;
  }
  return (
    <div className="grid grid-cols-3 gap-xl">
      {result.value.map((alert) => {
        const badge = ALERT_BADGES[alert.state];
        return (
          <Card key={alert.name} className="flex flex-col gap-xs">
            <div className="flex items-center justify-between gap-md">
              <p className="text-label text-text-primary">{alert.title}</p>
              <Badge tone={badge.tone}>{badge.label}</Badge>
            </div>
            <p className="font-number text-caption text-text-secondary">
              {alert.activeAt ? `${formatDateTime(alert.activeAt)}부터` : "-"}
            </p>
          </Card>
        );
      })}
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-md" aria-label={title}>
      <h2 className="text-title text-text-primary">{title}</h2>
      {children}
    </section>
  );
}

async function Overview({ timeWindow }: { timeWindow: MetricWindow }) {
  await requireOperator();
  const [alerts, levels, ...panels] = await Promise.all([
    settle(queryAlertStates()),
    settle(queryLevelCounts(timeWindow)),
    ...METRIC_PANELS.map((panel) => settle(queryPanel(panel, timeWindow))),
  ]);
  const prometheusDown = [alerts, ...panels].every(unavailable);
  const levelSeries: ChartSeries[] = levels.ok
    ? levels.value.map((item) => ({ ...item, tone: LEVEL_TONES[item.label] ?? "muted" }))
    : [];
  return (
    <>
      {prometheusDown ? (
        <ErrorState message="지표 서버에 연결할 수 없어요. 잠시 뒤 다시 시도해 주세요." />
      ) : null}
      <Section title="알림">
        <AlertCards result={alerts} />
      </Section>
      {GROUPS.map((group) => (
        <Section key={group.key} title={group.title}>
          <div className={`grid ${group.columns} gap-xl`}>
            {METRIC_PANELS.map((panel, index) =>
              panel.group === group.key ? (
                <MetricPanelCard key={panel.key} panel={panel} result={panels[index]} />
              ) : null,
            )}
          </div>
        </Section>
      ))}
      <Section title="로그">
        <PanelCard
          title="수준별 로그 수"
          description={`${stepLabel(timeWindow.stepS)}마다 센 줄 수예요.`}
        >
          {levels.ok ? (
            <LineChart
              title="수준별 로그 수"
              series={levelSeries}
              formatValue={(value) => formatMetricValue(value, "count")}
              formatTime={formatChartTime}
            />
          ) : unavailable(levels) ? (
            <p className="flex h-admin-chart items-center justify-center text-body-small text-caution-text">
              로그 서버에 연결할 수 없어요
            </p>
          ) : (
            <Failed />
          )}
        </PanelCard>
      </Section>
    </>
  );
}

function RangeForm({ range }: { range: MetricRange }) {
  return (
    <form action="/admin/metrics" className="flex items-end gap-md">
      <SelectField label="기간" name="range" defaultValue={range} options={RANGE_OPTIONS} />
      <Button type="submit" variant="secondary">
        보기
      </Button>
    </form>
  );
}

/** 요청 시각 기준 조회 구간. */
function windowFor(range: MetricRange) {
  return metricWindow(range, Date.now());
}

async function Content({ searchParams }: { searchParams: Promise<SearchParams> }) {
  const range = parseMetricRange(await searchParams);
  const timeWindow = windowFor(range);
  return (
    <>
      <RangeForm range={range} />
      <Suspense key={range} fallback={<LoadingState />}>
        <Overview timeWindow={timeWindow} />
      </Suspense>
    </>
  );
}

/**
 * 서버·DB 지표와 알림 상태(spec US2, FR-012·FR-030~032). Grafana 대시보드의 핵심 패널을 어드민 웹 서버가 Prometheus·Loki에서
 * 읽어 그린다. 패널 하나가 실패해도 나머지는 보인다.
 */
export function MetricsPage({ searchParams }: { searchParams: Promise<SearchParams> }) {
  return (
    <>
      <PageHeader
        title="지표"
        description="API·서버·DB 지표와 알림 상태예요. 시각은 한국 시간이고 15일 동안 보관해요."
      />
      <Suspense fallback={<LoadingState />}>
        <Content searchParams={searchParams} />
      </Suspense>
    </>
  );
}
