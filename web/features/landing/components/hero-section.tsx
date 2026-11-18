import { ButtonLink, Container } from "@/components/ui";

// Jenkins dev 빌드가 올리는 최신 Android APK(infra/README.md "dev 빌드 APK 다운로드"). 빌드마다 같은 주소로 바뀐다.
const APK_URL = "https://learn-run.run/download/latest/learnrun-app.apk";

export function HeroSection() {
  return (
    <section className="py-xxl">
      <Container className="flex flex-col items-start gap-xl">
        <p className="text-label text-primary-text">런런 · Learn Run</p>
        <h1 className="font-display text-display">한 스테이지씩, 꾸준히 달리기</h1>
        <p className="text-body text-text-secondary">
          실력 측정으로 내 페이스를 찾고, 스테이지를 하나씩 올리며 러닝을 습관으로 만듭니다.
        </p>
        <ButtonLink href={APK_URL}>Android 앱 다운로드</ButtonLink>
      </Container>
    </section>
  );
}
