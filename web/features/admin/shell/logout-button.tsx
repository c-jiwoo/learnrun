"use client";

import { useRouter } from "next/navigation";
import { useTransition } from "react";

export function LogoutButton() {
  const router = useRouter();
  const [pending, startTransition] = useTransition();
  return (
    <button
      type="button"
      disabled={pending}
      className="self-start text-label text-text-secondary hover:text-text-primary disabled:text-text-disabled"
      onClick={() =>
        startTransition(async () => {
          await fetch("/admin/api/session", { method: "DELETE" });
          router.replace("/admin/login?signedOut=1");
        })
      }
    >
      로그아웃
    </button>
  );
}
