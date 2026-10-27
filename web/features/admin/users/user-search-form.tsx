import { Button, TextField } from "@/components/ui";
import type { AccountStatus } from "./types";

/** GET 폼이라 검색 조건이 URL query에 남는다. 2자 미만은 브라우저가 먼저 막는다. */
export function UserSearchForm({ q, status }: { q?: string; status?: AccountStatus }) {
  return (
    <form action="/admin/users" className="flex items-end gap-md">
      <TextField
        label="닉네임 또는 유저 ID"
        name="q"
        defaultValue={q}
        minLength={2}
        maxLength={36}
        placeholder="2자 이상"
        className="flex-1"
      />
      <div className="flex flex-col gap-xs">
        <label htmlFor="status" className="text-label text-text-strong">
          상태
        </label>
        <select
          id="status"
          name="status"
          defaultValue={status ?? ""}
          className="h-admin-row rounded-inset bg-field px-lg text-body text-text-primary"
        >
          <option value="">전체</option>
          <option value="ACTIVE">정상</option>
          <option value="DELETION_PENDING">탈퇴 대기</option>
        </select>
      </div>
      <Button type="submit" variant="secondary">
        검색
      </Button>
    </form>
  );
}
