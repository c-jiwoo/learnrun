"use client";

import { useActionState, useState } from "react";
import { Button, Dialog, TextField } from "@/components/ui";
import { requestDeletionAction, revokeSessionsAction, type ActionState } from "./actions";
import { formatDate } from "../format";
import type { AccountStatus } from "./types";

const IDLE: ActionState = { status: "idle" };

function Result({ state }: { state: ActionState }) {
  if (state.status === "idle") return null;
  return (
    <p
      role={state.status === "error" ? "alert" : "status"}
      className={
        state.status === "error"
          ? "text-body-small text-caution-text"
          : "text-body-small text-success-text"
      }
    >
      {state.message}
    </p>
  );
}

function ReasonField() {
  return (
    <TextField
      label="사유(감사 로그에 남아요)"
      name="reason"
      required
      minLength={1}
      maxLength={200}
      placeholder="예: 기기 분실 문의(메일)"
    />
  );
}

/** 유저 상세의 조치 버튼(spec US4). 사유는 필수이고, 탈퇴 처리는 닉네임을 다시 입력해야 한다. */
export function UserActions({
  userId,
  nickname,
  status,
  purgeAt,
}: {
  userId: string;
  nickname: string;
  status: AccountStatus;
  purgeAt: string | null;
}) {
  const [open, setOpen] = useState<"revoke" | "delete" | null>(null);
  const [revokeState, revoke, revoking] = useActionState(revokeSessionsAction, IDLE);
  const [deleteState, requestDeletion, deleting] = useActionState(requestDeletionAction, IDLE);
  const pending = status === "DELETION_PENDING";

  return (
    <div className="flex flex-col gap-md">
      <div className="flex gap-md">
        <Button variant="secondary" onClick={() => setOpen("revoke")}>
          세션 강제 만료
        </Button>
        <Button variant="danger" disabled={pending} onClick={() => setOpen("delete")}>
          탈퇴 처리
        </Button>
      </div>
      {pending ? (
        <p className="text-body-small text-text-secondary">
          이미 탈퇴 대기예요. 삭제 예정일은 {formatDate(purgeAt)}이에요.
        </p>
      ) : null}
      <Result state={revokeState} />
      <Result state={deleteState} />

      <Dialog open={open === "revoke"} title="세션 강제 만료" onClose={() => setOpen(null)}>
        <form
          action={async (form) => {
            await revoke(form);
            setOpen(null);
          }}
          className="flex flex-col gap-lg"
        >
          <p className="text-body-small text-text-secondary">
            {nickname}님의 모든 기기에서 로그아웃돼요. 유저 데이터는 바뀌지 않아요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <ReasonField />
          <div className="flex justify-end gap-sm">
            <Button variant="secondary" onClick={() => setOpen(null)}>
              취소
            </Button>
            <Button type="submit" disabled={revoking}>
              만료하기
            </Button>
          </div>
        </form>
      </Dialog>

      <Dialog open={open === "delete"} title="탈퇴 처리" onClose={() => setOpen(null)}>
        <form
          action={async (form) => {
            await requestDeletion(form);
            setOpen(null);
          }}
          className="flex flex-col gap-lg"
        >
          <p className="text-body-small text-text-secondary">
            유저가 직접 탈퇴한 것과 같이 탈퇴 대기가 되고 30일 뒤 데이터가 지워져요. 되돌릴 수
            없어요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <ReasonField />
          <TextField
            label={`확인을 위해 닉네임 "${nickname}"을 입력해 주세요`}
            name="confirmNickname"
            required
            autoComplete="off"
          />
          <div className="flex justify-end gap-sm">
            <Button variant="secondary" onClick={() => setOpen(null)}>
              취소
            </Button>
            <Button type="submit" variant="danger" disabled={deleting}>
              탈퇴 처리
            </Button>
          </div>
        </form>
      </Dialog>
    </div>
  );
}
