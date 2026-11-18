"use client";

import { Button, ErrorState } from "@/components/ui";

// 운영자 API를 부르지 못했을 때(서버 다운 등). 401은 adminFetch가 로그인으로 보내므로 여기 오지 않는다.
export default function AdminError({ reset }: { error: Error; reset: () => void }) {
  return (
    <div className="flex flex-col items-start gap-lg">
      <ErrorState message="화면을 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요." />
      <Button variant="secondary" onClick={reset}>
        다시 시도
      </Button>
    </div>
  );
}
