import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

/** 페이지 본문 폭과 좌우 여백을 맞춘다. 섹션마다 이걸로 감싼다. */
export function Container({ className, ...props }: ComponentProps<"div">) {
  return <div className={cn("mx-auto w-full max-w-5xl px-screen", className)} {...props} />;
}
