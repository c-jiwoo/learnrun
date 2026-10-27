import type { Metadata } from "next";
import { Suspense } from "react";
import { LoadingState } from "@/components/ui";
import { UserDetail } from "@/features/admin/users";

export const metadata: Metadata = { title: "유저 상세" };

async function Content({ params }: { params: PageProps<"/admin/users/[userId]">["params"] }) {
  const { userId } = await params;
  return <UserDetail userId={userId} />;
}

export default function Page({ params }: PageProps<"/admin/users/[userId]">) {
  return (
    <Suspense fallback={<LoadingState />}>
      <Content params={params} />
    </Suspense>
  );
}
