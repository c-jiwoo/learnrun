import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

export type Column<T> = {
  key: string;
  header: string;
  render: (row: T) => ReactNode;
  /** 숫자 열은 end로 두고 font-number를 쓴다. */
  align?: "start" | "end";
};

type DataTableProps<T> = {
  columns: Column<T>[];
  rows: T[];
  rowKey: (row: T) => string;
  /** rows가 비었을 때 표 대신 보여 준다. */
  empty: ReactNode;
  caption?: string;
};

/** 어드민 표. 머리줄은 surface-sunken, 줄 사이는 card-lip 선(DESIGN.md "웹 어드민"). */
export function DataTable<T>({ columns, rows, rowKey, empty, caption }: DataTableProps<T>) {
  if (rows.length === 0) return <>{empty}</>;
  return (
    <div className="overflow-hidden rounded-inset bg-surface shadow-card">
      <table className="w-full border-collapse text-body-small">
        {caption ? <caption className="sr-only">{caption}</caption> : null}
        <thead className="bg-surface-sunken text-label text-text-secondary">
          <tr>
            {columns.map((column) => (
              <th
                key={column.key}
                scope="col"
                className={cn(
                  "h-admin-row px-lg",
                  column.align === "end" ? "text-right" : "text-left",
                )}
              >
                {column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={rowKey(row)} className="border-t border-card-lip">
              {columns.map((column) => (
                <td
                  key={column.key}
                  className={cn(
                    "h-admin-row px-lg py-sm text-text-primary",
                    column.align === "end" ? "text-right font-number" : "text-left",
                  )}
                >
                  {column.render(row)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
