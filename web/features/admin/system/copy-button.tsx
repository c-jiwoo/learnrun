"use client";

import { useState } from "react";

/** 클립보드는 https·localhost에서만 쓸 수 있다. 실패하면 안내하고, 값은 옆에 선택 가능한 글자로 남아 있다. */
export function CopyButton({ value }: { value: string }) {
  const [state, setState] = useState<"idle" | "copied" | "failed">("idle");
  return (
    <button
      type="button"
      className="text-label text-primary-text hover:underline"
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(value);
          setState("copied");
        } catch {
          setState("failed");
        }
      }}
    >
      {state === "copied" ? "복사했어요" : state === "failed" ? "복사하지 못했어요" : "복사"}
    </button>
  );
}
