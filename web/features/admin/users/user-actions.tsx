"use client";

import { startTransition, useActionState, useState, type FormEvent } from "react";
import { Button, Dialog, SelectField, TextField } from "@/components/ui";
import {
  completeFirstAssessmentAction,
  injectRunsAction,
  requestDeletionAction,
  revokeSessionsAction,
  sendTestPushAction,
  sendWeeklyReportAction,
  type ActionState,
  type TestPushType,
} from "./actions";
import { formatDate } from "../format";
import { INJECT_LIMITS, defaultStartLocal, formatPace } from "./inject-runs";
import type { AccountStatus } from "./types";

const IDLE: ActionState = { status: "idle" };

const RESULT_CLASS: Record<Exclude<ActionState["status"], "idle">, string> = {
  done: "text-body-small text-success-text",
  notice: "text-body-small text-warning-text",
  error: "text-body-small text-caution-text",
};

const TEST_PUSH_OPTIONS: readonly { value: TestPushType; label: string }[] = [
  { value: "WEEKLY_REPORT_READY", label: "주간 리포트 도착" },
];

const AI_FEEDBACK_OPTIONS: readonly { value: string; label: string }[] = [
  { value: "false", label: "만들지 않기" },
  { value: "true", label: "만들기(AI 피드백에 동의한 계정만)" },
];

const FIRST_ASSESSMENT_OPTIONS: readonly { value: string; label: string }[] = [
  { value: "true", label: "실력 측정을 먼저 마치고 넣기" },
  { value: "false", label: "넣지 않기(실패)" },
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
 * 러닝 기록 넣기(S15P31E104-623)는 QA용이고 입력을 서버와 같은 범위로 먼저 확인한다.
 */
export function UserActions({
  userId,
  nickname,
  status,
  purgeAt,
  hasStage = false,
}: {
  userId: string;
  nickname: string;
  status: AccountStatus;
  purgeAt: string | null;
  /** 이미 스테이지가 있으면(첫 측정을 마침) 첫 실력 측정 완료 처리를 막는다. */
  hasStage?: boolean;
}) {
  const [open, setOpen] = useState<
    "revoke" | "delete" | "weekly" | "test" | "runs" | "assessment" | null
  >(null);
  // 다이얼로그를 열 때마다 시작 시각 기본값을 다시 잡는다. 렌더 중 시계를 읽으면 서버·브라우저 렌더 값이 달라진다.
  const [runsStart, setRunsStart] = useState("");
  const [runsPace, setRunsPace] = useState<string | null>(formatPace(5, 30));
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
  const [runsState, injectRuns, injectingRuns] = useActionState(
    closeOnDone(injectRunsAction),
    IDLE,
  );
  const [assessmentState, completeAssessment, completingAssessment] = useActionState(
    closeOnDone(completeFirstAssessmentAction),
    IDLE,
  );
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
        <Button
          variant="secondary"
          disabled={pending}
          onClick={() => {
            setRunsStart(defaultStartLocal(Date.now()));
            setOpen("runs");
          }}
        >
          러닝 기록 넣기
        </Button>
        <Button
          variant="secondary"
          disabled={pending || hasStage}
          onClick={() => setOpen("assessment")}
        >
          첫 실력 측정 완료 처리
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
      {runsState.status !== "error" ? <Result state={runsState} /> : null}
      {assessmentState.status !== "error" ? <Result state={assessmentState} /> : null}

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
            {nickname}님 기기로 고른 종류의 알림을 보내요. 리포트 같은 데이터는 바뀌지 않아요.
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

      <Dialog open={open === "runs"} title="러닝 기록 넣기(QA)" onClose={() => setOpen(null)}>
        <form
          key={runsStart}
          onSubmit={submitWith(injectRuns)}
          onChange={(event) => {
            const form = new FormData(event.currentTarget);
            setRunsPace(
              formatPace(Number(form.get("distanceKm")), Number(form.get("durationMinutes"))),
            );
          }}
          className="flex flex-col gap-lg"
        >
          <p className="text-body-small text-text-secondary">
            {nickname}님 계정에 현재 스테이지의 유지 달리기 완료 기록을 넣어요. 앱이 올린 기록과
            같은 경로로 저장돼 XP·누적 거리 이정표·주간 리포트에 반영되고, 앱은 다음 동기화 때
            내려받아요. 승급·이번 주 완료 횟수는 바뀌지 않아요. 넣은 기록은 지울 수 없고 기록
            초기화로만 지워져요.
          </p>
          <p className="text-body-small text-text-secondary">
            실력 측정을 마치지 않은 계정이면 기본값으로 실력 측정을 먼저 마쳐요. 가장 이른 기록보다
            1시간 앞에 측정 기록(이 페이스, 최대 1km 7분)을 넣고 앱 기본값대로 첫 여정 1단계와 여정
            목표를 만들어요. 여정 목표는 프로필 최종 목표로도 저장돼요. 앱은 로그아웃 후 다시
            로그인해야 첫 여정을 받아요. 기록 초기화보다 이른 시각에는 넣을 수 없어요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <TextField
            label="가장 최근 기록의 시작 시각(한국 시간)"
            name="latestStartedAt"
            type="datetime-local"
            required
            defaultValue={runsStart}
          />
          <div className="grid grid-cols-2 gap-md">
            <TextField
              label="거리(km)"
              name="distanceKm"
              type="number"
              required
              min={INJECT_LIMITS.minDistanceKm}
              max={INJECT_LIMITS.maxDistanceKm}
              step="0.001"
              defaultValue="5"
            />
            <TextField
              label="시간(분)"
              name="durationMinutes"
              type="number"
              required
              min={INJECT_LIMITS.minMinutes}
              max={INJECT_LIMITS.maxMinutes}
              step="1"
              defaultValue="30"
              hint={runsPace ? `페이스 1km ${runsPace}` : undefined}
            />
            <TextField
              label={`개수(1~${INJECT_LIMITS.maxCount})`}
              name="count"
              type="number"
              required
              min={1}
              max={INJECT_LIMITS.maxCount}
              step="1"
              defaultValue="1"
            />
            <TextField
              label="간격(일)"
              name="intervalDays"
              type="number"
              required
              min={1}
              max={INJECT_LIMITS.maxIntervalDays}
              step="1"
              defaultValue="1"
              hint="두 개 이상이면 이 간격으로 앞 날짜에 넣어요"
            />
          </div>
          <SelectField
            label="AI 피드백"
            name="aiFeedback"
            defaultValue="false"
            options={AI_FEEDBACK_OPTIONS}
          />
          <SelectField
            label="실력 측정 전 계정"
            name="completeFirstAssessmentIfMissing"
            defaultValue="true"
            options={FIRST_ASSESSMENT_OPTIONS}
          />
          <ReasonField placeholder="예: QA 기록 화면 확인" />
          {runsState.status === "error" ? <Result state={runsState} /> : null}
          <div className="flex justify-end gap-sm">
            <Button variant="secondary" onClick={() => setOpen(null)}>
              취소
            </Button>
            <Button type="submit" disabled={injectingRuns}>
              넣기
            </Button>
          </div>
        </form>
      </Dialog>

      <Dialog
        open={open === "assessment"}
        title="첫 실력 측정 완료 처리(QA)"
        onClose={() => setOpen(null)}
      >
        <form onSubmit={submitWith(completeAssessment)} className="flex flex-col gap-lg">
          <p className="text-body-small text-text-secondary">
            {nickname}님이 앱에서 첫 실력 측정을 마치고 기본 제안으로 시작한 것처럼 측정 기록과 첫
            여정 1단계를 만들어요. 측정 시간 조건은 보지 않고, 프로필 목표에 맞춰 측정 기록을 이
            페이스로 넣어요(1단계가 걷기보다 느려지면 더 빠르게 맞춰요). 여정 목표는 프로필 최종
            목표로도 저장돼요. 앱은 로그아웃 후 다시 로그인해야 받아요. 이미 측정을 마친 계정에는 할
            수 없어요.
          </p>
          <input type="hidden" name="userId" value={userId} />
          <div className="grid grid-cols-2 gap-md">
            <TextField
              label="측정 페이스(분/km)"
              name="paceMinutes"
              type="number"
              required
              min={2}
              max={20}
              step="1"
              defaultValue="7"
            />
            <TextField
              label="초"
              name="paceSeconds"
              type="number"
              required
              min={0}
              max={59}
              step="1"
              defaultValue="0"
            />
          </div>
          <ReasonField placeholder="예: QA 첫 측정 건너뛰기" />
          {assessmentState.status === "error" ? <Result state={assessmentState} /> : null}
          <div className="flex justify-end gap-sm">
            <Button variant="secondary" onClick={() => setOpen(null)}>
              취소
            </Button>
            <Button type="submit" disabled={completingAssessment}>
              완료 처리
            </Button>
          </div>
        </form>
      </Dialog>
    </div>
  );
}
