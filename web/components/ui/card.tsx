import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

/** 디오라마 toy 카드. 흰 면 아래 lip과 퍼지는 그림자를 둔다. */
export function Card({ className, ...props }: ComponentProps<"div">) {
  return <div className={cn("rounded-card bg-surface p-card shadow-card", className)} {...props} />;
}
