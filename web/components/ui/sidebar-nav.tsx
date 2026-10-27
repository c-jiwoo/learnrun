"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";
import { cn } from "@/lib/cn";

export type NavItem = { href: string; label: string };

type Props = { items: NavItem[]; rootHref: string };

function NavLinks({ items, rootHref, pathname }: Props & { pathname: string | null }) {
  return (
    <nav aria-label="어드민 메뉴">
      <ul className="flex flex-col gap-xxs">
        {items.map((item) => {
          const active =
            pathname !== null &&
            (item.href === rootHref ? pathname === item.href : pathname.startsWith(item.href));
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

function ActiveNavLinks(props: Props) {
  return <NavLinks {...props} pathname={usePathname()} />;
}

/**
 * 어드민 왼쪽 메뉴. 지금 경로가 항목 경로로 시작하면 현재 항목으로 표시한다(첫 화면은 정확히 같을 때만). 경로는 요청 때 정해지므로
 * prerender 동안에는 현재 항목 표시 없이 같은 메뉴를 보여 준다.
 */
export function SidebarNav(props: Props) {
  return (
    <Suspense fallback={<NavLinks {...props} pathname={null} />}>
      <ActiveNavLinks {...props} />
    </Suspense>
  );
}
