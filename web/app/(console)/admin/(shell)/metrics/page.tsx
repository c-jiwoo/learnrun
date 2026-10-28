import type { Metadata } from "next";
import { MetricsPage } from "@/features/admin/metrics";

export const metadata: Metadata = { title: "지표" };

export default function Page({ searchParams }: PageProps<"/admin/metrics">) {
  return <MetricsPage searchParams={searchParams} />;
}
