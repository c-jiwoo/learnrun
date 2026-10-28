import { ButtonLink, EmptyState } from "@/components/ui";

export default function AdminNotFound() {
  return (
    <main className="mx-auto flex w-full max-w-admin-content flex-col items-center gap-lg p-xxl">
      <EmptyState title="찾는 화면이 없어요" description="주소를 다시 확인해 주세요." />
      <ButtonLink href="/admin" variant="secondary">
        현황으로
      </ButtonLink>
    </main>
  );
}
