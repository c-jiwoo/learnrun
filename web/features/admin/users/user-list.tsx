import Link from "next/link";
import { DataTable, EmptyState, ErrorState, Pagination, type Column } from "@/components/ui";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { formatDateTime } from "../format";
import { StatusBadge } from "./status-badge";
import type { AccountStatus, UserPage, UserRow } from "./types";

export type UserListQuery = { q?: string; status?: AccountStatus; page: number };

const columns: Column<UserRow>[] = [
  {
    key: "nickname",
    header: "닉네임",
    render: (row) => (
      <Link href={`/admin/users/${row.userId}`} className="text-primary-text hover:underline">
        {row.nickname}
      </Link>
    ),
  },
  {
    key: "userId",
    header: "유저 ID",
    render: (row) => (
      <span className="font-number text-caption text-text-secondary">{row.userId}</span>
    ),
  },
  { key: "createdAt", header: "가입일", render: (row) => formatDateTime(row.createdAt) },
  { key: "status", header: "상태", render: (row) => <StatusBadge status={row.status} /> },
];

function hrefFor({ q, status }: UserListQuery, page: number) {
  const params = new URLSearchParams();
  if (q) params.set("q", q);
  if (status) params.set("status", status);
  if (page > 0) params.set("page", String(page));
  const query = params.toString();
  return query ? `/admin/users?${query}` : "/admin/users";
}

export async function UserList({ query }: { query: UserListQuery }) {
  const params = new URLSearchParams({ page: String(query.page) });
  if (query.q) params.set("q", query.q);
  if (query.status) params.set("status", query.status);
  let result: UserPage;
  try {
    result = await adminFetch<UserPage>(`/users?${params.toString()}`);
  } catch (error) {
    if (error instanceof AdminApiError && error.status === 400) {
      return <ErrorState message={error.message} />;
    }
    throw error;
  }
  return (
    <div className="flex flex-col gap-lg">
      <DataTable
        caption="유저 목록"
        columns={columns}
        rows={result.items}
        rowKey={(row) => row.userId}
        empty={<EmptyState title="찾는 유저가 없어요" description="검색어나 상태를 바꿔 보세요." />}
      />
      <Pagination
        page={result.page}
        hasNext={result.hasNext}
        hrefFor={(page) => hrefFor(query, page)}
      />
    </div>
  );
}
