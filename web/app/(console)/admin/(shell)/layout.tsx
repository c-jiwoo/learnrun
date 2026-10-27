import { AdminShell } from "@/features/admin/shell";

export default function ShellLayout({ children }: LayoutProps<"/admin">) {
  return <AdminShell>{children}</AdminShell>;
}
