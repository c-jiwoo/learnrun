import { notFound } from "next/navigation";
import type { ReactNode } from "react";
import { Badge, Card, DataTable, EmptyState, type Column } from "@/components/ui";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { formatDate, formatDateTime, formatKm } from "../format";
import { StatusBadge } from "./status-badge";
import { UserActions } from "./user-actions";
import type { UserDetail as Detail } from "./types";

const CONSENT_LABELS: Record<string, string> = {
  AI_FEEDBACK: "AI 피드백",
  TRAINING: "학습 데이터",
};

type ConsentRow = Detail["consents"][number];

const consentColumns: Column<ConsentRow>[] = [
  { key: "kind", header: "항목", render: (row) => CONSENT_LABELS[row.kind] ?? row.kind },
  { key: "version", header: "문구 버전", render: (row) => row.textVersion },
  {
    key: "state",
    header: "상태",
    render: (row) =>
      row.withdrawnAt ? <Badge tone="neutral">철회</Badge> : <Badge tone="success">동의</Badge>,
  },
  { key: "agreedAt", header: "동의", render: (row) => formatDateTime(row.agreedAt) },
  { key: "withdrawnAt", header: "철회", render: (row) => formatDateTime(row.withdrawnAt) },
];

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-xxs">
      <dt className="text-caption text-text-secondary">{label}</dt>
      <dd className="font-number text-title text-text-primary">{children}</dd>
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Card className="flex flex-col gap-lg">
      <h2 className="text-title text-text-primary">{title}</h2>
      {children}
    </Card>
  );
}

/** 유저 상세(spec US1 시나리오 4). 생년월일·경로 좌표는 서버가 내려 주지 않는다. */
export async function UserDetail({ userId }: { userId: string }) {
  let user: Detail;
  try {
    user = await adminFetch<Detail>(`/users/${encodeURIComponent(userId)}`);
  } catch (error) {
    if (error instanceof AdminApiError && (error.status === 404 || error.status === 400)) {
      notFound();
    }
    throw error;
  }
  return (
    <div className="flex flex-col gap-xl">
      <header className="flex items-center gap-md">
        <h1 className="font-display text-headline text-text-primary">{user.nickname}</h1>
        <StatusBadge status={user.status} />
      </header>
      <p className="font-number text-caption text-text-secondary">{user.userId}</p>
      <UserActions
        userId={user.userId}
        nickname={user.nickname}
        status={user.status}
        purgeAt={user.purgeAt}
      />

      <Section title="계정">
        <dl className="grid grid-cols-3 gap-lg">
          <Fact label="가입일">{formatDateTime(user.createdAt)}</Fact>
          <Fact label="탈퇴 요청">{formatDateTime(user.deletionRequestedAt)}</Fact>
          <Fact label="삭제 예정일">{formatDate(user.purgeAt)}</Fact>
        </dl>
      </Section>

      <Section title="동의">
        <DataTable
          caption="동의 항목"
          columns={consentColumns}
          rows={user.consents}
          rowKey={(row) => row.kind}
          empty={<EmptyState title="동의 기록이 없어요" />}
        />
      </Section>

      <div className="grid grid-cols-2 gap-xl">
        <Section title="스테이지">
          {user.stage ? (
            <dl className="grid grid-cols-3 gap-lg">
              <Fact label="현재 단계">{user.stage.currentStageNumber}단계</Fact>
              <Fact label="목표 축">{user.stage.axis}</Fact>
              <Fact label="도달">{formatDate(user.stage.reachedAt)}</Fact>
            </dl>
          ) : (
            <p className="text-body text-text-secondary">아직 첫 측정 전이에요.</p>
          )}
        </Section>
        <Section title="달리기">
          <dl className="grid grid-cols-3 gap-lg">
            <Fact label="전체·완료">
              {user.runs.count}회 · {user.runs.completedCount}회
            </Fact>
            <Fact label="누적 거리">{formatKm(user.runs.totalDistanceMeters)}</Fact>
            <Fact label="최근 시작">{formatDateTime(user.runs.lastStartedAt)}</Fact>
          </dl>
        </Section>
        <Section title="스트릭·XP">
          <dl className="grid grid-cols-3 gap-lg">
            <Fact label="현재 스트릭">{user.engagement.currentStreak}주</Fact>
            <Fact label="최고 스트릭">{user.engagement.bestStreak}주</Fact>
            <Fact label="누적 XP">{user.engagement.totalXp.toLocaleString("ko-KR")}</Fact>
          </dl>
        </Section>
        <Section title="친구">
          <dl>
            <Fact label="친구 수">{user.friendCount}명</Fact>
          </dl>
        </Section>
      </div>
    </div>
  );
}
