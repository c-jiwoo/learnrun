import { Button, Container } from "@/components/ui";

export function HeroSection() {
  return (
    <section className="py-xxl">
      <Container className="flex flex-col items-start gap-xl">
        <p className="text-label text-primary-text">런런 · Learn Run</p>
        <h1 className="font-display text-display">한 스테이지씩, 꾸준히 달리기</h1>
        <p className="text-body text-text-secondary">
          첫 측정으로 내 페이스를 찾고, 스테이지를 하나씩 올리며 러닝을 습관으로 만듭니다.
        </p>
        {/* 다운로드 페이지가 생기면 ButtonLink(href="/download")로 바꾼다. */}
        <Button disabled>앱 다운로드 준비 중</Button>
      </Container>
    </section>
  );
}
