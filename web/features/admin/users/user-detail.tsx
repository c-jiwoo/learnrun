import { notFound } from "next/navigation";
import { Suspense, type ReactNode } from "react";
import {
  Badge,
  ButtonLink,
  Card,
  DataTable,
  EmptyState,
  LoadingState,
  type Column,
} from "@/components/ui";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { formatDate, formatDateTime, formatKm } from "../format";
import { StatusBadge } from "./status-badge";
import { UserActions } from "./user-actions";
import { USER_LOG_LIMIT, UserLogs } from "./user-logs";
import type { CollectedKind, UserDetail as Detail } from "./types";

const CONSENT_LABELS: Record<string, string> = {
  AI_FEEDBACK: "AI 피드백",
  TRAINING: "학습 데이터",
};

type ConsentRow = Detail["consents"][number];
type CollectedRow = Detail["collected"][number];
type DeviceRow = Detail["devices"][number];

const COLLECTED_LABELS: Record<CollectedKind, string> = {
  AUTH_SESSION: "로그인 세션(활성)",
  RUN: "러닝",
  CHECK_IN: "체크인",
  MEASUREMENT: "측정",
  WEIGHT_RECORD: "체중 기록",
  FEEDBACK_REQUEST: "AI 피드백 요청",
  FRIEND_REQUEST: "친구 요청",
  GOAL_CHANGE: "목표 변경",
  XP_AWARD: "XP 적립",
};

const collectedColumns: Column<CollectedRow>[] = [
  { key: "kind", header: "항목", render: (row) => COLLECTED_LABELS[row.kind] ?? row.kind },
  {
    key: "count",
    header: "건수",
    align: "end",
    render: (row) => <span className="font-number">{row.count.toLocaleString("ko-KR")}</span>,
  },
  {
    key: "lastCollectedAt",
    header: "마지막 수집",
    render: (row) => formatDateTime(row.lastCollectedAt),
  },
];

const deviceColumns: Column<DeviceRow>[] = [
  { key: "platform", header: "플랫폼", render: (row) => row.platform },
  { key: "appVersion", header: "앱 버전", render: (row) => row.appVersion },
  { key: "registeredAt", header: "등록", render: (row) => formatDateTime(row.registeredAt) },
  { key: "lastSeenAt", header: "마지막 접속", render: (row) => formatDateTime(row.lastSeenAt) },
];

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

/** 이 유저의 최근 서버 로그와 로그 화면 바로가기(spec FR-034). 로그 화면은 유저 해시를 그대로 필터로 받는다. */
function LogLink({ userHash, stable }: { userHash: string; stable: boolean }) {
  const params = new URLSearchParams({ range: "24h", userHash });
  return (
    <div className="flex flex-col gap-md">
      <div className="flex items-center justify-between gap-lg">
        <dl>
          <Fact label="유저 해시">{userHash}</Fact>
        </dl>
        <ButtonLink href={`/admin/logs?${params.toString()}`} variant="secondary">
          이 유저 로그 전체 보기
        </ButtonLink>
      </div>
      {stable ? null : (
        <p className="text-caption text-warning-text">
          서버 salt가 고정되지 않아 재시작하면 해시가 바뀌어요. 지금 기동 이후 로그만 찾을 수
          있어요.
        </p>
      )}
      <p className="text-caption text-text-secondary">
        최근 24시간 로그를 최신순 {USER_LOG_LIMIT}줄까지 보여 줘요. 더 보려면 이 유저 로그 전체
        보기를 눌러 주세요.
      </p>
      <Suspense fallback={<LoadingState />}>
        <UserLogs userHash={userHash} />
      </Suspense>
    </div>
  );
}

/** 유저 상세(spec US1 시나리오 4, US5). 생년월일·경로 좌표·push 토큰·값 원본은 서버가 내려 주지 않는다. */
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

      <Section title="로그">
        <LogLink userHash={user.logUserHash} stable={user.logUserHashStable} />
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
              <Fact label="현재 스테이지">스테이지 {user.stage.currentStageNumber}</Fact>
              <Fact label="목표 축">{user.stage.axis}</Fact>
              <Fact label="도달">{formatDate(user.stage.reachedAt)}</Fact>
            </dl>
          ) : (
            <p className="text-body text-text-secondary">아직 첫 측정 전이에요.</p>
          )}
        </Section>
        <Section title="러닝">
          <dl className="grid grid-cols-3 gap-lg">
            <Fact label="전체·완료">
              {user.runs.count}회 · {user.runs.completedCount}회
            </Fact>
            <Fact label="누적 거리">{formatKm(user.runs.totalDistanceMeters)}</Fact>
            <Fact label="최근 시작">{formatDateTime(user.runs.lastStartedAt)}</Fact>
          </dl>
        </Section>
        <Section title="연속 기록·XP">
          <dl className="grid grid-cols-3 gap-lg">
            <Fact label="현재 연속 기록">{user.engagement.currentStreak}주</Fact>
            <Fact label="최고 연속 기록">{user.engagement.bestStreak}주</Fact>
            <Fact label="누적 XP">{user.engagement.totalXp.toLocaleString("ko-KR")}</Fact>
          </dl>
        </Section>
        <Section title="친구">
          <dl>
            <Fact label="친구 수">{user.friendCount}명</Fact>
          </dl>
        </Section>
      </div>

      <div className="grid grid-cols-2 gap-xl">
        <Section title="수집 정보">
          <DataTable
            caption="수집 정보"
            columns={collectedColumns}
            rows={user.collected}
            rowKey={(row) => row.kind}
            empty={<EmptyState title="수집한 데이터가 없어요" />}
          />
        </Section>
        <Section title="기기">
          <DataTable
            caption="기기"
            columns={deviceColumns}
            rows={user.devices}
            rowKey={(row) => `${row.platform}-${row.registeredAt}`}
            empty={<EmptyState title="등록된 기기가 없어요" />}
          />
        </Section>
      </div>
    </div>
  );
}
