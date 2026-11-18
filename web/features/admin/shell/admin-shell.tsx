import { Suspense, type ReactNode } from "react";
import { SidebarNav, type NavItem } from "@/components/ui";
import { adminFetch } from "../api/admin-fetch";
import { LogoutButton } from "./logout-button";

const NAV: NavItem[] = [
  { href: "/admin", label: "현황" },
  { href: "/admin/users", label: "유저" },
  { href: "/admin/audit-logs", label: "감사 로그" },
  { href: "/admin/logs", label: "로그" },
  { href: "/admin/metrics", label: "지표" },
  { href: "/admin/system", label: "시스템" },
];

type Operator = { email: string | null; expiresAt: string };

async function OperatorInfo() {
  const operator = await adminFetch<Operator>("/me");
  return (
    <p className="truncate text-caption text-text-secondary" title={operator.email ?? undefined}>
      {operator.email ?? "운영자"}
    </p>
  );
}

/** 사이드바와 본문. 운영자 정보는 쿠키를 읽어 서버에 묻기 때문에 Suspense 안에서 그린다. */
export function AdminShell({ children }: { children: ReactNode }) {
  return (
    <div className="flex w-full">
      <aside className="sticky top-0 flex h-dvh w-admin-sidebar shrink-0 flex-col gap-xl bg-surface px-md py-xl shadow-card">
        <p className="px-lg font-display text-title text-text-primary">런런 어드민</p>
        <SidebarNav items={NAV} rootHref="/admin" />
        <div className="mt-auto flex flex-col gap-sm px-lg">
          <Suspense fallback={<p className="text-caption text-text-disabled">확인하는 중</p>}>
            <OperatorInfo />
          </Suspense>
          <LogoutButton />
        </div>
      </aside>
      <main className="mx-auto flex w-full max-w-admin-content flex-col gap-xl px-xxl py-xxl">
        {children}
      </main>
    </div>
  );
}
