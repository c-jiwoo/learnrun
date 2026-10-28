"use client";

import { useSearchParams } from "next/navigation";
import { Card } from "@/components/ui";

// 로그인 화면은 따로 없다. tailnet 신원 로그인(research R2)이 실패했거나 세션이 끝났을 때 이유와 다시 들어가는 길만 보여 준다.
const ERRORS: Record<string, string> = {
  forbidden: "운영자 권한이 없어요. 허용 목록에 있는 tailnet 계정으로 들어와 주세요.",
  "no-identity":
    "tailnet 계정을 확인하지 못했어요. tailnet에 연결된 기기에서 어드민 주소로 들어와 주세요.",
  unavailable: "서버에 연결하지 못했어요. 잠시 뒤 다시 시도해 주세요.",
};

function notice(params: URLSearchParams): string {
  const error = params.get("error");
  if (error) return ERRORS[error] ?? ERRORS.unavailable;
  if (params.get("expired") === "1") return "운영자 세션이 끝났어요.";
  if (params.get("signedOut") === "1") return "로그아웃했어요.";
  return "어드민에 다시 들어가려면 아래 버튼을 눌러 주세요.";
}

export function LoginPage() {
  const params = useSearchParams();
  return (
    <main className="mx-auto flex w-full max-w-admin-sidebar flex-1 flex-col justify-center">
      <Card className="flex flex-col items-center gap-lg text-center">
        <h1 className="font-display text-headline text-text-primary">런런 어드민</h1>
        <p role="status" className="text-body-small text-text-secondary">
          {notice(params)}
        </p>
        {/* 미리 불러오면 로그인 Route Handler가 불리므로 Link 대신 일반 링크를 쓴다. */}
        <a href="/admin" className="text-label text-text-secondary hover:text-text-primary">
          다시 들어가기
        </a>
      </Card>
    </main>
  );
}
