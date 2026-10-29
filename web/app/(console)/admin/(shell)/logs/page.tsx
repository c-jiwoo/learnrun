import type { Metadata } from "next";
import { LogsPage } from "@/features/admin/logs";

export const metadata: Metadata = { title: "로그" };

export default function Page({ searchParams }: PageProps<"/admin/logs">) {
  return <LogsPage searchParams={searchParams} />;
}
