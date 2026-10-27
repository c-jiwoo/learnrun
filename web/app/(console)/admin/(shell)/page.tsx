import type { Metadata } from "next";
import { PageHeader } from "@/components/ui";

export const metadata: Metadata = { title: "현황" };

// 현황 지표는 016 US3(T034)에서 채운다.
export default function Page() {
  return <PageHeader title="현황" description="서비스 현황 지표는 준비 중이에요." />;
}
