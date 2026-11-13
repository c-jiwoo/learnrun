"use client";

import { startTransition, useActionState, useState, type FormEvent } from "react";
import { Button, Dialog, SelectField, TextField } from "@/components/ui";
import {
  requestDeletionAction,
  revokeSessionsAction,
  sendTestPushAction,
  sendWeeklyReportAction,
  type ActionState,
  type TestPushType,
} from "./actions";
import { formatDate } from "../format";
import type { AccountStatus } from "./types";

const IDLE: ActionState = { status: "idle" };

const RESULT_CLASS: Record<Exclude<ActionState["status"], "idle">, string> = {
  done: "text-body-small text-success-text",
  notice: "text-body-small text-warning-text",
  error: "text-body-small text-caution-text",
};

const TEST_PUSH_OPTIONS: readonly { value: TestPushType; label: string }[] = [
  { value: "WEEKLY_REPORT_READY", label: "주간 리포트 도착" },
  { value: "FRIEND_REQUEST_RECEIVED", label: "친구 요청 받음" },
  { value: "FRIEND_REQUEST_ACCEPTED", label: "친구 요청 수락" },
  { value: "FRIEND_RUN_FINISHED", label: "친구 러닝 완료" },
];

function Result({ state }: { state: ActionState }) {
  if (state.status === "idle") return null;
  return (
    <p role={state.status === "error" ? "alert" : "status"} className={RESULT_CLASS[state.status]}>
      {state.message}
    </p>
  );
}

function ReasonField({ placeholder = "예: 기기 분실 문의(메일)" }: { placeholder?: string }) {
  return (
    <TextField
      label="사유(감사 로그에 남아요)"
      name="reason"
      required
      minLength={1}
      maxLength={200}
      placeholder={placeholder}
    />
  );
}

/**
 * 유저 상세의 조치 버튼(spec US4, 019 US8). 사유는 필수이고, 탈퇴 처리는 닉네임을 다시 입력해야 한다.
 * 푸시 조작은 알림이 나가지 않아도(기기 없음·수신 꺼짐 등) 요청은 성공이라 다이얼로그를 닫고 이유를 보인다.
 */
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
  const [open, setOpen] = useState<"revoke" | "delete" | "weekly" | "test" | null>(null);
  // 성공했을 때만 다이얼로그를 닫는다. 실패하면 다이얼로그 안에 이유를 보이고 입력은 그대로 둔다.
  const closeOnDone =
    (action: typeof revokeSessionsAction) =>
    async (prev: ActionState, form: FormData): Promise<ActionState> => {
      const next = await action(prev, form);
      if (next.status !== "error") setOpen(null);
      return next;
    };
  const [revokeState, revoke, revoking] = useActionState(closeOnDone(revokeSessionsAction), IDLE);
  const [deleteState, requestDeletion, deleting] = useActionState(
    closeOnDone(requestDeletionAction),
    IDLE,
  );
  const [weeklyState, sendWeekly, sendingWeekly] = useActionState(
    closeOnDone(sendWeeklyReportAction),
    IDLE,
  );
  const [testState, sendTest, sendingTest] = useActionState(closeOnDone(sendTestPushAction), IDLE);
  // form action은 끝나면 입력을 비우므로 onSubmit에서 직접 보낸다.
  const submitWith =
    (dispatch: (form: FormData) => void) => (event: FormEvent<HTMLFormElement>) => {
      event.preventDefault();
      const form = new FormData(event.currentTarget);
      startTransition(() => dispatch(form));
    };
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
        <Button variant="secondary" disabled={pending} onClick={() => setOpen("weekly")}>
          주간 리포트 보내기
        </Button>
        <Button variant="secondary" disabled={pending} onClick={() => setOpen("test")}>
          테스트 알림 보내기
        </Button>
      </div>
      {pending ? (
        <p className="text-body-small text-text-secondary">
          이미 탈퇴 대기예요. 삭제 예정일은 {formatDate(purgeAt)}이에요.
        </p>
      ) : null}
      {revokeState.status === "done" ? <Result state={revokeState} /> : null}
      {deleteState.status === "done" ? <Result state={deleteState} /> : null}
      {weeklyState.status !== "error" ? <Result state={weeklyState} /> : null}
      {testState.status !== "error" ? <Result state={testState} /> : null}

      <Dialog open={open === "revoke"} title="세션 강제 만료" onClose={() => setOpen(null)}>
        <form onSubmit={submitWith(revoke)} className="flex flex-col gap-lg">
          <p className="text-body-small text-text-secondary">
            {nickname}님의 모든 기기에서 로그아웃돼요. 유저 데이터는 바뀌지 않아요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <ReasonField />
          {revokeState.status === "error" ? <Result state={revokeState} /> : null}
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
        <form onSubmit={submitWith(requestDeletion)} className="flex flex-col gap-lg">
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
          {deleteState.status === "error" ? <Result state={deleteState} /> : null}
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

      <Dialog open={open === "weekly"} title="주간 리포트 보내기" onClose={() => setOpen(null)}>
        <form onSubmit={submitWith(sendWeekly)} className="flex flex-col gap-lg">
          <p className="text-body-small text-text-secondary">
            {nickname}님의 지난주(월~일) 주간 리포트가 없으면 만들고 알림을 바로 보내요. 알림 시간대
            제한은 건너뛰지만 알림 수신 설정은 지켜요. 보낸 주는 정기 알림이 다시 보내지 않아요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <ReasonField placeholder="예: QA 주간 리포트 확인" />
          {weeklyState.status === "error" ? <Result state={weeklyState} /> : null}
          <div className="flex justify-end gap-sm">
            <Button variant="secondary" onClick={() => setOpen(null)}>
              취소
            </Button>
            <Button type="submit" disabled={sendingWeekly}>
              보내기
            </Button>
          </div>
        </form>
      </Dialog>

      <Dialog open={open === "test"} title="테스트 알림 보내기" onClose={() => setOpen(null)}>
        <form onSubmit={submitWith(sendTest)} className="flex flex-col gap-lg">
          <p className="text-body-small text-text-secondary">
            {nickname}님 기기로 고른 종류의 알림을 보내요. 이름 자리에는 &ldquo;테스트&rdquo;가
            들어가고 친구 요청·리포트 같은 데이터는 바뀌지 않아요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <SelectField
            label="알림 종류"
            name="type"
            defaultValue="WEEKLY_REPORT_READY"
            options={TEST_PUSH_OPTIONS}
          />
          <ReasonField placeholder="예: QA 알림 확인" />
          {testState.status === "error" ? <Result state={testState} /> : null}
          <div className="flex justify-end gap-sm">
            <Button variant="secondary" onClick={() => setOpen(null)}>
              취소
            </Button>
            <Button type="submit" disabled={sendingTest}>
              보내기
            </Button>
          </div>
        </form>
      </Dialog>
    </div>
  );
}
