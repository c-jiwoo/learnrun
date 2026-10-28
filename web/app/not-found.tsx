import { ButtonLink, Container } from "@/components/ui";

export default function NotFound() {
  return (
    <main className="flex flex-1 items-center">
      <Container className="flex flex-col items-start gap-lg">
        <h1 className="font-display text-headline">페이지를 찾을 수 없어요</h1>
        <p className="text-body text-text-secondary">주소가 바뀌었거나 아직 없는 페이지입니다.</p>
        <ButtonLink href="/" variant="secondary">
          처음으로
        </ButtonLink>
      </Container>
    </main>
  );
}
