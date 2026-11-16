import Link from "next/link";
import { Suspense } from "react";
import {
  Badge,
  Button,
  DataTable,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  Pagination,
  TextField,
  type BadgeTone,
  type Column,
} from "@/components/ui";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { formatDateTime } from "../format";

// contracts/openapi.yaml AuditEntry·AuditPage.
type AuditKind =
  | "SEARCH"
  | "VIEW_USER"
  | "VIEW_ACTIVITY"
  | "REVOKE_SESSIONS"
  | "REQUEST_DELETION"
  | "SEND_WEEKLY_REPORT"
  | "SEND_TEST_PUSH"
  | "INJECT_RUNS"
  | "COMPLETE_FIRST_ASSESSMENT";
type Entry = {
  id: string;
  occurredAt: string;
  operatorEmail: string | null;
  kind: AuditKind;
  targetUserId: string | null;
  reason: string | null;
  outcome: "SUCCEEDED" | "FAILED";
  failureCode: string | null;
  traceId: string | null;
};
type AuditPage = { items: Entry[]; page: number; hasNext: boolean };

const KINDS: Record<AuditKind, { label: string; tone: BadgeTone }> = {
  SEARCH: { label: "검색", tone: "neutral" },
  VIEW_USER: { label: "조회", tone: "neutral" },
  VIEW_ACTIVITY: { label: "활동 조회", tone: "neutral" },
  REVOKE_SESSIONS: { label: "세션 만료", tone: "warning" },
  REQUEST_DELETION: { label: "탈퇴 처리", tone: "danger" },
  SEND_WEEKLY_REPORT: { label: "주간 리포트 보내기", tone: "neutral" },
  SEND_TEST_PUSH: { label: "테스트 알림", tone: "neutral" },
  INJECT_RUNS: { label: "러닝 기록 넣기", tone: "warning" },
  COMPLETE_FIRST_ASSESSMENT: { label: "실력 측정 완료(QA)", tone: "warning" },
};

type Query = {
  from?: string;
  to?: string;
  operator?: string;
  userId?: string;
  kind?: AuditKind;
  page: number;
};

const columns: Column<Entry>[] = [
  { key: "occurredAt", header: "시각", render: (row) => formatDateTime(row.occurredAt) },
  { key: "operator", header: "운영자", render: (row) => row.operatorEmail ?? "-" },
  {
    key: "kind",
    header: "종류",
    render: (row) => <Badge tone={KINDS[row.kind].tone}>{KINDS[row.kind].label}</Badge>,
  },
  {
    key: "target",
    header: "대상 유저",
    render: (row) =>
      row.targetUserId ? (
        <Link
          href={`/admin/users/${row.targetUserId}`}
          className="font-number text-caption text-primary-text hover:underline"
        >
          {row.targetUserId.slice(0, 8)}
        </Link>
      ) : (
        "-"
      ),
  },
  { key: "reason", header: "사유", render: (row) => row.reason ?? "-" },
  {
    key: "outcome",
    header: "결과",
    render: (row) =>
      row.outcome === "SUCCEEDED" ? (
        <Badge tone="success">성공</Badge>
      ) : (
        <Badge tone="danger">실패 {row.failureCode}</Badge>
      ),
  },
  {
    key: "traceId",
    header: "traceId",
    render: (row) => (
      <span className="font-number text-caption text-text-secondary">{row.traceId ?? "-"}</span>
    ),
  },
];

const one = (value: string | string[] | undefined) => (Array.isArray(value) ? value[0] : value);

function parse(params: Record<string, string | string[] | undefined>): Query {
  const kind = one(params.kind);
  const page = Number.parseInt(one(params.page) ?? "0", 10);
  const text = (key: string) => one(params[key])?.trim() || undefined;
  return {
    from: text("from"),
    to: text("to"),
    operator: text("operator"),
    userId: text("userId"),
    kind: kind && kind in KINDS ? (kind as AuditKind) : undefined,
    page: Number.isFinite(page) && page > 0 ? page : 0,
  };
}

function toParams(query: Query, page: number) {
  const params = new URLSearchParams();
  for (const key of ["from", "to", "operator", "userId", "kind"] as const) {
    const value = query[key];
    if (value) params.set(key, value);
  }
  if (page > 0) params.set("page", String(page));
  return params;
}

function Filters({ query }: { query: Query }) {
  return (
    <form action="/admin/audit-logs" className="grid grid-cols-6 items-end gap-md">
      <TextField label="시작" name="from" type="date" defaultValue={query.from} />
      <TextField label="끝" name="to" type="date" defaultValue={query.to} />
      <TextField label="운영자 email" name="operator" defaultValue={query.operator} />
      <TextField label="유저 ID" name="userId" defaultValue={query.userId} />
      <div className="flex flex-col gap-xs">
        <label htmlFor="kind" className="text-label text-text-strong">
          종류
        </label>
        <select
          id="kind"
          name="kind"
          defaultValue={query.kind ?? ""}
          className="h-admin-row rounded-inset bg-field px-lg text-body text-text-primary"
        >
          <option value="">전체</option>
          {Object.entries(KINDS).map(([value, { label }]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </div>
      <Button type="submit" variant="secondary">
        거르기
      </Button>
    </form>
  );
}

async function Entries({ query }: { query: Query }) {
  let result: AuditPage;
  try {
    result = await adminFetch<AuditPage>(
      `/audit-logs?${toParams(query, query.page).toString() || "page=0"}`,
    );
  } catch (error) {
    if (error instanceof AdminApiError && error.status === 400) {
      return <ErrorState message={error.message} />;
    }
    throw error;
  }
  return (
    <div className="flex flex-col gap-lg">
      <DataTable
        caption="감사 로그"
        columns={columns}
        rows={result.items}
        rowKey={(row) => row.id}
        empty={<EmptyState title="조건에 맞는 기록이 없어요" />}
      />
      <Pagination
        page={result.page}
        hasNext={result.hasNext}
        hrefFor={(page) => {
          const params = toParams(query, page).toString();
          return params ? `/admin/audit-logs?${params}` : "/admin/audit-logs";
        }}
      />
    </div>
  );
}

async function Content({
  searchParams,
}: {
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}) {
  const query = parse(await searchParams);
  return (
    <>
      <Filters query={query} />
      <Suspense key={JSON.stringify(query)} fallback={<LoadingState />}>
        <Entries query={query} />
      </Suspense>
    </>
  );
}

/** 감사 로그(spec US4, FR-027). 날짜는 한국 시간이고 시각 최신순 50건씩이다. */
export function AuditLogsPage({
  searchParams,
}: {
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}) {
  return (
    <>
      <PageHeader
        title="감사 로그"
        description="운영자 조회·조치 기록이에요. 고치거나 지울 수 없어요."
      />
      <Suspense fallback={<LoadingState />}>
        <Content searchParams={searchParams} />
      </Suspense>
    </>
  );
}
