import type { Metadata } from "next";
import { Jua, Manrope, Noto_Sans_KR } from "next/font/google";
import "./globals.css";

// DESIGN.md 타이포그래피의 글꼴 세 종. 한글 글꼴은 subset이 커서 미리 받지 않는다.
const notoSansKr = Noto_Sans_KR({
  variable: "--font-noto-sans-kr",
  preload: false,
});

const jua = Jua({
  variable: "--font-jua",
  weight: "400",
  preload: false,
});

const manrope = Manrope({
  variable: "--font-manrope",
  subsets: ["latin"],
});

export const metadata: Metadata = {
  title: {
    default: "런런 - Learn Run",
    template: "%s | 런런",
  },
  description: "스테이지를 하나씩 올리며 꾸준히 달리게 돕는 러닝 코치 앱",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html
      lang="ko"
      className={`${notoSansKr.variable} ${jua.variable} ${manrope.variable} h-full antialiased`}
    >
      <body className="flex min-h-full flex-col font-sans">{children}</body>
    </html>
  );
}
