import type { Metadata } from "next";
import { SystemPage } from "@/features/admin/system";

export const metadata: Metadata = { title: "시스템" };

export default function Page() {
  return <SystemPage />;
}
