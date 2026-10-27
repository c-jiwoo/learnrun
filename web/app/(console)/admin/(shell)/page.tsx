import type { Metadata } from "next";
import { DashboardPage } from "@/features/admin/dashboard";

export const metadata: Metadata = { title: "현황" };

export default function Page() {
  return <DashboardPage />;
}
