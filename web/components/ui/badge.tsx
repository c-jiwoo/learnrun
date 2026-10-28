import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

export type BadgeTone = "neutral" | "success" | "warning" | "danger";

// DESIGN.md "웹 어드민" 배지 색.
const tones: Record<BadgeTone, string> = {
  neutral: "bg-surface-sunken text-text-strong",
  success: "bg-success-background text-success-text",
  warning: "bg-warning-background text-warning-text",
  danger: "bg-danger-background text-caution-text",
};

type BadgeProps = ComponentProps<"span"> & { tone?: BadgeTone };

/** 상태 배지. 글자는 text-micro 굵게. */
export function Badge({ tone = "neutral", className, ...props }: BadgeProps) {
  return (
    <span
      className={cn(
        "inline-flex items-center rounded-badge px-sm py-xxs text-micro whitespace-nowrap",
        tones[tone],
        className,
      )}
      {...props}
    />
  );
}
