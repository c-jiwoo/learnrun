"use client";

import Script from "next/script";
import { useRouter, useSearchParams } from "next/navigation";
import { useRef, useState } from "react";
import { Card } from "@/components/ui";

const CLIENT_ID = process.env.NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID ?? "";

// 서버 오류 code별 안내(contracts/openapi.yaml).
const MESSAGES: Record<string, string> = {
  OPERATOR_FORBIDDEN: "운영자 권한이 없어요. 허용 목록에 있는 Google 계정으로 로그인해 주세요.",
  AUTH_CHALLENGE_INVALID: "로그인 요청이 만료됐어요. 다시 시도해 주세요.",
  GOOGLE_TOKEN_INVALID: "Google 로그인 정보를 확인하지 못했어요. 다시 시도해 주세요.",
};

type Challenge = { challengeId: string; nonce: string };

/** 운영자 로그인. challenge nonce를 Google 버튼에 넘기고, 받은 ID token을 어드민 서버로 보낸다(research R2). */
export function LoginPage() {
  const router = useRouter();
  const expired = useSearchParams().get("expired") === "1";
  const buttonRef = useRef<HTMLDivElement>(null);
  const [message, setMessage] = useState<string | null>(
    expired ? "로그인이 만료됐어요. 다시 로그인해 주세요." : null,
  );

  // challenge는 한 번만 쓸 수 있어서 로그인을 시도할 때마다 새로 받아 버튼을 다시 그린다.
  async function prepare() {
    const google = window.google;
    const parent = buttonRef.current;
    if (!google || !parent) return;
    const response = await fetch("/admin/api/session", { method: "POST" });
    if (!response.ok) {
      setMessage("로그인을 준비하지 못했어요. 잠시 뒤 다시 시도해 주세요.");
      return;
    }
    const challenge = (await response.json()) as Challenge;
    google.accounts.id.initialize({
      client_id: CLIENT_ID,
      nonce: challenge.nonce,
      auto_select: false,
      callback: async ({ credential }) => {
        const result = await fetch("/admin/api/session", {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ challengeId: challenge.challengeId, idToken: credential }),
        });
        if (result.ok) {
          router.replace("/admin");
          return;
        }
        const body = (await result.json().catch(() => ({}))) as { error?: { code?: string } };
        setMessage(
          MESSAGES[body.error?.code ?? ""] ?? "로그인하지 못했어요. 잠시 뒤 다시 시도해 주세요.",
        );
        void prepare();
      },
    });
    parent.replaceChildren();
    google.accounts.id.renderButton(parent, {
      theme: "outline",
      size: "large",
      text: "signin_with",
      locale: "ko",
    });
  }

  return (
    <main className="mx-auto flex w-full max-w-admin-sidebar flex-1 flex-col justify-center">
      <Script
        src="https://accounts.google.com/gsi/client"
        strategy="afterInteractive"
        onReady={() => void prepare()}
      />
      <Card className="flex flex-col items-center gap-lg text-center">
        <h1 className="font-display text-headline text-text-primary">런런 어드민</h1>
        <p className="text-body-small text-text-secondary">
          운영자 Google 계정으로 로그인해 주세요.
        </p>
        <div ref={buttonRef} className="min-h-admin-row" />
        {message ? (
          <p role="alert" className="text-body-small text-caution-text">
            {message}
          </p>
        ) : null}
      </Card>
    </main>
  );
}
