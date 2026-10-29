import Link from "next/link";
import {
  Badge,
  Card,
  DataTable,
  EmptyState,
  ErrorState,
  Pagination,
  type BadgeTone,
  type Column,
} from "@/components/ui";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { formatDateTime } from "../format";
import type { ActivityEvent, ActivityKind, ActivityPage } from "./types";

const KINDS: Record<ActivityKind, { label: string; tone: BadgeTone }> = {
  SIGNED_UP: { label: "가입", tone: "success" },
  DELETION_REQUESTED: { label: "탈퇴 요청", tone: "danger" },
  SIGNED_IN: { label: "로그인", tone: "neutral" },
  CONSENT_AGREED: { label: "동의", tone: "neutral" },
  CONSENT_WITHDRAWN: { label: "동의 철회", tone: "warning" },
  RUN_STARTED: { label: "달리기", tone: "neutral" },
  MEASUREMENT: { label: "측정", tone: "neutral" },
  CHECK_IN: { label: "체크인", tone: "neutral" },
  WEIGHT_RECORDED: { label: "체중 기록", tone: "neutral" },
  FEEDBACK_REQUESTED: { label: "AI 피드백", tone: "neutral" },
  FRIEND_REQUEST_SENT: { label: "친구 요청 보냄", tone: "neutral" },
  FRIEND_REQUEST_RECEIVED: { label: "친구 요청 받음", tone: "neutral" },
  FRIEND_ADDED: { label: "친구 맺음", tone: "neutral" },
  GOAL_CHANGED: { label: "목표 변경", tone: "neutral" },
  DEVICE_REGISTERED: { label: "기기 등록", tone: "neutral" },
};

type Row = ActivityEvent & { key: string };

const columns: Column<Row>[] = [
  { key: "occurredAt", header: "시각", render: (row) => formatDateTime(row.occurredAt) },
  {
    key: "kind",
    header: "종류",
    render: (row) => {
      const kind = KINDS[row.kind] ?? { label: row.kind, tone: "neutral" as const };
      return <Badge tone={kind.tone}>{kind.label}</Badge>;
    },
  },
  {
    key: "detail",
    header: "내용",
    render: (row) => <span className="text-text-secondary">{row.detail ?? "-"}</span>,
  },
  {
    key: "refId",
    header: "관련 기록",
    render: (row) =>
      row.refId ? (
        <span className="font-number text-caption text-text-secondary" title={row.refId}>
          {row.refId.slice(0, 8)}
        </span>
      ) : (
        "-"
      ),
  },
];

/** 유저 활동 타임라인(spec US5, FR-036). 페이지마다 서버가 감사 로그에 VIEW_ACTIVITY로 남긴다. */
export async function UserActivity({ userId, page }: { userId: string; page: number }) {
  let result: ActivityPage;
  try {
    result = await adminFetch<ActivityPage>(
      `/users/${encodeURIComponent(userId)}/activity?page=${page}`,
    );
  } catch (error) {
    // 활동만 못 불러온 것이라 상세 전체를 오류 화면으로 바꾸지 않는다. 401 redirect는 AdminApiError가 아니라 그대로 나간다.
    if (error instanceof AdminApiError) {
      return <ErrorState message={`활동을 불러오지 못했어요. ${error.message}`} />;
    }
    throw error;
  }
  const base = `/admin/users/${encodeURIComponent(userId)}`;
  return (
    <Card id="activity" className="flex flex-col gap-lg">
      <div className="flex items-center justify-between">
        <h2 className="text-title text-text-primary">활동</h2>
        <Link
          href={`/admin/audit-logs?userId=${encodeURIComponent(userId)}`}
          className="text-label text-primary-text hover:underline"
        >
          이 유저 감사 로그
        </Link>
      </div>
      <DataTable
        caption="활동 타임라인"
        columns={columns}
        rows={result.items.map((item, index) => ({ ...item, key: `${result.page}-${index}` }))}
        rowKey={(row) => row.key}
        empty={<EmptyState title="활동 기록이 없어요" />}
      />
      <Pagination
        page={result.page}
        hasNext={result.hasNext}
        hrefFor={(next) =>
          next > 0 ? `${base}?activityPage=${next}#activity` : `${base}#activity`
        }
      />
    </Card>
  );
}
