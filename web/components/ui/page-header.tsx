import type { ReactNode } from "react";

/** 어드민 화면 제목줄. 오른쪽에 버튼 같은 action을 둔다. */
export function PageHeader({
  title,
  description,
  actions,
}: {
  title: string;
  description?: ReactNode;
  actions?: ReactNode;
}) {
  return (
    <header className="flex items-end justify-between gap-lg">
      <div className="flex flex-col gap-xs">
        <h1 className="font-display text-headline text-text-primary">{title}</h1>
        {description ? <p className="text-body text-text-secondary">{description}</p> : null}
      </div>
      {actions ? <div className="flex gap-sm">{actions}</div> : null}
    </header>
  );
}
