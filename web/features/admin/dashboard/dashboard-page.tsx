import { Suspense } from "react";
import { Card, LoadingState, PageHeader } from "@/components/ui";
import { cn } from "@/lib/cn";
import { adminFetch } from "../api/admin-fetch";

// contracts/openapi.yaml Dashboard.
type Metric = {
  key: string;
  label: string;
  unit: "count" | "percent";
  from: string;
  to: string;
  value: number | null;
  status: "OK" | "ERROR";
  computedAt: string;
};

const ENGAGEMENT_KEYS = new Set([
  "sc003.onTimePct",
  "sc003.violations",
  "sc004.liftPct",
  "sc005.continuedPct",
]);

function formatValue(metric: Metric) {
  if (metric.value === null) return "-";
  return metric.unit === "percent"
    ? `${metric.value.toFixed(1)}%`
    : metric.value.toLocaleString("ko-KR");
}

function period(metric: Metric) {
  return metric.from === metric.to ? metric.to : `${metric.from} ~ ${metric.to}`;
}

function MetricCard({ metric }: { metric: Metric }) {
  const failed = metric.status === "ERROR";
  return (
    <Card className="flex flex-col gap-xs">
      <p className="text-label text-text-secondary">{metric.label}</p>
      <p
        className={cn(
          "font-number text-number-large",
          failed ? "text-caution-text" : "text-text-primary",
        )}
      >
        {failed ? "불러오지 못했어요" : formatValue(metric)}
      </p>
      <p className="font-number text-caption text-text-disabled">{period(metric)}</p>
    </Card>
  );
}

async function Metrics() {
  const { metrics } = await adminFetch<{ metrics: Metric[] }>("/dashboard");
  const service = metrics.filter((metric) => !ENGAGEMENT_KEYS.has(metric.key));
  const engagement = metrics.filter((metric) => ENGAGEMENT_KEYS.has(metric.key));
  return (
    <>
      <section className="grid grid-cols-3 gap-xl" aria-label="서비스 현황">
        {service.map((metric) => (
          <MetricCard key={metric.key} metric={metric} />
        ))}
      </section>
      <section className="flex flex-col gap-md" aria-label="012 지표">
        <h2 className="text-title text-text-primary">알림·연속 기록 지표(012, 최근 4주)</h2>
        <div className="grid grid-cols-4 gap-xl">
          {engagement.map((metric) => (
            <MetricCard key={metric.key} metric={metric} />
          ))}
        </div>
      </section>
    </>
  );
}

/** 첫 화면 현황(spec US3). 날짜는 한국 시간이다. 지표 하나가 실패하면 그 칸만 안내한다(FR-019). */
export function DashboardPage() {
  return (
    <>
      <PageHeader title="현황" description="날짜는 모두 한국 시간이에요." />
      <Suspense fallback={<LoadingState />}>
        <Metrics />
      </Suspense>
    </>
  );
}
