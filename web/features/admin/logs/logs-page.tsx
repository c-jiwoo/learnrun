import Link from "next/link";
import { Suspense } from "react";
import {
  Badge,
  Button,
  ButtonLink,
  DataTable,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  SelectField,
  TextField,
  type BadgeTone,
  type Column,
} from "@/components/ui";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { formatLogTime } from "../format";
import { ObservabilityError, queryLogs, requireOperator } from "../observability";
import type { UserDetail } from "../users/types";
import {
  isUserId,
  LOG_LEVELS,
  LOG_PAGE_SIZE,
  LOG_SEARCH_MAX,
  LOG_SERVICES,
  msToKstLocal,
  parseLogFilters,
  planLogQuery,
  type LogEntry,
  type LogFilters,
  type LogQueryPlan,
} from "../observability/logs-query";

type SearchParams = Record<string, string | string[] | undefined>;

const HOUR_MS = 60 * 60 * 1000;

const RANGE_OPTIONS = [
  { value: "15m", label: "최근 15분" },
  { value: "1h", label: "최근 1시간" },
  { value: "6h", label: "최근 6시간" },
  { value: "24h", label: "최근 24시간" },
  { value: "custom", label: "직접 고르기" },
] as const;

const SERVICE_LABELS: Record<(typeof LOG_SERVICES)[number], string> = {
  server: "API 서버",
  "server-candidate": "배포 후보",
};

const LEVEL_TONES: Record<string, BadgeTone> = { ERROR: "danger", WARN: "warning" };

/** 지금 조건(before 제외)을 URL query로. 더 보기는 before만 바꾼다. */
function toParams(filters: LogFilters, before?: string) {
  const params = new URLSearchParams();
  if (filters.range !== "1h") params.set("range", filters.range);
  if (filters.range === "custom") {
    if (filters.from) params.set("from", filters.from);
    if (filters.to) params.set("to", filters.to);
  }
  if (filters.service !== "server") params.set("service", filters.service);
  for (const key of ["level", "requestId", "userHash", "userId", "q"] as const) {
    const value = filters[key];
    if (value) params.set(key, value);
  }
  if (before) params.set("before", before);
  return params;
}

const href = (params: URLSearchParams) =>
  params.size > 0 ? `/admin/logs?${params.toString()}` : "/admin/logs";

const shortLogger = (logger: string) => logger.slice(logger.lastIndexOf(".") + 1);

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
    key: "logger",
    header: "logger",
    render: (row) =>
      row.logger ? (
        <span className="text-caption text-text-secondary" title={row.logger}>
          {shortLogger(row.logger)}
        </span>
      ) : (
        "-"
      ),
  },
  {
    key: "message",
    header: "메시지",
    render: (row) => (
      <details className="group">
        <summary className="cursor-pointer break-all text-text-primary">{row.message}</summary>
        <div className="mt-sm flex flex-col gap-sm">
          {row.requestId ? (
            <Link
              href={`/admin/logs?range=24h&requestId=${encodeURIComponent(row.requestId)}`}
              className="self-start text-label text-primary-text hover:underline"
            >
              이 요청 로그만 보기
            </Link>
          ) : null}
          {row.userHash ? (
            <Link
              href={`/admin/logs?range=24h&userHash=${encodeURIComponent(row.userHash)}`}
              className="self-start text-label text-primary-text hover:underline"
            >
              이 유저 로그만 보기
            </Link>
          ) : null}
          <pre className="max-w-full overflow-x-auto rounded-inset bg-surface-sunken p-md font-mono text-caption break-all whitespace-pre-wrap text-text-strong">
            {row.detail}
          </pre>
        </div>
      </details>
    ),
  },
];

function Filters({ filters, plan }: { filters: LogFilters; plan: LogQueryPlan }) {
  const errors = plan.ok ? {} : plan.errors;
  return (
    <form action="/admin/logs" className="flex flex-col gap-md">
      <div className="grid grid-cols-4 items-start gap-md">
        <SelectField
          label="기간"
          name="range"
          defaultValue={filters.range}
          options={RANGE_OPTIONS}
        />
        <TextField
          label="시작(직접 고르기)"
          name="from"
          type="datetime-local"
          defaultValue={filters.from}
          error={errors.range}
        />
        <TextField
          label="끝(직접 고르기)"
          name="to"
          type="datetime-local"
          defaultValue={filters.to}
        />
        <SelectField
          label="서비스"
          name="service"
          defaultValue={filters.service}
          options={LOG_SERVICES.map((value) => ({ value, label: SERVICE_LABELS[value] }))}
        />
      </div>
      <div className="grid grid-cols-5 items-start gap-md">
        <SelectField
          label="수준"
          name="level"
          defaultValue={filters.level ?? ""}
          options={[
            { value: "", label: "전체" },
            ...LOG_LEVELS.map((value) => ({ value, label: value })),
          ]}
        />
        <TextField
          label="추적 ID"
          name="requestId"
          placeholder="응답 X-Request-Id·traceId"
          defaultValue={filters.requestId}
          error={errors.requestId}
          maxLength={64}
        />
        <TextField
          label="유저 해시"
          name="userHash"
          placeholder="16자 hex"
          defaultValue={filters.userHash}
          error={errors.userHash}
          maxLength={16}
        />
        <TextField
          label="유저 ID"
          name="userId"
          placeholder="UUID. 넣으면 유저 해시 대신 써요"
          defaultValue={filters.userId}
          error={errors.userId}
          maxLength={36}
        />
        <TextField
          label="검색어"
          name="q"
          placeholder="메시지에 든 글자(대소문자 무시)"
          defaultValue={filters.q}
          error={errors.q}
          maxLength={LOG_SEARCH_MAX}
        />
      </div>
      <div className="flex justify-end gap-sm">
        <ButtonLink href="/admin/logs" variant="secondary">
          초기화
        </ButtonLink>
        <Button type="submit" variant="secondary">
          찾기
        </Button>
      </div>
    </form>
  );
}

async function Entries({ filters, plan }: { filters: LogFilters; plan: LogQueryPlan }) {
  await requireOperator();
  if (!plan.ok) {
    return <EmptyState title="검색 조건을 확인해 주세요" description="표시된 칸을 고쳐 주세요." />;
  }
  let entries: LogEntry[];
  try {
    entries = await queryLogs(plan);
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
  const last = entries.at(-1);
  return (
    <div className="flex flex-col gap-lg">
      <DataTable
        caption="서버 로그"
        columns={columns}
        rows={entries}
        rowKey={(row) => row.id}
        empty={
          <EmptyState
            title="조건에 맞는 로그가 없어요"
            description="기간을 넓히거나 조건을 줄여 보세요."
          />
        }
      />
      <nav aria-label="로그 페이지" className="flex items-center justify-end gap-md">
        <span className="font-number text-label text-text-secondary tabular-nums">
          {entries.length}줄
        </span>
        {filters.before ? (
          <ButtonLink href={href(toParams(filters))} variant="secondary">
            처음으로
          </ButtonLink>
        ) : null}
        {last && entries.length === LOG_PAGE_SIZE ? (
          <ButtonLink href={href(toParams(filters, last.ns))} variant="secondary">
            더 보기
          </ButtonLink>
        ) : null}
      </nav>
    </div>
  );
}

/** 요청 시각 기준으로 조회 인자를 만들고, 직접 고르기 칸이 비어 있으면 최근 1시간을 채워 보여 준다. */
function prepare(filters: LogFilters) {
  const now = Date.now();
  const plan = planLogQuery(filters, now);
  const shown: LogFilters =
    filters.range === "custom"
      ? filters
      : { ...filters, from: msToKstLocal(now - HOUR_MS), to: msToKstLocal(now) };
  return { plan, shown };
}

type FilteredUser = { userId: string; nickname: string; hashStable: boolean };

/**
 * 유저 ID로 거르면 유저 상세 API로 로그 해시를 받는다. 유저 열람이라 서버가 감사 로그에 VIEW_USER로 남긴다(spec FR-034).
 * 해시를 받으면 유저 해시 칸보다 우선한다.
 */
async function resolveUser(filters: LogFilters) {
  if (!isUserId(filters.userId)) return { resolved: filters };
  try {
    const user = await adminFetch<UserDetail>(`/users/${encodeURIComponent(filters.userId)}`);
    return {
      resolved: { ...filters, userHash: user.logUserHash },
      user: {
        userId: user.userId,
        nickname: user.nickname,
        hashStable: user.logUserHashStable,
      } satisfies FilteredUser,
    };
  } catch (error) {
    if (error instanceof AdminApiError && (error.status === 404 || error.status === 400)) {
      return { resolved: filters, userError: "찾는 유저가 없어요." };
    }
    throw error;
  }
}

async function Content({ searchParams }: { searchParams: Promise<SearchParams> }) {
  const filters = parseLogFilters(await searchParams);
  const { resolved, user, userError } = await resolveUser(filters);
  const prepared = prepare(resolved);
  const plan: LogQueryPlan = userError
    ? { ok: false, errors: { userId: userError } }
    : prepared.plan;
  const shown = prepared.shown;
  // 더 보기·처음으로 링크는 받은 해시로 넘긴다. userId를 남기면 페이지마다 유저 조회와 VIEW_USER 감사가 반복된다.
  const paging: LogFilters = user ? { ...resolved, userId: undefined } : filters;
  return (
    <>
      <Filters filters={shown} plan={plan} />
      {user ? (
        <p className="text-body-small text-text-secondary">
          <Link
            href={`/admin/users/${encodeURIComponent(user.userId)}`}
            className="text-primary-text hover:underline"
          >
            {user.nickname}
          </Link>{" "}
          유저의 로그만 보여 줘요.
          {user.hashStable ? null : (
            <span className="block text-caption text-warning-text">
              서버 salt가 고정되지 않아 재시작하면 해시가 바뀌어요. 지금 기동 이후 로그만 찾을 수
              있어요.
            </span>
          )}
        </p>
      ) : null}
      <Suspense key={JSON.stringify(filters)} fallback={<LoadingState />}>
        <Entries filters={paging} plan={plan} />
      </Suspense>
    </>
  );
}

/** 서버 로그 검색(spec US2, FR-011·FR-030~032). Loki는 어드민 웹 서버만 부르고, 시각은 한국 시간이다. */
export function LogsPage({ searchParams }: { searchParams: Promise<SearchParams> }) {
  return (
    <>
      <PageHeader
        title="로그"
        description="API 서버 로그를 최신순으로 100줄씩 보여 줘요. 시각은 한국 시간이고 14일 동안 보관해요."
      />
      <Suspense fallback={<LoadingState />}>
        <Content searchParams={searchParams} />
      </Suspense>
    </>
  );
}
