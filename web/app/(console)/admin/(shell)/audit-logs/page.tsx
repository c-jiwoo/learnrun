import type { Metadata } from "next";
import { AuditLogsPage } from "@/features/admin/audit";

export const metadata: Metadata = { title: "감사 로그" };

export default function Page({ searchParams }: PageProps<"/admin/audit-logs">) {
  return <AuditLogsPage searchParams={searchParams} />;
}
