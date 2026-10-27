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
        <ButtonLink href={info.grafanaUrl} variant="secondary" target="_blank" rel="noreferrer">
          Grafana 열기
        </ButtonLink>
        <ButtonLink href={info.jenkinsUrl} variant="secondary" target="_blank" rel="noreferrer">
          Jenkins 열기
        </ButtonLink>
      </div>
    </div>
  );
}

/** 시스템 정보(spec FR-020). 바로가기는 tailnet 주소라 tailnet 밖에서는 열리지 않는다. */
export function SystemPage() {
  return (
    <>
      <PageHeader title="시스템" description="배포 상태와 관측 도구 바로가기예요." />
      <Suspense fallback={<LoadingState />}>
        <Info />
      </Suspense>
    </>
  );
}
