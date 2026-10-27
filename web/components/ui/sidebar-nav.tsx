"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/cn";

export type NavItem = { href: string; label: string };

/** 어드민 왼쪽 메뉴. 지금 경로가 항목 경로로 시작하면 현재 항목으로 표시한다(첫 화면은 정확히 같을 때만). */
export function SidebarNav({ items, rootHref }: { items: NavItem[]; rootHref: string }) {
  const pathname = usePathname();
  return (
    <nav aria-label="어드민 메뉴">
      <ul className="flex flex-col gap-xxs">
        {items.map((item) => {
          const active =
            item.href === rootHref ? pathname === item.href : pathname.startsWith(item.href);
          return (
            <li key={item.href}>
              <Link
                href={item.href}
                aria-current={active ? "page" : undefined}
                className={cn(
                  "flex h-admin-row items-center rounded-inset px-lg text-label",
                  active
                    ? "bg-surface-tint text-primary-text"
                    : "text-text-strong hover:bg-surface-sunken",
                )}
              >
                {item.label}
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
