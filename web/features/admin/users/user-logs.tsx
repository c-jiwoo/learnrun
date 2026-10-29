import {
  Badge,
  DataTable,
  EmptyState,
  ErrorState,
  type BadgeTone,
  type Column,
} from "@/components/ui";
import { formatLogTime } from "../format";
import { ObservabilityError, queryLogs } from "../observability";
import { parseLogFilters, planLogQuery, type LogEntry } from "../observability/logs-query";

/** 유저 상세에 바로 보이는 줄 수. 더 보려면 로그 화면으로 간다. */
export const USER_LOG_LIMIT = 50;

const LEVEL_TONES: Record<string, BadgeTone> = { ERROR: "danger", WARN: "warning" };

const columns: Column<LogEntry>[] = [
  {
    key: "time",
    header: "시각",
    render: (row) => (
      <span className="font-number whitespace-nowrap tabular-nums">{formatLogTime(row.time)}</span>
    ),
  },
  {
    key: "level",
    header: "수준",
    render: (row) =>
      row.level ? <Badge tone={LEVEL_TONES[row.level] ?? "neutral"}>{row.level}</Badge> : "-",
  },
  {
    key: "message",
    header: "메시지",
    render: (row) => (
      <span className="line-clamp-2 break-all text-text-primary" title={row.message}>
        {row.message}
      </span>
    ),
  },
];

/** 요청 시각 기준 최근 24시간 조회 인자. */
function recentPlan(userHash: string) {
  return planLogQuery(parseLogFilters({ range: "24h", userHash }), Date.now());
}

/**
 * 이 유저의 최근 24시간 서버 로그(spec FR-034). 운영자 세션은 같은 화면의 유저 상세 조회가 이미 확인했다(FR-031). Loki가 응답하지
 * 않으면 이 표 자리에만 안내를 보인다(FR-032).
 */
export async function UserLogs({ userHash }: { userHash: string }) {
  const plan = recentPlan(userHash);
  if (!plan.ok) return <ErrorState message="유저 해시 형식이 맞지 않아 로그를 찾지 못했어요." />;
  let entries: LogEntry[];
  try {
    entries = await queryLogs({ ...plan, limit: USER_LOG_LIMIT });
  } catch (error) {
    if (error instanceof ObservabilityError) {
      return (
        <ErrorState
          message={
            error.kind === "unavailable"
              ? "로그 서버에 연결할 수 없어요. 잠시 뒤 다시 시도해 주세요."
              : "로그를 불러오지 못했어요."
          }
        />
      );
    }
    throw error;
  }
  return (
    <DataTable
      caption="최근 24시간 로그"
      columns={columns}
      rows={entries}
      rowKey={(row) => row.id}
      empty={<EmptyState title="최근 24시간 로그가 없어요" />}
    />
  );
}
