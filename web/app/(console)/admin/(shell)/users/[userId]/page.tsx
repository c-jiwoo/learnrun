import type { Metadata } from "next";
import { Suspense } from "react";
import { LoadingState } from "@/components/ui";
import { UserActivity, UserDetail } from "@/features/admin/users";

export const metadata: Metadata = { title: "유저 상세" };

function activityPage(value: string | string[] | undefined) {
  const page = Number.parseInt((Array.isArray(value) ? value[0] : value) ?? "0", 10);
  return Number.isFinite(page) && page > 0 ? page : 0;
}

async function Content({
  params,
  searchParams,
}: Pick<PageProps<"/admin/users/[userId]">, "params" | "searchParams">) {
  const { userId } = await params;
  const page = activityPage((await searchParams).activityPage);
  return (
    <div className="flex flex-col gap-xl">
      <UserDetail userId={userId} />
      <Suspense key={page} fallback={<LoadingState />}>
        <UserActivity userId={userId} page={page} />
      </Suspense>
    </div>
  );
}

export default function Page({ params, searchParams }: PageProps<"/admin/users/[userId]">) {
  return (
    <Suspense fallback={<LoadingState />}>
      <Content params={params} searchParams={searchParams} />
    </Suspense>
  );
}
