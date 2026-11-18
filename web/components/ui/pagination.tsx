import Link from "next/link";
import { cn } from "@/lib/cn";

type PaginationProps = {
  page: number;
  hasNext: boolean;
  /** 페이지 번호로 링크 주소를 만든다. 검색 조건은 호출하는 쪽이 붙인다. */
  hrefFor: (page: number) => string;
};

const link =
  "inline-flex h-admin-row items-center rounded-key bg-surface px-lg text-label shadow-key";
const disabled = "pointer-events-none text-text-disabled shadow-none";

/** 이전·다음만 있는 페이지 이동. page는 0부터 센다. */
export function Pagination({ page, hasNext, hrefFor }: PaginationProps) {
  return (
    <nav aria-label="페이지" className="flex items-center justify-end gap-md">
      <Link
        href={hrefFor(Math.max(page - 1, 0))}
        aria-disabled={page === 0}
        className={cn(link, page === 0 ? disabled : "text-text-primary")}
      >
        이전
      </Link>
      <span className="font-number text-label text-text-secondary">{page + 1}</span>
      <Link
        href={hrefFor(page + 1)}
        aria-disabled={!hasNext}
        className={cn(link, hasNext ? "text-text-primary" : disabled)}
      >
        다음
      </Link>
    </nav>
  );
}
