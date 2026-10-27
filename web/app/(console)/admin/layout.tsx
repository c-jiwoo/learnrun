import type { Metadata } from "next";

// 016 어드민 공통. 검색엔진에 노출하지 않는다(tailnet 전용이지만 공개 웹과 같은 코드라 명시한다).
export const metadata: Metadata = {
  title: { default: "어드민", template: "%s | 런런 어드민" },
  robots: { index: false, follow: false },
};

export default function AdminLayout({ children }: LayoutProps<"/admin">) {
  return <div className="flex min-h-full flex-1 bg-screen">{children}</div>;
}
