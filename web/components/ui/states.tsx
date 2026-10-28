import type { ReactNode } from "react";

/** 빈 목록 안내. */
export function EmptyState({ title, description }: { title: string; description?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-xs rounded-inset bg-surface px-xxl py-xxl text-center shadow-card">
      <p className="text-title text-text-primary">{title}</p>
      {description ? <p className="text-body-small text-text-secondary">{description}</p> : null}
    </div>
  );
}

/** 불러오기 실패 안내. traceId가 있으면 서버 로그를 찾을 수 있게 같이 보여 준다. */
export function ErrorState({ message, traceId }: { message: string; traceId?: string }) {
  return (
    <div
      role="alert"
      className="flex flex-col gap-xs rounded-inset bg-danger-background px-xxl py-xl text-caution-text"
    >
      <p className="text-title">{message}</p>
      {traceId ? <p className="font-number text-caption">traceId {traceId}</p> : null}
    </div>
  );
}

/** 불러오는 중 자리. Suspense fallback으로 쓴다. */
export function LoadingState({ label = "불러오는 중이에요" }: { label?: string }) {
  return (
    <p
      role="status"
      className="rounded-inset bg-surface px-xxl py-xl text-body text-text-secondary"
    >
      {label}
    </p>
  );
}
