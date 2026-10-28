import { Suspense } from "react";
import { LoadingState, PageHeader } from "@/components/ui";
import { UserList, type UserListQuery } from "./user-list";
import { UserSearchForm } from "./user-search-form";
import type { AccountStatus } from "./types";

type SearchParams = Record<string, string | string[] | undefined>;

function parse(params: SearchParams): UserListQuery {
  const one = (value: string | string[] | undefined) => (Array.isArray(value) ? value[0] : value);
  const q = one(params.q)?.trim() || undefined;
  const status = one(params.status);
  const page = Number.parseInt(one(params.page) ?? "0", 10);
  return {
    q,
    status:
      status === "ACTIVE" || status === "DELETION_PENDING" ? (status as AccountStatus) : undefined,
    page: Number.isFinite(page) && page > 0 ? page : 0,
  };
}

async function Content({ searchParams }: { searchParams: Promise<SearchParams> }) {
  const query = parse(await searchParams);
  return (
    <>
      <UserSearchForm q={query.q} status={query.status} />
      <Suspense key={JSON.stringify(query)} fallback={<LoadingState />}>
        <UserList query={query} />
      </Suspense>
    </>
  );
}

/** 유저 목록(spec US1). 검색 조건은 URL query로 둔다. */
export function UsersPage({ searchParams }: { searchParams: Promise<SearchParams> }) {
  return (
    <>
      <PageHeader title="유저" description="닉네임 일부나 유저 ID로 찾아요. 가입일 최신순이에요." />
      <Suspense fallback={<LoadingState />}>
        <Content searchParams={searchParams} />
      </Suspense>
    </>
  );
}
