import { Badge } from "@/components/ui";
import type { AccountStatus } from "./types";

export function StatusBadge({ status }: { status: AccountStatus }) {
  return status === "ACTIVE" ? (
    <Badge tone="success">정상</Badge>
  ) : (
    <Badge tone="warning">탈퇴 대기</Badge>
  );
}
