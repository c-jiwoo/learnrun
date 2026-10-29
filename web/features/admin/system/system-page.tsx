import { Suspense } from "react";
import { ButtonLink, Card, LoadingState, PageHeader } from "@/components/ui";
import { adminFetch } from "../api/admin-fetch";
import { formatDateTime } from "../format";
import { CopyButton } from "./copy-button";

// contracts/openapi.yaml SystemInfo.
type SystemInfo = {
  buildCommit: string;
  startedAt: string;
  grafanaUrl: string;
  jenkinsUrl: string;
};

async function Info() {
  const info = await adminFetch<SystemInfo>("/system");
  return (
    <div className="flex flex-col gap-xl">
      <Card className="flex flex-col gap-lg">
        <dl className="grid grid-cols-2 gap-lg">
          <div className="flex flex-col gap-xxs">
            <dt className="text-caption text-text-secondary">배포된 서버 커밋</dt>
            <dd className="flex items-center gap-md">
              <span
                className="font-number text-title text-text-primary select-all"
                title={info.buildCommit}
              >
                {info.buildCommit}
              </span>
              <CopyButton value={info.buildCommit} />
            </dd>
          </div>
          <div className="flex flex-col gap-xxs">
            <dt className="text-caption text-text-secondary">서버 기동</dt>
            <dd className="font-number text-title text-text-primary">
              {formatDateTime(info.startedAt)}
            </dd>
          </div>
        </dl>
      </Card>
      <div className="flex gap-md">
        <ButtonLink href="/admin/logs" variant="secondary">
          로그 보기
        </ButtonLink>
        <ButtonLink href="/admin/metrics" variant="secondary">
          지표 보기
        </ButtonLink>
        <ButtonLink href={info.jenkinsUrl} variant="secondary" target="_blank" rel="noreferrer">
          Jenkins 열기
        </ButtonLink>
      </div>
      <p className="text-body-small text-text-secondary">
        로그와 지표는 이 콘솔에서 봐요. Grafana는 알림 발송용이라 알림 규칙을 확인하거나 세부 조사가
        필요할 때만{" "}
        <a
          href={info.grafanaUrl}
          target="_blank"
          rel="noreferrer"
          className="text-primary-text hover:underline"
        >
          Grafana
        </a>
        를 열어요(Grafana 관리자 계정 필요).
      </p>
    </div>
  );
}

/** 시스템 정보(spec FR-020). 로그·지표는 어드민 화면으로 안내하고 Grafana는 보조 링크로 둔다. 바로가기는 tailnet 주소다. */
export function SystemPage() {
  return (
    <>
      <PageHeader title="시스템" description="배포 상태와 로그·지표·CI 바로가기예요." />
      <Suspense fallback={<LoadingState />}>
        <Info />
      </Suspense>
    </>
  );
}
