import Link from "next/link";
import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

type Variant = "primary" | "secondary" | "danger";

// 키캡 버튼: 누르면 lip이 얇아지고 면이 그만큼 내려간다(DESIGN.md 그림자·키캡).
const base =
  "inline-flex items-center justify-center gap-sm rounded-key px-xxl text-label transition-[transform,box-shadow] duration-100 disabled:cursor-not-allowed disabled:opacity-60";

const variants: Record<Variant, string> = {
  primary:
    "h-primary-button bg-linear-to-br from-primary-start to-primary-end text-on-accent shadow-primary active:translate-y-key-press active:shadow-primary-pressed",
  secondary:
    "h-secondary-button bg-surface text-text-primary shadow-key active:translate-y-key-press active:shadow-key-pressed",
  // 되돌리기 어려운 조치(016 어드민 탈퇴 처리 등). lip은 danger-lip이다.
  danger:
    "h-secondary-button bg-linear-to-br from-danger-start to-danger-end text-on-accent shadow-danger active:translate-y-key-press active:shadow-danger-pressed",
};

type ButtonProps = ComponentProps<"button"> & { variant?: Variant };

export function Button({ variant = "primary", className, type = "button", ...props }: ButtonProps) {
  return <button type={type} className={cn(base, variants[variant], className)} {...props} />;
}

type ButtonLinkProps = ComponentProps<typeof Link> & { variant?: Variant };

/** 버튼 모양의 링크. 페이지 이동은 Button 대신 이걸 쓴다. */
export function ButtonLink({ variant = "primary", className, ...props }: ButtonLinkProps) {
  return <Link className={cn(base, variants[variant], className)} {...props} />;
}
