import { cn } from "@/lib/cn";

/** 범주형은 series1→3 순서로 고정하고, 로그 수준은 상태 색을 쓴다(DESIGN.md "웹 어드민" 선 차트). */
export type ChartTone = "series1" | "series2" | "series3" | "error" | "warn" | "info" | "muted";

const strokes: Record<ChartTone, string> = {
  series1: "stroke-primary-start",
  series2: "stroke-warning-text",
  series3: "stroke-success",
  error: "stroke-danger-end",
  warn: "stroke-warning",
  info: "stroke-primary-start",
  muted: "stroke-text-disabled",
};

const swatches: Record<ChartTone, string> = {
  series1: "bg-primary-start",
  series2: "bg-warning-text",
  series3: "bg-success",
  error: "bg-danger-end",
  warn: "bg-warning",
  info: "bg-primary-start",
  muted: "bg-text-disabled",
};

export const CATEGORICAL_TONES: ChartTone[] = ["series1", "series2", "series3"];

export type ChartPoint = { t: number; v: number | null };
export type ChartSeries = {
  label: string;
  tone: ChartTone;
  points: ChartPoint[];
  /** 범례에 보이는 지금 값. */
  last?: number;
};

type LineChartProps = {
  /** 스크린 리더용 이름. 화면 제목은 호출하는 쪽이 둔다. */
  title: string;
  series: ChartSeries[];
  formatValue: (value: number) => string;
  formatTime: (epochMs: number) => string;
  /** y축 위 끝. 없으면 값 최대의 1.1배(0이면 1). */
  yMax?: number;
  empty?: string;
};

// SVG 좌표계. 화면 크기는 CSS(y축 숫자 옆 남는 폭, h-admin-chart)가 정하고 선 두께는 non-scaling-stroke로 2px를 지킨다.
const WIDTH = 1000;
const HEIGHT = 100;

function linePath(points: ChartPoint[], x: (t: number) => number, y: (v: number) => number) {
  let path = "";
  let drawing = false;
  for (const point of points) {
    if (point.v === null) {
      drawing = false;
      continue;
    }
    path += `${drawing ? "L" : "M"}${x(point.t).toFixed(1)} ${y(point.v).toFixed(1)}`;
    drawing = true;
  }
  return path;
}

/**
 * 어드민 지표용 선 차트. Server Component라 클라이언트 JS가 없다. 시각마다 세로 띠에 `<title>` 툴팁을 달아 hover하면 그
 * 시각의 모든 계열 값이 보인다. 계열이 둘 이상이면 범례를 둔다.
 */
export function LineChart({
  title,
  series,
  formatValue,
  formatTime,
  yMax,
  empty = "이 기간에는 값이 없어요",
}: LineChartProps) {
  const times = [...new Set(series.flatMap((item) => item.points.map((point) => point.t)))].sort(
    (a, b) => a - b,
  );
  const values = series.flatMap((item) =>
    item.points.flatMap((point) => (point.v === null ? [] : [point.v])),
  );
  if (times.length === 0 || values.length === 0) {
    return (
      <p className="flex h-admin-chart items-center justify-center text-body-small text-text-disabled">
        {empty}
      </p>
    );
  }

  const top = yMax ?? (Math.max(...values) * 1.1 || 1);
  const first = times[0];
  const span = times[times.length - 1] - first || 1;
  const x = (t: number) => ((t - first) / span) * WIDTH;
  const y = (v: number) => HEIGHT - (Math.min(Math.max(v, 0), top) / top) * HEIGHT;
  const byTime = series.map((item) => new Map(item.points.map((point) => [point.t, point.v])));
  const band = WIDTH / times.length;

  return (
    <figure className="flex flex-col gap-sm">
      <div className="flex gap-sm">
        <div className="flex shrink-0 flex-col justify-between text-right font-number text-caption text-text-secondary tabular-nums">
          <span>{formatValue(top)}</span>
          <span>{formatValue(0)}</span>
        </div>
        <svg
          viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
          preserveAspectRatio="none"
          role="img"
          aria-label={title}
          className="h-admin-chart min-w-0 flex-1 overflow-visible"
        >
          <line
            x1={0}
            x2={WIDTH}
            y1={0}
            y2={0}
            className="stroke-card-lip"
            vectorEffect="non-scaling-stroke"
          />
          <line
            x1={0}
            x2={WIDTH}
            y1={HEIGHT}
            y2={HEIGHT}
            className="stroke-card-lip"
            vectorEffect="non-scaling-stroke"
          />
          {series.map((item) => (
            <path
              key={item.label}
              d={linePath(item.points, x, y)}
              fill="none"
              className={cn("stroke-2", strokes[item.tone])}
              strokeLinejoin="round"
              strokeLinecap="round"
              vectorEffect="non-scaling-stroke"
            />
          ))}
          {times.map((t) => {
            const start = Math.max(x(t) - band / 2, 0);
            return (
              <rect
                key={t}
                x={start}
                y={0}
                width={Math.min(band, WIDTH - start)}
                height={HEIGHT}
                className="fill-transparent hover:fill-surface-sunken/60"
              >
                <title>
                  {[
                    formatTime(t),
                    ...series.map((item, seriesIndex) => {
                      const value = byTime[seriesIndex].get(t);
                      return `${item.label} ${value === undefined || value === null ? "-" : formatValue(value)}`;
                    }),
                  ].join("\n")}
                </title>
              </rect>
            );
          })}
        </svg>
      </div>
      <figcaption className="flex items-center justify-between gap-md text-caption text-text-secondary">
        <span className="font-number tabular-nums">{formatTime(first)}</span>
        {series.length > 1 ? (
          <ul className="flex flex-wrap items-center gap-md">
            {series.map((item) => (
              <li key={item.label} className="flex items-center gap-xxs">
                <span aria-hidden className={cn("size-sm rounded-badge", swatches[item.tone])} />
                <span className="text-text-strong">{item.label}</span>
                {item.last === undefined ? null : (
                  <span className="font-number tabular-nums">{formatValue(item.last)}</span>
                )}
              </li>
            ))}
          </ul>
        ) : null}
        <span className="font-number tabular-nums">{formatTime(times[times.length - 1])}</span>
      </figcaption>
    </figure>
  );
}
